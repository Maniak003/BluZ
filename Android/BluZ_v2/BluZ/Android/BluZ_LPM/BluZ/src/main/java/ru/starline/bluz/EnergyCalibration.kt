package ru.starline.bluz

import kotlin.math.abs

/**
 * Неизменяемая энергетическая калибровка: полином `E = a·x⁴ + b·x³ + c·x² + d·x + e`,
 * где `x` - номер канала, приведённый к шкале 4096 каналов. Строится из
 * [HardwareConfigValues] (см. [energyCalibration]); при смене конфига создаётся новый
 * экземпляр, поэтому читателям из разных потоков синхронизация не нужна.
 */
data class EnergyCalibration(
    val a: Float = 0f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 0f,
    val e: Float = 0f,
) {
    /** `false`, если коэффициенты старших степеней нулевые: калибровка не задана или шкала 1:1. */
    val isCalibrated: Boolean get() = a != 0f || b != 0f || c != 0f

    /** Энергия в кэВ для [channel] спектра из [channels] каналов (1024, 2048 или 4096). */
    fun channelToEnergy(channel: Int, channels: Int): Float {
        val x = scaledChannel(channel, channels).toDouble()
        // Схема Горнера: (((a*x + b)*x + c)*x + d)*x + e
        val result = (((a.toDouble() * x + b.toDouble()) * x + c.toDouble()) * x + d.toDouble()) * x + e.toDouble()
        return result.toFloat()
    }

    /** Канал спектра из [channels] каналов для [energy] кэВ, `-1` если энергия вне диапазона. */
    fun energyToChannel(energy: Float, channels: Int): Int {
        val target = energy.toDouble()
        val minCh = 0
        val maxCh = channels - 1

        val eMin = channelToEnergy(minCh, channels).toDouble()
        val eMax = channelToEnergy(maxCh, channels).toDouble()
        if (target < minOf(eMin, eMax) || target > maxOf(eMin, eMax)) {
            return -1
        }

        var low = minCh
        var high = maxCh
        repeat(30) {
            val mid = (low + high) / 2
            val eMid = channelToEnergy(mid, channels).toDouble()
            if (abs(eMid - target) < 0.01) return mid  // точность 0.01 кэВ
            if ((eMid < target) == (eMin < eMax)) {
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return (low + high) / 2
    }

    private fun scaledChannel(channel: Int, channels: Int): Int = when (channels) {
        2048 -> 2 * channel
        4096 -> channel
        else -> 4 * channel
    }
}

fun HardwareConfigValues.energyCalibration(): EnergyCalibration = EnergyCalibration(
    a = calCoefficientA,
    b = calCoefficientB,
    c = calCoefficientC,
    d = calCoefficientD,
    e = calCoefficientE,
)
