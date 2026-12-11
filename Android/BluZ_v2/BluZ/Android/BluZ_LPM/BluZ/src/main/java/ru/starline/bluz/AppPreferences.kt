package ru.starline.bluz

import android.content.Context
import android.content.SharedPreferences

class AppPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = context.applicationContext.getSharedPreferences(
        "device.properties",
        Context.MODE_PRIVATE,
    )

    fun isSievert(): Boolean = preferences.getInt(KEY_UNITS, 0) == 1

    fun loadAppSettings(): AppSettings = AppSettings(
        selectedDeviceAddress = preferences.getString(KEY_ADDRESS, "").orEmpty(),
        doseUnitMode = if (preferences.getInt(KEY_UNITS, 0) == 1) {
            DoseUnitMode.MICRO_SIEVERT
        } else {
            DoseUnitMode.MICRO_ROENTGEN
        },
        showBatteryPercent = preferences.getBoolean(KEY_SHOW_BATTERY_PERCENT, false),
        themeMode = if (ThemePrefs.isDayTheme(appContext)) ThemeMode.DAY else ThemeMode.NIGHT,
        fullScreen = preferences.getBoolean(KEY_FULL_SCREEN, false),
        graph = GraphSettings(
            colors = loadColors(""),
            colorsDay = loadColors(DAY_COLOR_SUFFIX),
            spectrumType = if (preferences.getInt(KEY_SPECTRUM_GRAPH_TYPE, 0) == 1) {
                SpectrumGraphType.HISTOGRAM
            } else {
                SpectrumGraphType.LINE
            },
            smoothingWindow = preferences.getInt(KEY_SMA_WINDOW, 5).coerceAtLeast(3),
            rejectedChannels = preferences.getInt(KEY_REJECTED_CHANNELS, 10),
            spectrumZoom = preferences.getFloat(KEY_X_ZOOM, 1f).takeIf { it > 0f } ?: 1f,
            paddingLeft = preferences.getInt(KEY_PADDING_LEFT, 0),
            paddingRight = preferences.getInt(KEY_PADDING_RIGHT, 0),
        ),
        spectrumExportFormat = if (preferences.getInt(KEY_SPECTRUM_EXPORT_FORMAT, 0) == 1) {
            SpectrumExportFormat.SPE
        } else {
            SpectrumExportFormat.BQMON
        },
        trackExportFormat = if (preferences.getInt(KEY_TRACK_EXPORT_FORMAT, 0) == 1) {
            TrackExportFormat.GPX
        } else {
            TrackExportFormat.KML
        },
        applicationLogLevel = preferences.getInt(KEY_LOG_LEVEL, 0),
        selectedDetectorId = preferences.getInt(KEY_DETECTOR, 0).takeIf { it > 0 }?.toLong(),
    )

    fun saveAppSettings(settings: AppSettings) {
        preferences.edit()
            .putString(KEY_ADDRESS, settings.selectedDeviceAddress)
            .putInt(KEY_UNITS, if (settings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT) 1 else 0)
            .putBoolean(KEY_SHOW_BATTERY_PERCENT, settings.showBatteryPercent)
            .putBoolean(KEY_FULL_SCREEN, settings.fullScreen)
            .putColors(settings.graph.colors, "")
            .putColors(settings.graph.colorsDay, DAY_COLOR_SUFFIX)
            .putInt(KEY_SPECTRUM_GRAPH_TYPE, if (settings.graph.spectrumType == SpectrumGraphType.HISTOGRAM) 1 else 0)
            .putInt(KEY_SMA_WINDOW, settings.graph.smoothingWindow)
            .putInt(KEY_REJECTED_CHANNELS, settings.graph.rejectedChannels)
            .putFloat(KEY_X_ZOOM, settings.graph.spectrumZoom)
            .putInt(KEY_PADDING_LEFT, settings.graph.paddingLeft)
            .putInt(KEY_PADDING_RIGHT, settings.graph.paddingRight)
            .putInt(KEY_SPECTRUM_EXPORT_FORMAT, if (settings.spectrumExportFormat == SpectrumExportFormat.SPE) 1 else 0)
            .putInt(KEY_TRACK_EXPORT_FORMAT, if (settings.trackExportFormat == TrackExportFormat.GPX) 1 else 0)
            .putInt(KEY_LOG_LEVEL, settings.applicationLogLevel)
            .putInt(KEY_DETECTOR, settings.selectedDetectorId?.toInt() ?: 0)
            .apply()
        ThemePrefs.setDayTheme(appContext, settings.themeMode == ThemeMode.DAY)
    }

    fun loadActiveHardwareConfig(): HardwareConfigValues {
        val soundFeedback = preferences.getInt(KEY_SOUND_FEEDBACK, 0)
        val ledFeedback = preferences.getInt(KEY_LED_FEEDBACK, 0)
        return HardwareConfigValues(
            soundFeedbackEnabled = soundFeedback != 0,
            soundFeedbackEveryTenth = soundFeedback == 2,
            ledFeedbackEnabled = ledFeedback != 0,
            ledFeedbackEveryTenth = ledFeedback == 2,
            level1 = preferences.getInt(KEY_LEVEL_1, 0),
            level2 = preferences.getInt(KEY_LEVEL_2, 0),
            level3 = preferences.getInt(KEY_LEVEL_3, 0),
            soundLevel1 = preferences.getBoolean(KEY_SOUND_LEVEL_1, true),
            soundLevel2 = preferences.getBoolean(KEY_SOUND_LEVEL_2, true),
            soundLevel3 = preferences.getBoolean(KEY_SOUND_LEVEL_3, true),
            vibrationLevel1 = preferences.getBoolean(KEY_VIBRATION_LEVEL_1, true),
            vibrationLevel2 = preferences.getBoolean(KEY_VIBRATION_LEVEL_2, true),
            vibrationLevel3 = preferences.getBoolean(KEY_VIBRATION_LEVEL_3, true),
            autoStartSpectrometer = preferences.getBoolean(KEY_AUTO_START_SPECTROMETER, false),
            cpsToMicroRoentgenPerHour = preferences.getFloat(KEY_CPS_TO_DOSE, 0f),
            highVoltage = preferences.getInt(KEY_HIGH_VOLTAGE, 0),
            highVoltageTemperatureCoefficient = preferences.getInt(KEY_HIGH_VOLTAGE_TEMPERATURE_COEFFICIENT, 0),
            comparator = preferences.getInt(KEY_COMPARATOR, 0),
            calCoefficientA = preferences.getFloat(KEY_CAL_COEFFICIENT_A, 0f),
            calCoefficientB = preferences.getFloat(KEY_CAL_COEFFICIENT_B, 0f),
            calCoefficientC = preferences.getFloat(KEY_CAL_COEFFICIENT_C, 0f),
            calCoefficientD = preferences.getFloat(KEY_CAL_COEFFICIENT_D, 0f),
            calCoefficientE = preferences.getFloat(KEY_CAL_COEFFICIENT_E, 0f),
            resolution = when (preferences.getInt(KEY_RESOLUTION, 0)) {
                1 -> SpectrumResolution.CHANNELS_2048
                2 -> SpectrumResolution.CHANNELS_4096
                else -> SpectrumResolution.CHANNELS_1024
            },
            acquireValue = preferences.getInt(KEY_ACQUIRE_VALUE, 100),
            sampleTime = preferences.getInt(KEY_SAMPLE_TIME, 0),
        )
    }

    private fun loadColors(suffix: String) = GraphColors(
        dosimeter = colorOrNull(KEY_COLOR_DOSIMETER + suffix),
        dosimeterSma = colorOrNull(KEY_COLOR_DOSIMETER_SMA + suffix),
        spectrumLineLinear = colorOrNull(KEY_COLOR_SPECTRUM_LINE_LINEAR + suffix),
        spectrumLineLogarithmic = colorOrNull(KEY_COLOR_SPECTRUM_LINE_LOG + suffix),
        spectrumLineBackgroundLinear = colorOrNull(KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LINEAR + suffix),
        spectrumLineBackgroundLogarithmic = colorOrNull(KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LOG + suffix),
        spectrumBarLinear = colorOrNull(KEY_COLOR_SPECTRUM_BAR_LINEAR + suffix),
        spectrumBarLogarithmic = colorOrNull(KEY_COLOR_SPECTRUM_BAR_LOG + suffix),
        spectrumBarBackgroundLinear = colorOrNull(KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LINEAR + suffix),
        spectrumBarBackgroundLogarithmic = colorOrNull(KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LOG + suffix),
    )

    private fun SharedPreferences.Editor.putColors(colors: GraphColors, suffix: String): SharedPreferences.Editor =
        putInt(KEY_COLOR_DOSIMETER + suffix, colors.dosimeter ?: 0)
            .putInt(KEY_COLOR_DOSIMETER_SMA + suffix, colors.dosimeterSma ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_LINE_LINEAR + suffix, colors.spectrumLineLinear ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_LINE_LOG + suffix, colors.spectrumLineLogarithmic ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LINEAR + suffix, colors.spectrumLineBackgroundLinear ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LOG + suffix, colors.spectrumLineBackgroundLogarithmic ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_BAR_LINEAR + suffix, colors.spectrumBarLinear ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_BAR_LOG + suffix, colors.spectrumBarLogarithmic ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LINEAR + suffix, colors.spectrumBarBackgroundLinear ?: 0)
            .putInt(KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LOG + suffix, colors.spectrumBarBackgroundLogarithmic ?: 0)

    private fun colorOrNull(key: String): Int? =
        preferences.getInt(key, 0).takeIf { it != 0 }

    fun saveActiveHardwareConfig(config: HardwareConfigValues) {
        preferences.edit()
            .putInt(KEY_RESOLUTION, config.resolution.preferenceValue)
            .putInt(KEY_COMPARATOR, config.comparator)
            .putInt(KEY_HIGH_VOLTAGE, config.highVoltage)
            .putInt(KEY_HIGH_VOLTAGE_TEMPERATURE_COEFFICIENT, config.highVoltageTemperatureCoefficient)
            .putFloat(KEY_CAL_COEFFICIENT_A, config.calCoefficientA)
            .putFloat(KEY_CAL_COEFFICIENT_B, config.calCoefficientB)
            .putFloat(KEY_CAL_COEFFICIENT_C, config.calCoefficientC)
            .putFloat(KEY_CAL_COEFFICIENT_D, config.calCoefficientD)
            .putFloat(KEY_CAL_COEFFICIENT_E, config.calCoefficientE)
            .putFloat(KEY_CPS_TO_DOSE, config.cpsToMicroRoentgenPerHour)
            .putBoolean(KEY_VIBRATION_LEVEL_1, config.vibrationLevel1)
            .putBoolean(KEY_VIBRATION_LEVEL_2, config.vibrationLevel2)
            .putBoolean(KEY_VIBRATION_LEVEL_3, config.vibrationLevel3)
            .putBoolean(KEY_SOUND_LEVEL_1, config.soundLevel1)
            .putBoolean(KEY_SOUND_LEVEL_2, config.soundLevel2)
            .putBoolean(KEY_SOUND_LEVEL_3, config.soundLevel3)
            .putInt(KEY_LEVEL_1, config.level1)
            .putInt(KEY_LEVEL_2, config.level2)
            .putInt(KEY_LEVEL_3, config.level3)
            .putBoolean(KEY_AUTO_START_SPECTROMETER, config.autoStartSpectrometer)
            .putInt(KEY_LED_FEEDBACK, config.ledFeedbackValue)
            .putInt(KEY_SOUND_FEEDBACK, config.soundFeedbackValue)
            .putInt(KEY_ACQUIRE_VALUE, config.acquireValue)
            .putInt(KEY_SAMPLE_TIME, config.sampleTime)
            .apply()
    }

    private val HardwareConfigValues.ledFeedbackValue: Int
        get() = when {
            !ledFeedbackEnabled -> 0
            ledFeedbackEveryTenth -> 2
            else -> 1
        }

    private val HardwareConfigValues.soundFeedbackValue: Int
        get() = when {
            !soundFeedbackEnabled -> 0
            soundFeedbackEveryTenth -> 2
            else -> 1
        }

    private val SpectrumResolution.preferenceValue: Int
        get() = when (this) {
            SpectrumResolution.CHANNELS_1024 -> 0
            SpectrumResolution.CHANNELS_2048 -> 1
            SpectrumResolution.CHANNELS_4096 -> 2
        }

    private companion object {
        const val KEY_ADDRESS = "Address"
        const val KEY_UNITS = "UnitsMess"
        const val KEY_SHOW_BATTERY_PERCENT = "ShowBatteryPercent"
        const val KEY_FULL_SCREEN = "FullScreen"
        /** Суффикс ключей цветов дневной темы; ключи без суффикса — цвета ночной темы (так хранились до разделения). */
        const val DAY_COLOR_SUFFIX = "Day"
        const val KEY_COLOR_DOSIMETER = "ColorDozimeter"
        const val KEY_COLOR_DOSIMETER_SMA = "ColorDozimeterSMA"
        const val KEY_COLOR_SPECTRUM_LINE_LINEAR = "ColorLin"
        const val KEY_COLOR_SPECTRUM_LINE_LOG = "ColorLog"
        const val KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LINEAR = "ColorFone"
        const val KEY_COLOR_SPECTRUM_LINE_BACKGROUND_LOG = "ColorFoneLg"
        const val KEY_COLOR_SPECTRUM_BAR_LINEAR = "ColorLinGisto"
        const val KEY_COLOR_SPECTRUM_BAR_LOG = "ColorLogGisto"
        const val KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LINEAR = "ColorFoneGisto"
        const val KEY_COLOR_SPECTRUM_BAR_BACKGROUND_LOG = "ColorFoneLgGisto"
        const val KEY_SPECTRUM_GRAPH_TYPE = "SpecterGraphType"
        const val KEY_SMA_WINDOW = "SMAWindow"
        const val KEY_REJECTED_CHANNELS = "RejectConn"
        const val KEY_X_ZOOM = "XZoom"
        const val KEY_PADDING_LEFT = "PaddingLeft"
        const val KEY_PADDING_RIGHT = "PaddingRight"
        const val KEY_SPECTRUM_EXPORT_FORMAT = "saveSpecterType"
        const val KEY_TRACK_EXPORT_FORMAT = "SaveTrackType"
        const val KEY_LOG_LEVEL = "applicationLogLevel"
        const val KEY_DETECTOR = "DetectorType"
        const val KEY_RESOLUTION = "Resolution"
        const val KEY_COMPARATOR = "Comparator"
        const val KEY_HIGH_VOLTAGE = "HVoltage"
        const val KEY_HIGH_VOLTAGE_TEMPERATURE_COEFFICIENT = "HVTempCoef"
        const val KEY_CAL_COEFFICIENT_A = "Coeff4096A"
        const val KEY_CAL_COEFFICIENT_B = "Coeff4096B"
        const val KEY_CAL_COEFFICIENT_C = "Coeff4096C"
        const val KEY_CAL_COEFFICIENT_D = "Coeff4096D"
        const val KEY_CAL_COEFFICIENT_E = "Coeff4096E"
        const val KEY_CPS_TO_DOSE = "CPS2UR"
        const val KEY_VIBRATION_LEVEL_1 = "vibroLevel1"
        const val KEY_VIBRATION_LEVEL_2 = "vibroLevel2"
        const val KEY_VIBRATION_LEVEL_3 = "vibroLevel3"
        const val KEY_SOUND_LEVEL_1 = "soundLevel1"
        const val KEY_SOUND_LEVEL_2 = "soundLevel2"
        const val KEY_SOUND_LEVEL_3 = "soundLevel3"
        const val KEY_LEVEL_1 = "Level1"
        const val KEY_LEVEL_2 = "Level2"
        const val KEY_LEVEL_3 = "Level3"
        const val KEY_AUTO_START_SPECTROMETER = "AutoStartSpectrometr"
        const val KEY_LED_FEEDBACK = "LedKvantN"
        const val KEY_SOUND_FEEDBACK = "SoundKvantN"
        const val KEY_ACQUIRE_VALUE = "AquracyDozimeter"
        const val KEY_SAMPLE_TIME = "SampleTime"
    }
}