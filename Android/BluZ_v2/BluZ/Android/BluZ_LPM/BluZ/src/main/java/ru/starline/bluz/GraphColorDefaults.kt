package ru.starline.bluz

import android.content.Context
import androidx.core.content.ContextCompat

/** Linear/logarithmic spectrum colors for [type]; unset colors fall back to the theme defaults. */
fun GraphColors.spectrum(type: SpectrumGraphType, context: Context): Pair<Int, Int> =
    if (type == SpectrumGraphType.LINE) {
        (spectrumLineLinear ?: ContextCompat.getColor(context, R.color.specterColorLin)) to
            (spectrumLineLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorLog))
    } else {
        (spectrumBarLinear ?: ContextCompat.getColor(context, R.color.specterColorLinGisto)) to
            (spectrumBarLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorLogGisto))
    }

/** Linear/logarithmic background colors for [type]; unset colors fall back to the theme defaults. */
fun GraphColors.background(type: SpectrumGraphType, context: Context): Pair<Int, Int> =
    if (type == SpectrumGraphType.LINE) {
        (spectrumLineBackgroundLinear ?: ContextCompat.getColor(context, R.color.specterColorFone)) to
            (spectrumLineBackgroundLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorFoneLg))
    } else {
        (spectrumBarBackgroundLinear ?: ContextCompat.getColor(context, R.color.specterColorFoneGisto)) to
            (spectrumBarBackgroundLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorFoneLgGisto))
    }

/** Цвета графиков активной темы: дневной или ночной набор. */
fun GraphSettings.activeColors(context: Context): GraphColors =
    if (ThemePrefs.isDayTheme(context)) colorsDay else colors

/** Копия настроек с заменой цветов активной темы. */
fun GraphSettings.withActiveColors(context: Context, newColors: GraphColors): GraphSettings =
    if (ThemePrefs.isDayTheme(context)) copy(colorsDay = newColors) else copy(colors = newColors)
