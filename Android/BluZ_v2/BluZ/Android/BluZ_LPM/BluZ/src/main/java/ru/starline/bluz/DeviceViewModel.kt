package ru.starline.bluz

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DeviceUiState(
    val bleStatus: BleStatus = BleStatus.Disconnected,
    val totalPulses: UInt = 0u,
    val pulsesPerSec: UInt = 0u,
    val avgCps: Float = 0f,
    val measurementTime: UInt = 0u,
    val temperature: Float = 0f,
    val batteryVoltage: Float = 0f,
    val overload: Boolean = false,
    val frameType: Int = 0,
    val dosimeterData: DoubleArray = DoubleArray(512),
    val logEntries: List<LogEntry> = emptyList(),
    val spectrumData: DoubleArray? = null,
    val historyData: DoubleArray? = null,
) {
    // DoubleArray doesn't participate in data class equals/hashCode —
    // override to prevent spurious recompositions if we ever use Compose.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DeviceUiState) return false
        return bleStatus == other.bleStatus &&
                totalPulses == other.totalPulses &&
                pulsesPerSec == other.pulsesPerSec &&
                avgCps == other.avgCps &&
                measurementTime == other.measurementTime &&
                temperature == other.temperature &&
                batteryVoltage == other.batteryVoltage &&
                overload == other.overload &&
                frameType == other.frameType &&
                dosimeterData.contentEquals(other.dosimeterData) &&
                logEntries == other.logEntries &&
                (spectrumData == null) == (other.spectrumData == null) &&
                (historyData == null) == (other.historyData == null)
    }

    override fun hashCode(): Int = bleStatus.hashCode()
}

@OptIn(ExperimentalUnsignedTypes::class)
class DeviceViewModel : ViewModel() {

    private val _state = MutableStateFlow(DeviceUiState())
    val state: StateFlow<DeviceUiState> = _state.asStateFlow()

    fun observeBle(btt: BluetoothInterface) {
        viewModelScope.launch {
            btt.status.collect { status ->
                _state.value = _state.value.copy(bleStatus = status)
            }
        }
        viewModelScope.launch {
            btt.frameApplied.collect {
                val frameType = GO.lastFrameType
                val channels = when (frameType) {
                    1, 4 -> 1024
                    2, 5 -> 2048
                    3, 6 -> 4096
                    else -> 0
                }
                _state.value = DeviceUiState(
                    bleStatus     = _state.value.bleStatus,
                    totalPulses   = GO.PCounter,
                    pulsesPerSec  = GO.pulsePerSec,
                    avgCps        = GO.cps,
                    measurementTime = GO.messTm,
                    temperature   = GO.tempMC,
                    batteryVoltage = GO.battLevel,
                    overload      = GO.overloadFlag,
                    frameType     = frameType,
                    dosimeterData = GO.drawDOZIMETER.dozimeterData.copyOf(),
                    logEntries    = GO.drawLOG.logData.map { LogEntry(it.tm, it.act) },
                    spectrumData  = if (frameType in 1..3) GO.drawSPECTER.spectrData.copyOf(channels) else null,
                    historyData   = if (frameType in 4..6) GO.drawHISTORY.historyData.copyOf(channels) else null,
                )
            }
        }
    }
}
