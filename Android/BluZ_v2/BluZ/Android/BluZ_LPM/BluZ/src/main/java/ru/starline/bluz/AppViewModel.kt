package ru.starline.bluz

import android.util.Log
import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.starline.bluz.data.dao.DosimeterDao
import ru.starline.bluz.data.entity.DetectorType
import ru.starline.bluz.data.entity.Track
import ru.starline.bluz.data.entity.TrackDetail

@OptIn(ExperimentalUnsignedTypes::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val appPreferences = AppPreferences(application)
    private val persistedHardwareConfig = appPreferences.loadActiveHardwareConfig()
    private val initialAppSettings = appPreferences.loadAppSettings()
    private val _state = MutableStateFlow(
        AppUiState(
            initialization = AppInitializationState(status = AppLoadStatus.READY),
            appSettings = initialAppSettings,
            hardwareConfig = HardwareConfigState(
                activeConfig = ActiveHardwareConfig(persistedHardwareConfig),
            ),
            dose = DoseRateCalculator.calculate(
                MeasurementState(),
                ActiveHardwareConfig(persistedHardwareConfig),
            ),
        )
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    /** Строки спектрограммы пишутся здесь по кадрам, пока [AppUiState.spectrogramActive]; рисует SpectrogrammaFragment. */
    val spectrogram = SpectrogramBuffer()
    private var lastSpectrogramSnapshot: SpectrumSnapshot? = null
    private val _configWriteResults = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)

    /** Итог последней записи конфигурации; `true` приходит после применения подтверждающего кадра к [state]. */
    val configWriteResults: SharedFlow<Boolean> = _configWriteResults
    private var observedBluetooth: BluetoothInterface? = null
    private var dosimeterDao: DosimeterDao? = null
    private val spectrumCalibration = energyCalculator()

    init {
        AppLogStore.levelThreshold = initialAppSettings.applicationLogLevel
        AppLogStore.append(
            "App started: BluZ ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                "Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), " +
                "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            1
        )
    }

    fun observeDetectorDao(dao: DosimeterDao) {
        if (dosimeterDao === dao) return
        dosimeterDao = dao
        reloadDetectors()
        loadSelectedDetectorChi(dao)
    }

    private fun loadSelectedDetectorChi(dao: DosimeterDao) {
        val detectorId = _state.value.appSettings.selectedDetectorId ?: return
        viewModelScope.launch {
            val chiVector = dao.getByIdDetector(detectorId)?.chiVector
            if (chiVector == null || chiVector.any { !it.isFinite() }) {
                Log.i("BluZ-BT", "Detector type wrong.")
                return@launch
            }
            DoseCalculator.chiVectorOrg = chiVector
            _state.update { current -> current.copy(detector = current.detector.copy(chiVectorLoaded = chiVector.size == 1024)) }
        }
    }

    suspend fun initializeTracks() {
        val dao = dosimeterDao ?: return
        if (dao.getActiveTracks().isEmpty()) {
            dao.insertTrack(Track(name = "Default track", createdAt = System.currentTimeMillis() / 1000))
        }
        var activeTrackId = dao.getCurrentTrack()
        if (activeTrackId == null) {
            activeTrackId = dao.getFirstTrack()
            dao.deactivateAllTracks()
            dao.activateTrack(activeTrackId)
        }
        val tracks = dao.getAllTracks().map { it.toSummary() }
        val points = dao.getPointsForTrack(activeTrackId).map { it.toTrackPoint() }
        _state.update { current ->
            current.copy(
                track = current.track.copy(
                    tracks = tracks,
                    activeTrackId = activeTrackId,
                    selectedTrackId = activeTrackId,
                    displayedTrackId = activeTrackId,
                    displayedPoints = points,
                    error = null,
                )
            )
        }
    }

    suspend fun selectDisplayedTrack(trackId: Long) {
        val dao = dosimeterDao ?: return
        val points = dao.getPointsForTrack(trackId).map { it.toTrackPoint() }
        val tracks = dao.getAllTracks().map { it.toSummary() }
        _state.update { current ->
            current.copy(
                track = current.track.copy(
                    tracks = tracks,
                    selectedTrackId = trackId,
                    displayedTrackId = trackId,
                    displayedPoints = points,
                    error = null,
                )
            )
        }
    }

    suspend fun setTrackRecording(trackId: Long?) {
        val dao = dosimeterDao ?: return
        if (trackId != null) {
            dao.deactivateAllTracks()
            dao.activateTrack(trackId)
        }
        val tracks = dao.getAllTracks().map { it.toSummary() }
        _state.update { current ->
            current.copy(
                track = current.track.copy(
                    tracks = tracks,
                    activeTrackId = trackId ?: current.track.activeTrackId,
                    selectedTrackId = trackId ?: current.track.selectedTrackId,
                    recordingTrackId = trackId,
                    error = null,
                )
            )
        }
    }

    suspend fun createTrack(name: String, cpsToDoseCoefficient: Float): Long {
        val dao = dosimeterDao ?: error("Track database is not initialized")
        val trackId = dao.insertTrack(
            Track(
                name = name,
                createdAt = System.currentTimeMillis() / 1000,
                cps2urh = cpsToDoseCoefficient,
            )
        )
        if (_state.value.track.recordingTrackId == null) {
            dao.deactivateAllTracks()
            dao.activateTrack(trackId)
        }
        refreshTrackState(trackId)
        return trackId
    }

    suspend fun renameTrack(trackId: Long, name: String) {
        val dao = dosimeterDao ?: return
        dao.editTrack(trackId, name)
        refreshTrackState()
    }

    suspend fun deleteTrack(trackId: Long) {
        val dao = dosimeterDao ?: return
        dao.deleteTrack(trackId)
        val remainingTracks = dao.getAllTracks()
        val currentTrack = _state.value.track
        val fallbackTrackId = when {
            remainingTracks.isEmpty() -> null
            currentTrack.activeTrackId == trackId -> remainingTracks.first().id
            currentTrack.displayedTrackId == trackId -> currentTrack.activeTrackId
            else -> currentTrack.displayedTrackId
        }
        if (currentTrack.activeTrackId == trackId && fallbackTrackId != null) {
            dao.deactivateAllTracks()
            dao.activateTrack(fallbackTrackId)
        }
        if (currentTrack.recordingTrackId == trackId) {
            _state.update { current -> current.copy(track = current.track.copy(recordingTrackId = null)) }
        }
        if (remainingTracks.isEmpty()) {
            _state.update { current ->
                current.copy(
                    track = current.track.copy(
                        tracks = emptyList(),
                        activeTrackId = null,
                        selectedTrackId = null,
                        recordingTrackId = null,
                        displayedTrackId = null,
                        displayedPoints = emptyList(),
                        latestRecordedPoint = null,
                    )
                )
            }
        } else {
            refreshTrackState(fallbackTrackId)
        }
    }

    suspend fun trackDoseCoefficient(trackId: Long): Float? =
        dosimeterDao?.getCPS2URH(trackId)

    suspend fun trackCpsRange(trackId: Long) =
        dosimeterDao?.getMaxMinForTrack(trackId)

    suspend fun insertTrackPoint(point: TrackDetail) {
        val dao = dosimeterDao ?: return
        dao.insertPoint(point)
        val trackPoint = point.toTrackPoint()
        _state.update { current ->
            val track = current.track
            current.copy(
                track = track.copy(
                    displayedPoints = if (track.displayedTrackId == point.trackId) {
                        track.displayedPoints + trackPoint
                    } else {
                        track.displayedPoints
                    },
                    latestRecordedPoint = trackPoint,
                )
            )
        }
    }

    private suspend fun refreshTrackState(displayedTrackId: Long? = null) {
        val dao = dosimeterDao ?: return
        val tracks = dao.getAllTracks()
        val activeTrackId = dao.getCurrentTrack()
        val currentTrack = _state.value.track
        val nextDisplayedTrackId = displayedTrackId
            ?: currentTrack.displayedTrackId
            ?: currentTrack.selectedTrackId
            ?: activeTrackId
        val points = nextDisplayedTrackId?.let { id ->
            dao.getPointsForTrack(id).map { it.toTrackPoint() }
        }.orEmpty()
        _state.update { current ->
            current.copy(
                track = current.track.copy(
                    tracks = tracks.map { it.toSummary() },
                    activeTrackId = activeTrackId,
                    selectedTrackId = displayedTrackId ?: current.track.selectedTrackId ?: activeTrackId,
                    displayedTrackId = nextDisplayedTrackId,
                    displayedPoints = points,
                    error = null,
                )
            )
        }
    }

    private fun Track.toSummary() = TrackSummary(
        id = id,
        name = name,
        createdAtEpochSeconds = createdAt,
        isActive = isActive,
        isHidden = isHidden,
        cpsToMicroRoentgenPerHour = cps2urh,
    )

    private fun TrackDetail.toTrackPoint() = TrackPoint(
        id = id,
        trackId = trackId,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracy,
        cps = cps,
        altitudeMeters = altitude,
        speedMetersPerSecond = speed,
        magneticFieldMicrotesla = magnitude,
        timestampEpochSeconds = timestamp,
    )

    fun reloadDetectors() {
        val dao = dosimeterDao ?: return
        viewModelScope.launch {
            _state.update { current -> current.copy(detector = current.detector.copy(isLoading = true, error = null)) }
            runCatching { dao.getAllDetector() }
                .onSuccess { detectors ->
                    _state.update { current ->
                        val activeDetectorId = detectors.firstOrNull { it.curActive }?.id
                        val appSettings = if (current.appSettings.selectedDetectorId == null && activeDetectorId != null) {
                            current.appSettings.copy(selectedDetectorId = activeDetectorId)
                        } else {
                            current.appSettings
                        }
                        current.copy(
                            appSettings = appSettings,
                            detector = current.detector.copy(
                                available = detectors.map { detector ->
                                    DetectorSummary(
                                        id = detector.id,
                                        name = detector.name,
                                        changedAtEpochMillis = detector.changeAt,
                                    )
                                },
                                isLoading = false,
                                error = null,
                            )
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { current ->
                        current.copy(detector = current.detector.copy(isLoading = false, error = error.message))
                    }
                }
        }
    }

    fun selectDetector(detectorId: Long) {
        val dao = dosimeterDao ?: return
        viewModelScope.launch {
            _state.update { current -> current.copy(detector = current.detector.copy(isLoading = true, error = null)) }
            runCatching {
                dao.activateDetector(detectorId)
                dao.getByIdDetector(detectorId) ?: error("Detector not found")
            }.onSuccess { detector ->
                DoseCalculator.chiVectorOrg = detector.chiVector
                val currentSettings = _state.value.appSettings
                updateAppSettings(currentSettings.copy(selectedDetectorId = detector.id))
                _state.update { current ->
                    current.copy(
                        detector = current.detector.copy(
                            chiVectorLoaded = detector.chiVector.size == 1024,
                            isLoading = false,
                            error = null,
                        )
                    )
                }
                reloadDetectors()
            }.onFailure { error ->
                _state.update { current ->
                    current.copy(detector = current.detector.copy(isLoading = false, error = error.message))
                }
            }
        }
    }

    fun createDetector(name: String, chiVector: DoubleArray = DoubleArray(1024)) {
        val dao = dosimeterDao ?: return
        viewModelScope.launch {
            runCatching {
                val detectorId = dao.insertDetector(
                    DetectorType(
                        name = name,
                        changeAt = System.currentTimeMillis() / 1000,
                        chiVector = chiVector,
                    )
                )
                dao.activateDetector(detectorId)
                dao.getByIdDetector(detectorId) ?: error("Detector not found")
            }.onSuccess { detector ->
                DoseCalculator.chiVectorOrg = detector.chiVector
                updateAppSettings(_state.value.appSettings.copy(selectedDetectorId = detector.id))
                _state.update { current -> current.copy(detector = current.detector.copy(chiVectorLoaded = detector.chiVector.size == 1024)) }
                reloadDetectors()
            }.onFailure { error ->
                _state.update { current -> current.copy(detector = current.detector.copy(error = error.message)) }
            }
        }
    }

    fun renameDetector(detectorId: Long, name: String) {
        val dao = dosimeterDao ?: return
        viewModelScope.launch {
            runCatching { dao.editDetector(detectorId, name) }
                .onSuccess { reloadDetectors() }
                .onFailure { error -> _state.update { current -> current.copy(detector = current.detector.copy(error = error.message)) } }
        }
    }

    fun deleteDetector(detectorId: Long) {
        val dao = dosimeterDao ?: return
        viewModelScope.launch {
            runCatching { dao.deleteDetector(detectorId) }
                .onSuccess {
                    if (_state.value.appSettings.selectedDetectorId == detectorId) {
                        updateAppSettings(_state.value.appSettings.copy(selectedDetectorId = null))
                        _state.update { current -> current.copy(detector = current.detector.copy(chiVectorLoaded = false)) }
                    }
                    reloadDetectors()
                }
                .onFailure { error -> _state.update { current -> current.copy(detector = current.detector.copy(error = error.message)) } }
        }
    }

    fun updateDetectorChi(detectorId: Long, chiVector: DoubleArray, onComplete: (Boolean) -> Unit = {}) {
        val dao = dosimeterDao ?: return onComplete(false)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val buffer = java.nio.ByteBuffer.allocate(chiVector.size * 8)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    chiVector.forEach(buffer::putDouble)
                    dao.editDetectorCHI(detectorId, buffer.array())
                }
            }
            result.onSuccess { rowsUpdated ->
                if (rowsUpdated == 1 && _state.value.appSettings.selectedDetectorId == detectorId) {
                    DoseCalculator.chiVectorOrg = chiVector
                    _state.update { current -> current.copy(detector = current.detector.copy(chiVectorLoaded = true)) }
                }
            }.onFailure { error ->
                _state.update { current -> current.copy(detector = current.detector.copy(error = error.message)) }
            }
            onComplete(result.getOrDefault(0) == 1)
        }
    }

    fun clearSpectrumCalibrationPoints() = spectrumCalibration.clearCalibration()

    fun addSpectrumCalibrationPoint(channel: Double, energyKeV: Double) {
        spectrumCalibration.addCalibrationPoint(channel, energyKeV)
    }

    fun spectrumCalibrationPoints(): List<Pair<Double, Double>> =
        spectrumCalibration.getCalibrationPoints()

    fun fitSpectrumCalibration(degree: Int): energyCalculator.CalibrationResult =
        spectrumCalibration.fitCalibration(spectrumCalibration.getCalibrationPoints(), degree)

    fun spectrumEnergyAt(channel: Int, resolution: SpectrumResolution): Float? {
        val config = _state.value.hardwareConfig.activeConfig?.values ?: return null
        return config.energyCalibration().channelToEnergy(channel, resolution.channels)
    }

    fun activeHardwareConfigValues(): HardwareConfigValues =
        _state.value.hardwareConfig.activeConfig?.values
            ?: appPreferences.loadActiveHardwareConfig()


    private var pendingPolynomial: HardwareConfigValues? = null

    /** Передаёт коэффициенты калибровки спектра в экран настроек; они попадут в поля при его открытии. */
    fun offerCalibrationPolynomial(config: HardwareConfigValues) {
        pendingPolynomial = config
    }

    /** Отдаёт переданные коэффициенты один раз. */
    fun takeCalibrationPolynomial(): HardwareConfigValues? =
        pendingPolynomial.also { pendingPolynomial = null }

    /** Запускает запись; итог (`true` - подтверждена, `false` - отказ или таймаут) приходит в [configWriteResults]. */
    fun writeHardwareConfig(config: HardwareConfigValues): Boolean {
        val bluetooth = observedBluetooth ?: return false
        if (!_state.value.connection.deviceReady || !beginCommand()) return false

        _state.update { current ->
            current.copy(
                hardwareConfig = current.hardwareConfig.copy(
                    writePhase = HardwareConfigWritePhase.WRITING,
                    writeError = null,
                )
            )
        }
        bluetooth.sendConfig(
            onFailure = {
                endCommand()
                _state.update { current ->
                    current.copy(
                        hardwareConfig = current.hardwareConfig.copy(
                            writePhase = HardwareConfigWritePhase.FAILED,
                            writeError = "Device configuration write failed",
                        )
                    )
                }
                _configWriteResults.tryEmit(false)
            },
            config = config,
        )
        return true
    }

    /**
     * [writeHardwareConfig] с ожиданием: подтверждение приходит после применения кадра
     * к `activeConfig`. `false` — нет связи или запись не подтверждена (таймаут в BLE-слое).
     */
    suspend fun writeHardwareConfigConfirmed(config: HardwareConfigValues): Boolean = coroutineScope {
        val result = async(start = CoroutineStart.UNDISPATCHED) { configWriteResults.first() }
        if (!writeHardwareConfig(config)) {
            result.cancel()
            return@coroutineScope false
        }
        result.await()
    }

    fun updateAppSettings(settings: AppSettings, persist: Boolean = true) {
        if (persist) appPreferences.saveAppSettings(settings)
        AppLogStore.levelThreshold = settings.applicationLogLevel
        _state.update { current -> current.copy(appSettings = settings) }
    }

    fun toggleDoseUnits() {
        val current = _state.value.appSettings
        val nextMode = if (current.doseUnitMode == DoseUnitMode.MICRO_SIEVERT) {
            DoseUnitMode.MICRO_ROENTGEN
        } else {
            DoseUnitMode.MICRO_SIEVERT
        }
        updateAppSettings(current.copy(doseUnitMode = nextMode))
    }

    fun publishCalibration(state: CalibrationState) {
        _state.update { current -> current.copy(calibration = state) }
    }

    fun clearCalibration() {
        _state.update { current -> current.copy(calibration = CalibrationState()) }
    }

    fun updateSpectrumDisplay(display: SpectrumDisplayState) {
        _state.update { current -> current.copy(spectrumDisplay = display) }
    }

    fun updateHistoryDisplay(display: HistoryDisplayState) {
        _state.update { current -> current.copy(historyDisplay = display) }
    }

    fun clearHistorySpectrum() {
        _state.update { current ->
            if (current.measurements.historySpectrum == null) current
            else current.copy(measurements = current.measurements.copy(historySpectrum = null))
        }
    }

    fun toggleSpectrogram() {
        val current = _state.value
        if (current.connection.deviceReady) {
            setSpectrogramActive(!current.spectrogramActive)
        }
    }

    fun setSpectrogramActive(active: Boolean) {
        _state.update { current ->
            if (!current.connection.deviceReady) current
            else if (current.spectrogramActive == active) current
            else current.copy(spectrogramActive = active)
        }
    }

    private var commandSentAtMs = 0L
    private var commandTimeoutJob: Job? = null

    /** Занимает прибор под одну команду; `false`, если предыдущая ещё ждёт ответного кадра. */
    private fun beginCommand(): Boolean {
        if (_state.value.connection.commandBusy) return false
        commandSentAtMs = SystemClock.elapsedRealtime()
        setCommandBusy(true)
        commandTimeoutJob?.cancel()
        commandTimeoutJob = viewModelScope.launch {
            delay(COMMAND_CONFIRM_TIMEOUT_MS)
            setCommandBusy(false)
        }
        return true
    }

    private fun endCommand() {
        commandTimeoutJob?.cancel()
        setCommandBusy(false)
    }

    private fun setCommandBusy(busy: Boolean) {
        _state.update { current ->
            if (current.connection.commandBusy == busy) current
            else current.copy(connection = current.connection.copy(commandBusy = busy))
        }
    }

    fun sendDeviceCommand(command: UByte): Boolean {
        val bluetooth = observedBluetooth ?: return false
        if (!_state.value.connection.protocolReady || !beginCommand()) return false
        bluetooth.sendCommand(command)
        return true
    }

    fun sendBatteryCalibration(voltage: Float): Boolean {
        val bluetooth = observedBluetooth ?: return false
        if (!_state.value.connection.deviceReady || !beginCommand()) return false
        bluetooth.sendBatteryCalibration(voltage)
        return true
    }

    fun observeBle(btt: BluetoothInterface) {
        if (observedBluetooth === btt) return
        observedBluetooth = btt

        viewModelScope.launch {
            btt.status.collect { status ->
                if (status !is BleStatus.Connected) endCommand()
                _state.update { current ->
                    current.copy(
                        connection = current.connection.copy(
                            status = status,
                            protocolReady = status is BleStatus.Connected,
                            deviceReady = if (status is BleStatus.Connected) {
                                current.connection.deviceReady
                            } else {
                                false
                            },
                            rssiDbm = if (status is BleStatus.Connected) current.connection.rssiDbm else null,
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            btt.rssiDbm.collect { rssiDbm ->
                _state.update { current ->
                    current.copy(connection = current.connection.copy(rssiDbm = rssiDbm))
                }
            }
        }
        viewModelScope.launch {
            btt.deviceFrameUpdates.collect { update ->
                val frame = update.frame
                if (frame.headerReceivedAtMs >= commandSentAtMs) endCommand()
                val updatesActiveConfig = frame.initialConfiguration || update.confirmsConfigWrite
                val current = _state.value
                val configValues = frame.hardwareConfig.toStateValues(
                    frameType = frame.frameType,
                    previousResolution = current.hardwareConfig.latestObserved?.values?.resolution
                        ?: current.hardwareConfig.activeConfig?.values?.resolution
                        ?: SpectrumResolution.CHANNELS_1024,
                )
                if (updatesActiveConfig) {
                    appPreferences.saveActiveHardwareConfig(configValues)
                }
                _state.update { current ->
                    val liveSpectrum = frame.spectrumData?.let { values ->
                        val previousCounts = current.measurements.liveSpectrum
                            ?.counts?.takeIf { it.size == values.size }
                        SpectrumSnapshot(
                            channels = values.size,
                            frameType = frame.frameType,
                            counts = ImmutableDoubleSeries.copyOf(values),
                            delta = previousCounts?.let { previous ->
                                ImmutableDoubleSeries.copyOf(
                                    DoubleArray(values.size) { values[it] - previous[it] }
                                )
                            },
                            acquisitionTimeSeconds = frame.hardwareConfig.spectrometerTime,
                            pulseCount = frame.hardwareConfig.spectrometerPulse,
                            revision = (current.measurements.liveSpectrum?.revision ?: 0L) + 1,
                        )
                    } ?: current.measurements.liveSpectrum
                    val historySpectrum = frame.historyData?.let { values ->
                        SpectrumSnapshot(
                            channels = values.size,
                            frameType = frame.frameType,
                            counts = ImmutableDoubleSeries.copyOf(values),
                            // В протоколе у истории нет собственного времени и числа импульсов (байты 86..93 кадра - данные живого спектра); пока 0.
                            acquisitionTimeSeconds = 0u,
                            pulseCount = 0u,
                            revision = (current.measurements.historySpectrum?.revision ?: 0L) + 1,
                        )
                    } ?: current.measurements.historySpectrum
                    val hardwareConfig = current.hardwareConfig.copy(
                        latestObserved = ObservedHardwareConfig(
                            values = configValues,
                            frameType = frame.frameType,
                            receivedAtElapsedRealtimeMs = frame.completedAtMs,
                        ),
                        activeConfig = if (updatesActiveConfig) {
                            ActiveHardwareConfig(configValues)
                        } else {
                            current.hardwareConfig.activeConfig
                        },
                    )
                    val measurements = current.measurements.copy(
                        totalPulses = frame.totalPulses,
                        totalTimeSeconds = frame.measurementTime,
                        totalAvgCps = frame.avgCps,
                        cp1s = frame.pulsesPerSec,
                        temperatureCelsius = frame.temperature,
                        batteryVoltage = frame.batteryVoltage,
                        overload = frame.overload,
                        alarmInhibited = frame.inhibitAlarm,
                        spectrometerRunning = frame.spectrometerRunning,
                        liveSpectrum = liveSpectrum,
                        historySpectrum = historySpectrum,
                        lastFrameType = frame.frameType,
                        lastFrameReceivedAtElapsedMs = frame.completedAtMs,
                        dosimeterSamples = ImmutableDoubleSeries.copyOf(frame.dosimeterData),
                        revision = current.measurements.revision + 1,
                    )

                    /* MLEM-доза зависит только от спектра и калибровки: пересчитываем на каждом новом снапшоте, независимо от открытой вкладки */
                    val compensatedRate = if (liveSpectrum != null && liveSpectrum !== current.measurements.liveSpectrum) {
                        DoseRateCalculator.compensatedRate(
                            liveSpectrum,
                            hardwareConfig.activeConfig?.values ?: hardwareConfig.latestObserved?.values,
                        )
                    } else {
                        current.dose.compensatedRateMicroRoentgenPerHour
                    }

                    current.copy(
                        connection = current.connection.copy(
                            protocolReady = true,
                            deviceReady = true,
                        ),
                        measurements = measurements,
                        dose = DoseRateCalculator.calculate(measurements, hardwareConfig.activeConfig)
                            .copy(compensatedRateMicroRoentgenPerHour = compensatedRate),
                        hardwareConfig = hardwareConfig,
                        hardwareLog = frame.logEntries.toList(),
                    )
                }
                writeSpectrogramRow(_state.value)
                if (update.confirmsConfigWrite) {
                    _state.update { current ->
                        current.copy(
                            hardwareConfig = current.hardwareConfig.copy(
                                writePhase = HardwareConfigWritePhase.IDLE,
                                writeError = null,
                            )
                        )
                    }
                    _configWriteResults.tryEmit(true)
                }
            }
        }
    }

    /**
     * Одна строка спектрограммы на каждый новый снапшот живого спектра; кадры без спектра строку не пишут.
     * Время строки — разность времени набора с предыдущим снапшотом; если оно не выросло (сброс набора), строка пропускается.
     */
    private fun writeSpectrogramRow(state: AppUiState) {
        val snapshot = state.measurements.liveSpectrum ?: return
        val previous = lastSpectrogramSnapshot
        if (snapshot === previous) return
        lastSpectrogramSnapshot = snapshot
        val delta = snapshot.delta ?: return
        if (!state.spectrogramActive) return
        val seconds = snapshot.acquisitionTimeSeconds.toLong() - (previous?.acquisitionTimeSeconds?.toLong() ?: return)
        if (seconds <= 0) return
        spectrogram.write(delta, state.appSettings.graph.rejectedChannels.coerceAtLeast(0), seconds.toInt())
    }

    fun setStatusClockPage(pageIndex: Int) {
        _state.update { current ->
            current.copy(
                statusClock = current.statusClock.copy(
                    source = if (pageIndex == 0) StatusClockSource.SPECTROMETER else StatusClockSource.DEVICE,
                )
            )
        }
    }

    fun toggleStatusClockSeconds() {
        _state.update { current ->
            current.copy(
                statusClock = current.statusClock.copy(showSeconds = !current.statusClock.showSeconds)
            )
        }
    }
}

private fun HardwareConfig.toStateValues(
    frameType: Int,
    previousResolution: SpectrumResolution,
): HardwareConfigValues = HardwareConfigValues(
    soundFeedbackEnabled = soundKvant,
    soundFeedbackEveryTenth = click10,
    ledFeedbackEnabled = ledKvant,
    ledFeedbackEveryTenth = led10,
    level1 = level1,
    level2 = level2,
    level3 = level3,
    soundLevel1 = soundLevel1,
    soundLevel2 = soundLevel2,
    soundLevel3 = soundLevel3,
    vibrationLevel1 = vibroLevel1,
    vibrationLevel2 = vibroLevel2,
    vibrationLevel3 = vibroLevel3,
    autoStartSpectrometer = autoStartSpectrometer,
    cpsToMicroRoentgenPerHour = cps2ur,
    highVoltage = hVoltage.toInt(),
    highVoltageTemperatureCoefficient = hvTempCoef,
    comparator = comparator.toInt(),
    calCoefficientA = coef4096A,
    calCoefficientB = coef4096B,
    calCoefficientC = coef4096C,
    calCoefficientD = coef4096D,
    calCoefficientE = coef4096E,
    resolution = when (frameType) {
        1, 4 -> SpectrumResolution.CHANNELS_1024
        2, 5 -> SpectrumResolution.CHANNELS_2048
        3, 6 -> SpectrumResolution.CHANNELS_4096
        else -> previousResolution
    },
    acquireValue = acquireValue.toInt(),
    sampleTime = sampleTime.toInt(),
)
