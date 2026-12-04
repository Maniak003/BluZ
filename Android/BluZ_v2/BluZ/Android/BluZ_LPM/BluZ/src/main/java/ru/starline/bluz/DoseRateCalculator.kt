package ru.starline.bluz

import kotlin.math.round

object DoseRateCalculator {
    fun calculate(
        measurements: MeasurementState,
        activeConfig: ActiveHardwareConfig?,
    ): DoseDisplayState {
        val config = activeConfig?.values
        val coefficient = config?.cpsToMicroRoentgenPerHour
        val hasCoefficient = coefficient != null && coefficient > 0f && coefficient.isFinite()

        val currentRate = measurements.cp1s?.toFloat()?.takeIf { hasCoefficient }
            ?.let { cpsToMicroRoentgenPerHour(it, coefficient!!) }
        val averageRate = measurements.totalAvgCps?.takeIf { hasCoefficient }
            ?.let { cpsToMicroRoentgenPerHour(it, coefficient!!) }
        val spectrometerAverageRate = if (
            hasCoefficient && measurements.spectrometerTimeSeconds != null && measurements.spectrometerPulses != null
        ) {
            val spectrometerCps = if (measurements.spectrometerTimeSeconds > 0u) {
                measurements.spectrometerPulses.toFloat() / measurements.spectrometerTimeSeconds.toFloat()
            } else {
                0f
            }
            cpsToMicroRoentgenPerHour(spectrometerCps, coefficient!!)
        } else {
            null
        }

        val alarmLevel = when {
            measurements.overload == true -> DoseAlarmLevel.OVERLOAD
            currentRate != null && config != null && config.level3 > 0 && currentRate > config.level3 -> DoseAlarmLevel.LEVEL_3
            currentRate != null && config != null && config.level2 > 0 && currentRate > config.level2 -> DoseAlarmLevel.LEVEL_2
            currentRate != null && config != null && config.level1 > 0 && currentRate > config.level1 -> DoseAlarmLevel.LEVEL_1
            else -> DoseAlarmLevel.NORMAL
        }

        return DoseDisplayState(
            currentRateMicroRoentgenPerHour = currentRate,
            averageRateMicroRoentgenPerHour = averageRate,
            spectrometerAverageRateMicroRoentgenPerHour = spectrometerAverageRate,
            alarmLevel = alarmLevel,
        )
    }

    fun cpsToMicroRoentgenPerHour(cps: Float, coefficient: Float): Float =
        round(cps * coefficient * 100f) / 100f
}