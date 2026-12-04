package ru.starline.bluz

import android.app.Application
import com.yandex.mapkit.MapKitFactory
import ru.starline.bluz.BuildConfig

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
    lateinit var historyCursorRenderer: drawHistoryCursor
        private set

    override fun onCreate() {
        super.onCreate()

        ThemePrefs.apply(ThemePrefs.isDayTheme(this))

        MapKitFactory.setApiKey(BuildConfig.MAPKIT_API_KEY)
        MapKitFactory.initialize(this)

        spectrumRenderer = drawSpecter()
        GO.drawSPECTER = spectrumRenderer
        GO.drawDOZIMETER = drawDozimeter()
        historyRenderer = drawHistory()
        GO.drawHISTORY = historyRenderer
        GO.drawLOG = drawLogs()
        cursorRenderer = drawCursor()
        GO.drawCURSOR = cursorRenderer
        historyCursorRenderer = drawHistoryCursor()
        GO.drawHistoryCURSOR = historyCursorRenderer
        GO.drawExamp = drawExmple()
        spectrumRenderer.onSpectrogramUpdated = {
            if (GO.drawSGinit) GO.drawSG.redraw()
        }
    }
}