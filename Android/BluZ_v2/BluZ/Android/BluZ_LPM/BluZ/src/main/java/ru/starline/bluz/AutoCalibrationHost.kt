package ru.starline.bluz

/**
 * Device/state bridge for [AutoCalibrationController].
 * Keeps the controller free of global state writes and View/Context ownership.
 */
interface AutoCalibrationHost {
    /** Последний подтверждённый прибором слепок настроек. */
    fun activeConfig(): HardwareConfigValues

    /**
     * Записывает конфигурацию в прибор и возвращается после подтверждения,
     * когда [activeConfig] уже отражает ответ прибора. `false` — запись не подтверждена.
     */
    suspend fun writeConfig(config: HardwareConfigValues): Boolean

    fun sendCommand(command: UByte): Boolean

    fun spectrumCopy(channels: Int): DoubleArray

    fun isSpectrometerRunning(): Boolean

    fun getString(resId: Int, vararg formatArgs: Any): String
}
