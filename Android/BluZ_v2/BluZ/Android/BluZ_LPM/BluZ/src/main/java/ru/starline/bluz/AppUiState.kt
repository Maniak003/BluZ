package ru.starline.bluz

enum class AppLoadStatus {
    LOADING,
    READY,
    FAILED,
}

data class AppInitializationState(
    val status: AppLoadStatus = AppLoadStatus.LOADING,
    val error: String? = null,
)

enum class DoseUnitMode {
    MICRO_ROENTGEN,
    MICRO_SIEVERT,
}

enum class ThemeMode {
    DAY,
    NIGHT,
}

enum class StatusClockSource {
    DEVICE,
    SPECTROMETER,
}

data class StatusClockState(
    val source: StatusClockSource = StatusClockSource.SPECTROMETER,
    val showSeconds: Boolean = false,
)

enum class SpectrumGraphType {
    LINE,
    HISTOGRAM,
}

enum class SpectrumExportFormat {
    BQMON,
    SPE,
}

enum class TrackExportFormat {
    KML,
    GPX,
}

data class GraphColors(
    val dosimeter: Int? = null,
    val dosimeterSma: Int? = null,
    val spectrumLineLinear: Int? = null,
    val spectrumLineLogarithmic: Int? = null,
    val spectrumLineBackgroundLinear: Int? = null,
    val spectrumLineBackgroundLogarithmic: Int? = null,
    val spectrumBarLinear: Int? = null,
    val spectrumBarLogarithmic: Int? = null,
    val spectrumBarBackgroundLinear: Int? = null,
    val spectrumBarBackgroundLogarithmic: Int? = null,
)

data class GraphSettings(
    /** Цвета ночной темы (ключи prefs без суффикса — как до разделения тем). */
    val colors: GraphColors = GraphColors(),
    val colorsDay: GraphColors = GraphColors(),
    val spectrumType: SpectrumGraphType = SpectrumGraphType.LINE,
    val smoothingWindow: Int = 5,
    val rejectedChannels: Int = 10,
    val spectrumZoom: Float = 1f,
    val paddingLeft: Int = 0,
    val paddingRight: Int = 0,
)

data class AppSettings(
    val selectedDeviceAddress: String = "",
    val doseUnitMode: DoseUnitMode = DoseUnitMode.MICRO_ROENTGEN,
    val showBatteryPercent: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.NIGHT,
    val fullScreen: Boolean = false,
    val graph: GraphSettings = GraphSettings(),
    val spectrumExportFormat: SpectrumExportFormat = SpectrumExportFormat.BQMON,
    val trackExportFormat: TrackExportFormat = TrackExportFormat.KML,
    val applicationLogLevel: Int = 0,
    val selectedDetectorId: Long? = null,
)

data class DeviceConnectionState(
    val status: BleStatus = BleStatus.Disconnected,
    val protocolReady: Boolean = false,
    val deviceReady: Boolean = false,
    /** Команда отправлена, ответного кадра ещё нет: новые команды не принимаются. */
    val commandBusy: Boolean = false,
    val connectedAddress: String? = null,
    val rssiDbm: Int? = null,
)

class ImmutableDoubleSeries private constructor(
    private val values: DoubleArray,
) {
    val size: Int
        get() = values.size

    operator fun get(index: Int): Double = values[index]

    fun toDoubleArray(): DoubleArray = values.copyOf()

    override fun equals(other: Any?): Boolean =
        this === other || (other is ImmutableDoubleSeries && values.contentEquals(other.values))

    override fun hashCode(): Int = values.contentHashCode()

    companion object {
        fun copyOf(values: DoubleArray): ImmutableDoubleSeries =
            ImmutableDoubleSeries(values.copyOf())

        fun zeros(size: Int): ImmutableDoubleSeries =
            ImmutableDoubleSeries(DoubleArray(size))
    }
}

data class MeasurementState(
    val totalPulses: UInt? = null,
    val totalTimeSeconds: UInt? = null,
    val totalAvgCps: Float? = null,
    val cp1s: UInt? = null,
    val temperatureCelsius: Float? = null,
    val batteryVoltage: Float? = null,
    val overload: Boolean? = null,
    val alarmInhibited: Boolean? = null,
    val spectrometerRunning: Boolean? = null,
    val liveSpectrum: SpectrumSnapshot? = null,
    val historySpectrum: SpectrumSnapshot? = null,
    val lastFrameType: Int? = null,
    val lastFrameReceivedAtElapsedMs: Long? = null,
    val dosimeterSamples: ImmutableDoubleSeries? = null,
    val revision: Long = 0,
)

data class SpectrumSnapshot(
    val channels: Int,
    val frameType: Int,
    val counts: ImmutableDoubleSeries,
    /** Разница с предыдущим кадром живого спектра; null для первого кадра, смены разрешения и истории. */
    val delta: ImmutableDoubleSeries? = null,
    val acquisitionTimeSeconds: UInt,
    val pulseCount: UInt,
    val revision: Long,
)

enum class DoseAlarmLevel {
    NORMAL,
    LEVEL_1,
    LEVEL_2,
    LEVEL_3,
    OVERLOAD,
}

