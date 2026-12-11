package ru.starline.bluz

import android.graphics.Color
import org.json.JSONException
import org.json.JSONObject

/** Результат разбора файла настроек: [device] == null, если в файле нет секции прибора. */
class ImportedSettings(val app: AppSettings, val device: HardwareConfigValues?)

/**
 * JSON-файл настроек приложения и прибора.
 *
 * Не переносится между устройствами: MAC выбранного прибора и id детектора (он из локальной БД).
 * Поле `version` — версия формата; файл более новой версии не принимается.
 * Отсутствующие в файле ключи не меняют текущее значение.
 */
object SettingsFile {
    private const val FORMAT = "bluz-settings"
    private const val VERSION = 1

    /** [device] == null — секция прибора не пишется (прибор не подключён, настоящей конфигурации нет). */
    fun encode(app: AppSettings, device: HardwareConfigValues?): String {
        val graphJson = JSONObject()
            .put("spectrumType", app.graph.spectrumType.name)
            .put("smoothingWindow", app.graph.smoothingWindow)
            .put("rejectedChannels", app.graph.rejectedChannels)
            .putFloat("spectrumZoom", app.graph.spectrumZoom)
            .put("paddingLeft", app.graph.paddingLeft)
            .put("paddingRight", app.graph.paddingRight)
            .put("colors", encodeColors(app.graph.colors))
            .put("colorsDay", encodeColors(app.graph.colorsDay))

        val appJson = JSONObject()
            .put("doseUnit", app.doseUnitMode.name)
            .put("showBatteryPercent", app.showBatteryPercent)
            .put("theme", app.themeMode.name)
            .put("fullScreen", app.fullScreen)
            .put("spectrumExportFormat", app.spectrumExportFormat.name)
            .put("trackExportFormat", app.trackExportFormat.name)
            .put("applicationLogLevel", app.applicationLogLevel)
            .put("graph", graphJson)

        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app", appJson)
            .apply { if (device != null) put("device", encodeDevice(device)) }
            .toString(2)
    }

    private fun encodeDevice(device: HardwareConfigValues): JSONObject =
        JSONObject()
            .put("soundFeedbackEnabled", device.soundFeedbackEnabled)
            .put("soundFeedbackEveryTenth", device.soundFeedbackEveryTenth)
            .put("ledFeedbackEnabled", device.ledFeedbackEnabled)
            .put("ledFeedbackEveryTenth", device.ledFeedbackEveryTenth)
            .put("level1", device.level1)
            .put("level2", device.level2)
            .put("level3", device.level3)
            .put("soundLevel1", device.soundLevel1)
            .put("soundLevel2", device.soundLevel2)
            .put("soundLevel3", device.soundLevel3)
            .put("vibrationLevel1", device.vibrationLevel1)
            .put("vibrationLevel2", device.vibrationLevel2)
            .put("vibrationLevel3", device.vibrationLevel3)
            .put("autoStartSpectrometer", device.autoStartSpectrometer)
            .putFloat("cpsToMicroRoentgenPerHour", device.cpsToMicroRoentgenPerHour)
            .put("highVoltage", device.highVoltage)
            .put("highVoltageTemperatureCoefficient", device.highVoltageTemperatureCoefficient)
            .put("comparator", device.comparator)
            .putFloat("calCoefficientA", device.calCoefficientA)
            .putFloat("calCoefficientB", device.calCoefficientB)
            .putFloat("calCoefficientC", device.calCoefficientC)
            .putFloat("calCoefficientD", device.calCoefficientD)
            .putFloat("calCoefficientE", device.calCoefficientE)
            .put("resolution", device.resolution.name)
            .put("acquireValue", device.acquireValue)
            .put("sampleTime", device.sampleTime)

    /** @throws IllegalArgumentException если текст не является файлом настроек поддерживаемой версии. */
    fun decode(text: String, baseApp: AppSettings, baseDevice: HardwareConfigValues): ImportedSettings {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw IllegalArgumentException("Not a JSON file", e)
        }
        require(root.optString("format") == FORMAT) { "Not a BluZ settings file" }
        require(root.optInt("version", 0) in 1..VERSION) { "Unsupported settings version ${root.opt("version")}" }

