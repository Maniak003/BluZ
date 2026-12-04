package ru.starline.bluz

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalUnsignedTypes::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val appPreferences = AppPreferences(application)
    private val _state = MutableStateFlow(
        AppUiState(appSettings = appPreferences.loadAppSettings())
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()
    private var observedBluetooth: BluetoothInterface? = null
    private val spectrumCalibration = energyCalculator()

    fun clearSpectrumCalibrationPoints() = spectrumCalibration.clearCalibration()

    fun addSpectrumCalibrationPoint(channel: Double, energyKeV: Double) {
        spectrumCalibration.addCalibrationPoint(channel, energyKeV)
    }

    fun spectrumCalibrationPoints(): List<Pair<Double, Double>> =
        spectrumCalibration.getCalibrationPoints()

    fun fitSpectrumCalibration(degree: Int): energyCalculator.CalibrationResult =
        spectrumCalibration.fitCalibration(spectrumCalibration.getCalibrationPoints(), degree)

    fun spectrumEnergyAt(channel: Int, resolution: SpectrumResolution): Float? {
        val config = _state.value.hardwareConfig.draft
            ?: _state.value.hardwareConfig.activeConfig?.values
            ?: return null
        return energyCalculator().run {
            init(
                config.calCoefficientA,
                config.calCoefficientB,
                config.calCoefficientC,
                config.calCoefficientD,
                config.calCoefficientE,
                when (resolution) {
                    SpectrumResolution.CHANNELS_1024 -> 0
                    SpectrumResolution.CHANNELS_2048 -> 1
                    SpectrumResolution.CHANNELS_4096 -> 2
                },
            )
            channelToEnergy(
                channel,
                when (resolution) {
                    SpectrumResolution.CHANNELS_1024 -> 0
                    SpectrumResolution.CHANNELS_2048 -> 1
                    SpectrumResolution.CHANNELS_4096 -> 2
                },
            )
        }
    }

    fun updateHardwareConfigDraft(config: HardwareConfigValues) {
        _state.update { current ->
            current.copy(hardwareConfig = current.hardwareConfig.copy(draft = config))
        }
    }

    fun updateAppSettings(settings: AppSettings, persist: Boolean = true) {
        if (persist) appPreferences.saveAppSettings(settings)
        _state.update { current -> current.copy(appSettings = settings) }
    }

    fun updateSpectrumDisplay(display: SpectrumDisplayState) {
        _state.update { current -> current.copy(spectrumDisplay = display) }
    }

    fun updateHistoryDisplay(display: HistoryDisplayState) {
        _state.update { current -> current.copy(historyDisplay = display) }
    }

    fun clearHistorySpectrum() {
        _state.update { current ->
            if (current.historySpectrum == null) current
            else current.copy(historySpectrum = null)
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

    fun updateCompensatedDose(rateMicroRoentgenPerHour: Float) {
        _state.update { current ->
            if (current.dose.compensatedRateMicroRoentgenPerHour == rateMicroRoentgenPerHour) {
                current
            } else {
                current.copy(
                    dose = current.dose.copy(compensatedRateMicroRoentgenPerHour = rateMicroRoentgenPerHour)
                )
            }
        }
    }

    fun sendDeviceCommand(command: UByte): Boolean {
        val bluetooth = observedBluetooth ?: return false
        if (!_state.value.connection.protocolReady) return false
        bluetooth.sendCommand(command)
        return true
    }

    fun observeBle(btt: BluetoothInterface) {
        if (observedBluetooth === btt) return
        observedBluetooth = btt

        viewModelScope.launch {
            btt.status.collect { status ->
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
                val current = _state.value
                val configValues = frame.hardwareConfig.toStateValues(
                    frameType = frame.frameType,
                    previousResolution = current.hardwareConfig.latestObserved?.values?.resolution
                        ?: current.hardwareConfig.activeConfig?.values?.resolution
                        ?: SpectrumResolution.CHANNELS_1024,
                )
                if (update.shouldUpdateActiveConfig) {
                    appPreferences.saveActiveHardwareConfig(configValues)
                }
                _state.update { current ->
                    val liveSpectrum = frame.spectrumData?.let { values ->
                        SpectrumSnapshot(
                            channels = values.size,
                            frameType = frame.frameType,
                            counts = ImmutableDoubleSeries.copyOf(values),
                            revision = (current.liveSpectrum?.revision ?: 0L) + 1,
                        )
                    } ?: current.liveSpectrum
                    val historySpectrum = frame.historyData?.let { values ->
                        SpectrumSnapshot(
                            channels = values.size,
                            frameType = frame.frameType,
                            counts = ImmutableDoubleSeries.copyOf(values),
                            revision = (current.historySpectrum?.revision ?: 0L) + 1,
                        )
                    } ?: current.historySpectrum
                    val hardwareConfig = current.hardwareConfig.copy(
                        latestObserved = ObservedHardwareConfig(
                            values = configValues,
                            frameType = frame.frameType,
                            receivedAtElapsedRealtimeMs = frame.completedAtMs,
                        ),
                        activeConfig = if (update.shouldUpdateActiveConfig) {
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
                        spectrometerTimeSeconds = frame.hardwareConfig.spectrometerTime,
                        spectrometerPulses = frame.hardwareConfig.spectrometerPulse,
                        lastFrameType = frame.frameType,
                        lastFrameReceivedAtElapsedMs = frame.completedAtMs,
                        dosimeterSamples = ImmutableDoubleSeries.copyOf(frame.dosimeterData),
                        revision = current.measurements.revision + 1,
                    )

                    current.copy(
                        connection = current.connection.copy(
                            protocolReady = true,
                            deviceReady = true,
                        ),
                        measurements = measurements,
                        dose = DoseRateCalculator.calculate(measurements, hardwareConfig.activeConfig),
                        liveSpectrum = liveSpectrum,
                        historySpectrum = historySpectrum,
                        hardwareConfig = hardwareConfig,
                        hardwareLog = frame.logEntries.toList(),
                    )
                }
            }
        }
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
