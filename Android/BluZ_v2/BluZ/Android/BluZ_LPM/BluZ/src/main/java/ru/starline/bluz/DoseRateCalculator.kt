package ru.starline.bluz

import kotlin.math.pow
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
        val spectrometerAverageCps = if (
            measurements.liveSpectrum != null
        ) {
            if (measurements.liveSpectrum.acquisitionTimeSeconds > 0u) {
                measurements.liveSpectrum.pulseCount.toFloat() / measurements.liveSpectrum.acquisitionTimeSeconds.toFloat()
            } else {
                0f
            }
        } else {
            null
        }
        val spectrometerAverageRate = if (
            hasCoefficient && spectrometerAverageCps != null
        ) {
            cpsToMicroRoentgenPerHour(spectrometerAverageCps, coefficient!!)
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
            spectrometerAverageCps = spectrometerAverageCps,
            alarmLevel = alarmLevel,
        )
    }

    /** MLEM-компенсированная мощность дозы по снапшоту; 0, если калибровка не задана. */
    fun compensatedRate(snapshot: SpectrumSnapshot, config: HardwareConfigValues?): Float {
        if (config == null) return 0f
        if (config.calCoefficientA == 0f && config.calCoefficientB == 0f && config.calCoefficientC == 0f) return 0f
        val channel = 4095.0
        val maxEnergy = config.calCoefficientA * channel.pow(4) +
            config.calCoefficientB * channel.pow(3) +
            config.calCoefficientC * channel.pow(2) +
            config.calCoefficientD * channel +
            config.calCoefficientE
        if (maxEnergy <= 0) return 0f
        return DoseCalculator.calculateH10DoseSafe(
            DoseCalculator.chiVectorOrg,
            snapshot.counts.toDoubleArray(),
            false,
            snapshot.acquisitionTimeSeconds.toDouble(),
            maxEnergy.toFloat()
        ).toFloat()
    }

    fun cpsToMicroRoentgenPerHour(cps: Float, coefficient: Float): Float =
        round(cps * coefficient * 100f) / 100f
}