        val appJson = root.optJSONObject("app") ?: JSONObject()
        val graphJson = appJson.optJSONObject("graph") ?: JSONObject()
        val baseGraph = baseApp.graph
        val app = baseApp.copy(
            doseUnitMode = appJson.optEnum("doseUnit", baseApp.doseUnitMode),
            showBatteryPercent = appJson.optBoolean("showBatteryPercent", baseApp.showBatteryPercent),
            themeMode = appJson.optEnum("theme", baseApp.themeMode),
            fullScreen = appJson.optBoolean("fullScreen", baseApp.fullScreen),
            spectrumExportFormat = appJson.optEnum("spectrumExportFormat", baseApp.spectrumExportFormat),
            trackExportFormat = appJson.optEnum("trackExportFormat", baseApp.trackExportFormat),
            applicationLogLevel = appJson.optInt("applicationLogLevel", baseApp.applicationLogLevel),
            graph = baseGraph.copy(
                spectrumType = graphJson.optEnum("spectrumType", baseGraph.spectrumType),
                smoothingWindow = ((graphJson.optInt("smoothingWindow", baseGraph.smoothingWindow) / 2) * 2 + 1)
                    .coerceAtLeast(3),
                rejectedChannels = graphJson.optInt("rejectedChannels", baseGraph.rejectedChannels),
                spectrumZoom = graphJson.optFloat("spectrumZoom", baseGraph.spectrumZoom).takeIf { it > 0f }
                    ?: baseGraph.spectrumZoom,
                paddingLeft = graphJson.optInt("paddingLeft", baseGraph.paddingLeft),
                paddingRight = graphJson.optInt("paddingRight", baseGraph.paddingRight),
                colors = decodeColors(graphJson.optJSONObject("colors"), baseGraph.colors),
                colorsDay = decodeColors(graphJson.optJSONObject("colorsDay"), baseGraph.colorsDay),
            ),
        )