data class DoseDisplayState(
    val currentRateMicroRoentgenPerHour: Float? = null,
    val averageRateMicroRoentgenPerHour: Float? = null,
    val spectrometerAverageRateMicroRoentgenPerHour: Float? = null,
    val spectrometerAverageCps: Float? = null,
    val compensatedRateMicroRoentgenPerHour: Float? = null,
    val uncertaintyPercent: Float? = null,
    val alarmLevel: DoseAlarmLevel = DoseAlarmLevel.NORMAL,
)

enum class SpectrumResolution(val channels: Int) {
    CHANNELS_1024(1024),
    CHANNELS_2048(2048),
    CHANNELS_4096(4096),
}

data class HardwareConfigValues(
    val soundFeedbackEnabled: Boolean = false,
    val soundFeedbackEveryTenth: Boolean = false,
    val ledFeedbackEnabled: Boolean = false,
    val ledFeedbackEveryTenth: Boolean = false,
    val level1: Int = 0,
    val level2: Int = 0,
    val level3: Int = 0,
    val soundLevel1: Boolean = true,
    val soundLevel2: Boolean = true,
    val soundLevel3: Boolean = true,
    val vibrationLevel1: Boolean = true,
    val vibrationLevel2: Boolean = true,
    val vibrationLevel3: Boolean = true,
    val autoStartSpectrometer: Boolean = false,
    val cpsToMicroRoentgenPerHour: Float = 0f,
    val highVoltage: Int = 0,
    val highVoltageTemperatureCoefficient: Int = 0,
    val comparator: Int = 0,
    val calCoefficientA: Float = 0f,
    val calCoefficientB: Float = 0f,
    val calCoefficientC: Float = 0f,
    val calCoefficientD: Float = 0f,
    val calCoefficientE: Float = 0f,
    val resolution: SpectrumResolution = SpectrumResolution.CHANNELS_1024,
    val acquireValue: Int = 100,
    val sampleTime: Int = 0,
)

data class ActiveHardwareConfig(
    val values: HardwareConfigValues,
)

data class ObservedHardwareConfig(
    val values: HardwareConfigValues,
    val frameType: Int,
    val receivedAtElapsedRealtimeMs: Long,
)

enum class HardwareConfigWritePhase {
    IDLE,
    WRITING,
    FAILED,
}

data class HardwareConfigState(
    val activeConfig: ActiveHardwareConfig? = null,
    val latestObserved: ObservedHardwareConfig? = null,
    val writePhase: HardwareConfigWritePhase = HardwareConfigWritePhase.IDLE,
    val writeError: String? = null,
)

data class SpectrumDisplayState(
    val dnlEnabled: Boolean = false,
    val smaEnabled: Boolean = false,
    val markerEnabled: Boolean = false,
    val horizontalOffset: Float = 0f,
)

data class HistoryDisplayState(
    val dnlEnabled: Boolean = false,
    val smaEnabled: Boolean = false,
    val zoom: Float = 1f,
    val horizontalOffset: Float = 0f,
    val showClockSeconds: Boolean = false,
)

data class DosimeterDisplayState(
    val minimumCps: Double? = null,
    val maximumCps: Double? = null,
)

data class DetectorSummary(
    val id: Long,
    val name: String,
    val changedAtEpochMillis: Long,
)

data class DetectorState(
    val available: List<DetectorSummary> = emptyList(),
    val chiVectorLoaded: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class TrackSummary(
    val id: Long,
    val name: String,
    val createdAtEpochSeconds: Long,
    val isActive: Boolean,
    val isHidden: Boolean,
    val cpsToMicroRoentgenPerHour: Float,
)

data class TrackPoint(
    val id: Long,
    val trackId: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val cps: Float,
    val altitudeMeters: Double,
    val speedMetersPerSecond: Float,
    val magneticFieldMicrotesla: Double,
    val timestampEpochSeconds: Long,
)

data class TrackState(
    val tracks: List<TrackSummary> = emptyList(),
    val activeTrackId: Long? = null,
    val selectedTrackId: Long? = null,
    val recordingTrackId: Long? = null,
    val displayedTrackId: Long? = null,
    val displayedPoints: List<TrackPoint> = emptyList(),
    val latestRecordedPoint: TrackPoint? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class AppLogEntry(
    val id: Long,
    val timestampEpochMillis: Long,
    val level: Int,
    val message: String,
)

typealias HardwareLogEntry = LogEntry
typealias CalibrationState = AutoCalibrationController.State

data class AppUiState(
    val initialization: AppInitializationState = AppInitializationState(),
    val connection: DeviceConnectionState = DeviceConnectionState(),
    val statusClock: StatusClockState = StatusClockState(),
    val measurements: MeasurementState = MeasurementState(),
    val dose: DoseDisplayState = DoseDisplayState(),
    val spectrogramActive: Boolean = false,
    val spectrumDisplay: SpectrumDisplayState = SpectrumDisplayState(),
    val historyDisplay: HistoryDisplayState = HistoryDisplayState(),
    val dosimeterDisplay: DosimeterDisplayState = DosimeterDisplayState(),
    val appSettings: AppSettings = AppSettings(),
    val hardwareConfig: HardwareConfigState = HardwareConfigState(),
    val detector: DetectorState = DetectorState(),
    val track: TrackState = TrackState(),
    val hardwareLog: List<HardwareLogEntry> = emptyList(),
    val calibration: CalibrationState = CalibrationState(),
)