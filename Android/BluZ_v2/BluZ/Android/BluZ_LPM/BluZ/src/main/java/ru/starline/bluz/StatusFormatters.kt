package ru.starline.bluz

import android.content.Context

object BatteryDisplayFormatter {
    fun format(voltage: Float, showPercent: Boolean): String =
        if (showPercent) "${batteryPercent(voltage)}%" else "%.2fV".format(voltage)

    private fun batteryPercent(voltage: Float): Int {
        val table = listOf(
            4.20f to 100,
            4.10f to 90,
            4.00f to 80,
            3.90f to 70,
            3.80f to 50,
            3.70f to 30,
            3.60f to 15,
            3.50f to 10,
            3.30f to 5,
            3.00f to 1,
            2.90f to 0,
        )
        if (voltage >= table.first().first) return 100
        if (voltage <= table.last().first) return 0
        for (index in 0 until table.lastIndex) {
            val (highVoltage, highPercent) = table[index]
            val (lowVoltage, lowPercent) = table[index + 1]
            if (voltage in lowVoltage..highVoltage) {
                val ratio = (voltage - lowVoltage) / (highVoltage - lowVoltage)
                return (lowPercent + ratio * (highPercent - lowPercent)).toInt().coerceIn(0, 100)
            }
        }
        return 0
    }
}

object ClockDisplayFormatter {
    fun format(context: Context, totalSeconds: UInt, showSeconds: Boolean): String {
        val seconds = totalSeconds.toInt()
        if (showSeconds) return context.getString(R.string.clock_seconds, seconds)
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val minutes = (seconds % 3_600) / 60
        val remainder = seconds % 60
        return if (days > 0) {
            "%02d:%02d:%02d:%02d".format(days, hours, minutes, remainder)
        } else {
            "%02d:%02d:%02d".format(hours, minutes, remainder)
        }
    }
}

object DoseDisplayFormatter {
    fun formatMicroRoentgenPerHour(
        context: Context,
        value: Float,
        useSievert: Boolean,
    ): Pair<String, String> {
        var displayValue = if (useSievert) value * 0.01f else value
        val units = if (useSievert) {
            listOf(
                context.getString(R.string.setup_unit_usvh),
                context.getString(R.string.unit_msvh),
                context.getString(R.string.unit_svh),
            )
        } else {
            listOf(
                context.getString(R.string.setup_unit_urh),
                context.getString(R.string.unit_mrh),
                context.getString(R.string.unit_rh),
            )
        }
        val format = when {
            displayValue >= 1_000_000f -> {
                displayValue /= 1_000_000f
                "%.3f"
            }
            displayValue >= 1_000f -> {
                displayValue /= 1_000f
                "%.3f"
            }
            useSievert -> "%.3f"
            else -> "%.2f"
        }
        val microUnitValue = value * if (useSievert) 0.01f else 1f
        val unitIndex = when {
            microUnitValue >= 1_000_000f -> 2
            microUnitValue >= 1_000f -> 1
            else -> 0
        }
        return format.format(displayValue) to units[unitIndex]
    }
}