        val d = root.optJSONObject("device") ?: return ImportedSettings(app, null)
        val device = baseDevice.copy(
            soundFeedbackEnabled = d.optBoolean("soundFeedbackEnabled", baseDevice.soundFeedbackEnabled),
            soundFeedbackEveryTenth = d.optBoolean("soundFeedbackEveryTenth", baseDevice.soundFeedbackEveryTenth),
            ledFeedbackEnabled = d.optBoolean("ledFeedbackEnabled", baseDevice.ledFeedbackEnabled),
            ledFeedbackEveryTenth = d.optBoolean("ledFeedbackEveryTenth", baseDevice.ledFeedbackEveryTenth),
            level1 = d.optInt("level1", baseDevice.level1).coerceIn(0, 65535),
            level2 = d.optInt("level2", baseDevice.level2).coerceIn(0, 65535),
            level3 = d.optInt("level3", baseDevice.level3).coerceIn(0, 65535),
            soundLevel1 = d.optBoolean("soundLevel1", baseDevice.soundLevel1),
            soundLevel2 = d.optBoolean("soundLevel2", baseDevice.soundLevel2),
            soundLevel3 = d.optBoolean("soundLevel3", baseDevice.soundLevel3),
            vibrationLevel1 = d.optBoolean("vibrationLevel1", baseDevice.vibrationLevel1),
            vibrationLevel2 = d.optBoolean("vibrationLevel2", baseDevice.vibrationLevel2),
            vibrationLevel3 = d.optBoolean("vibrationLevel3", baseDevice.vibrationLevel3),
            autoStartSpectrometer = d.optBoolean("autoStartSpectrometer", baseDevice.autoStartSpectrometer),
            cpsToMicroRoentgenPerHour = d.optFloat("cpsToMicroRoentgenPerHour", baseDevice.cpsToMicroRoentgenPerHour),
            highVoltage = d.optInt("highVoltage", baseDevice.highVoltage).coerceIn(0, 65535),
            highVoltageTemperatureCoefficient = d.optInt(
                "highVoltageTemperatureCoefficient",
                baseDevice.highVoltageTemperatureCoefficient,
            ).coerceIn(-32768, 32767),
            comparator = d.optInt("comparator", baseDevice.comparator).coerceIn(0, 65535),
            calCoefficientA = d.optFloat("calCoefficientA", baseDevice.calCoefficientA),
            calCoefficientB = d.optFloat("calCoefficientB", baseDevice.calCoefficientB),
            calCoefficientC = d.optFloat("calCoefficientC", baseDevice.calCoefficientC),
            calCoefficientD = d.optFloat("calCoefficientD", baseDevice.calCoefficientD),
            calCoefficientE = d.optFloat("calCoefficientE", baseDevice.calCoefficientE),
            resolution = d.optEnum("resolution", baseDevice.resolution),
            acquireValue = d.optInt("acquireValue", baseDevice.acquireValue).coerceIn(0, 65535),
            sampleTime = d.optInt("sampleTime", baseDevice.sampleTime).coerceIn(0, 7),
        )
        return ImportedSettings(app, device)
    }

    /**
     * Float через строку: 0.1f пишется как 0.1, а не 0.10000000149011612; при чтении значение то же.
     * NaN/Infinity (например, стёртая флеш-память прибора 0xFFFFFFFF) JSON не поддерживает: ключ пропускается.
     */
    private fun JSONObject.putFloat(name: String, value: Float): JSONObject =
        if (value.isFinite()) put(name, value.toString().toDouble()) else this

    private fun encodeColors(colors: GraphColors): JSONObject = JSONObject().apply {
        putColor("dosimeter", colors.dosimeter)
        putColor("dosimeterSma", colors.dosimeterSma)
        putColor("spectrumLineLinear", colors.spectrumLineLinear)
        putColor("spectrumLineLogarithmic", colors.spectrumLineLogarithmic)
        putColor("spectrumLineBackgroundLinear", colors.spectrumLineBackgroundLinear)
        putColor("spectrumLineBackgroundLogarithmic", colors.spectrumLineBackgroundLogarithmic)
        putColor("spectrumBarLinear", colors.spectrumBarLinear)
        putColor("spectrumBarLogarithmic", colors.spectrumBarLogarithmic)
        putColor("spectrumBarBackgroundLinear", colors.spectrumBarBackgroundLinear)
        putColor("spectrumBarBackgroundLogarithmic", colors.spectrumBarBackgroundLogarithmic)
    }

    /** [json] == null (секции нет в файле) оставляет [base] как есть. */
    private fun decodeColors(json: JSONObject?, base: GraphColors): GraphColors {
        if (json == null) return base
        return GraphColors(
            dosimeter = json.optColor("dosimeter", base.dosimeter),
            dosimeterSma = json.optColor("dosimeterSma", base.dosimeterSma),
            spectrumLineLinear = json.optColor("spectrumLineLinear", base.spectrumLineLinear),
            spectrumLineLogarithmic = json.optColor("spectrumLineLogarithmic", base.spectrumLineLogarithmic),
            spectrumLineBackgroundLinear = json.optColor("spectrumLineBackgroundLinear", base.spectrumLineBackgroundLinear),
            spectrumLineBackgroundLogarithmic = json.optColor("spectrumLineBackgroundLogarithmic", base.spectrumLineBackgroundLogarithmic),
            spectrumBarLinear = json.optColor("spectrumBarLinear", base.spectrumBarLinear),
            spectrumBarLogarithmic = json.optColor("spectrumBarLogarithmic", base.spectrumBarLogarithmic),
            spectrumBarBackgroundLinear = json.optColor("spectrumBarBackgroundLinear", base.spectrumBarBackgroundLinear),
            spectrumBarBackgroundLogarithmic = json.optColor("spectrumBarBackgroundLogarithmic", base.spectrumBarBackgroundLogarithmic),
        )
    }

    private fun JSONObject.optFloat(name: String, default: Float): Float =
        optDouble(name, default.toDouble()).toFloat().takeIf { it.isFinite() } ?: default

    private fun JSONObject.putColor(name: String, color: Int?) {
        if (color != null) put(name, String.format("#%08X", color))
    }

    private fun JSONObject.optColor(name: String, default: Int?): Int? {
        val text = optString(name, "")
        if (text.isEmpty()) return default
        return try {
            Color.parseColor(text)
        } catch (e: IllegalArgumentException) {
            default
        }
    }

    private inline fun <reified T : Enum<T>> JSONObject.optEnum(name: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == optString(name) } ?: default
}
