package ru.starline.bluz

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yandex.mapkit.MapKitFactory
import ru.starline.bluz.BuildConfig
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Точка входа в приложение — кастомный [Application] класс.
 *
 * Регистрируется в [AndroidManifest.xml] через `android:name=".App"`.
 *
 * **Что делает в onCreate (раньше любой Activity):**
 *  1. Применяет тему через [ThemePrefs.apply] — нужно ДО создания Activity, чтобы
 *     `AppCompatDelegate.setDefaultNightMode` сработал
 *  2. Инициализирует Yandex MapKit с API-ключом из `BuildConfig.MAPKIT_API_KEY`
 *  3. **Создаёт singleton draw-объекты** ([drawSpecter], [drawHistory], [drawDozimeter],
 *     [drawLogs], [drawCursor], [drawExmple]) и кладёт их в [globalObj] (`GO`).
 *
 * **Почему draw-объекты живут здесь, а не в [MainActivity].** Activity пересоздаётся при
 * повороте экрана; данные спектра ([drawSpecter.spectrData], 4096 значений) и истории —
 * не должны пропадать. Application живёт всё время существования процесса.
 *
 * Bitmap-буферы внутри draw-объектов пересоздаются при первом `init()` через флаги
 * `GO.drawObjectInit` / `drawObjectInitHistory` / `drawDozObjectInit` / `drawCursorObjectInit`
 * (фрагменты ставят их в true после получения новых размеров view).
 *
 * **Имя файла:** исторически `YandexMapActivity.kt`. Реальной Activity здесь нет.
 */
class App : Application() {
    lateinit var spectrumRenderer: drawSpecter
        private set
    lateinit var historyRenderer: drawHistory
        private set
    lateinit var cursorRenderer: drawCursor
        private set
    lateinit var spectrogramRenderer: drawSGramm
        private set
    lateinit var historyCursorRenderer: drawHistoryCursor
        private set
    lateinit var dosimeterRenderer: drawDozimeter
        private set
    lateinit var logRenderer: drawLogs
        private set
    lateinit var settingsPreviewRenderer: drawExmple
        private set
    var bluetoothInterface: BluetoothInterface? = null
        private set

    fun attachBluetoothInterface(bluetooth: BluetoothInterface) {
        bluetoothInterface = bluetooth
    }

    fun stopBluetoothReconnectTimer() = GO.tmFull.stopTimer()

    fun startBluetoothReconnectTimer() = GO.tmFull.startTimer()

    fun setLegacyBluetoothAddress(address: String) {
        GO.LEMAC = address
    }

    fun applySettingsPreviewColor(layer: Int, histogram: Boolean, color: Int) {
        when (layer) {
            0 -> if (histogram) GO.ColorLinGisto = color else GO.ColorLin = color
            1 -> if (histogram) GO.ColorLogGisto = color else GO.ColorLog = color
            2 -> if (histogram) GO.ColorFoneGisto = color else GO.ColorFone = color
            else -> if (histogram) GO.ColorFoneLgGisto = color else GO.ColorFoneLg = color
        }
        settingsPreviewRenderer.exampRedraw()
    }

    override fun onCreate() {
        super.onCreate()
        installCrashLogHandler()

        ThemePrefs.apply(ThemePrefs.isDayTheme(this))

        MapKitFactory.setApiKey(BuildConfig.MAPKIT_API_KEY)
        MapKitFactory.initialize(this)

        spectrumRenderer = drawSpecter()
        GO.drawSPECTER = spectrumRenderer
        spectrogramRenderer = drawSGramm(spectrumRenderer)
        GO.drawSG = spectrogramRenderer
        dosimeterRenderer = drawDozimeter()
        GO.drawDOZIMETER = dosimeterRenderer
        historyRenderer = drawHistory()
        GO.drawHISTORY = historyRenderer
        logRenderer = drawLogs()
        GO.drawLOG = logRenderer
        cursorRenderer = drawCursor()
        GO.drawCURSOR = cursorRenderer
        historyCursorRenderer = drawHistoryCursor(
            historyRenderer = historyRenderer,
            cursorColorProvider = { GO.ColorActiveCursor },
            energyCalculatorProvider = { GO.enrgCalc },
            isotopeLookup = { energy ->
                GO.findIsotop(energy).let { isotope ->
                    HistoryCursorIsotope(isotope.Energy, isotope.Name, isotope.Activity, isotope.Channel)
                }
            },
            resolutionWindowProvider = { GO.realResolution },
            historyTimeSecondsProvider = { GO.historyTime },
        )
        GO.drawHistoryCURSOR = historyCursorRenderer
        settingsPreviewRenderer = drawExmple()
        GO.drawExamp = settingsPreviewRenderer
        spectrumRenderer.onSpectrogramUpdated = {
            if (spectrogramRenderer.isInitialized) spectrogramRenderer.redraw()
        }
    }

    private fun installCrashLogHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { saveCrashReport(thread, throwable) }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun saveCrashReport(thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val stackTrace = StringWriter().also { writer ->
            throwable.printStackTrace(PrintWriter(writer))
        }.toString()
        val report = """
            BluZ crash report
            Time: $timestamp
            App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})
            Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})
            Device: ${Build.MANUFACTURER} ${Build.MODEL}
            Thread: ${thread.name}

            $stackTrace
        """.trimIndent()

        val reportBytes = report.toByteArray(Charsets.UTF_8)
        openFileOutput("last-crash.txt", MODE_PRIVATE).use { output ->
            output.write(reportBytes)
            output.fd.sync()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "BluZ-crash-$timestamp.txt")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/BluZ"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val reportUri = contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                values
            ) ?: return

            try {
                contentResolver.openOutputStream(reportUri)?.use { it.write(reportBytes) }
                    ?: error("Unable to open crash report output stream")
                contentResolver.update(
                    reportUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
            } catch (error: Exception) {
                contentResolver.delete(reportUri, null, null)
                throw error
            }
        }
    }
}