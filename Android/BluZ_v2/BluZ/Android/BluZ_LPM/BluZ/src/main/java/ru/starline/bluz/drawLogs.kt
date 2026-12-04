package ru.starline.bluz

import android.text.Html
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Created by ed on 27,февраль,2025
 */
/**
 * Управление логами приложения и прибора. **Не рисует на Canvas** — работает с TextView
 * через HTML-форматирование.
 *
 * **Application log** ([appendAppLogs]) — пишет в [AppLogStore]; HTML строится при рендере.
 * Уровень фильтрации задаётся [AppLogStore.levelThreshold] (0..5).
 *
 * **Hardware log** ([updateLogs]) — 50 последних событий прибора (массив [logData]).
 * Заполняется BluetoothInterface из [DeviceFrame.logEntries]. Время
 * записи вычисляется относительно [globalObj.messTm].
 */
class drawLogs {
    data class LG(
        var tm: UInt,
        var act: UByte
        )

    val LOG_BUFFER_SIZE = 50
    public var logsDrawIsInit: Boolean = false
    public val logData = Array(LOG_BUFFER_SIZE) { LG(0u, 0u) }
    public lateinit var logView : ScrollView
    public lateinit var logsText: TextView
    public lateinit var appLogView: ScrollView
    public lateinit var appLogText: TextView
    private var sdf: SimpleDateFormat = SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.US)

    /*
    *   События приложения
    * lev:
    * 0 - Ошибка
    * 1 - Информация
    * 2 - Предупреждение
    * 3 - Успешно
    * 4 - Отладка
    * 5 - Отдадка 2
    *
    */
    /** Добавляет запись в [AppLogStore]. */
    fun appendAppLogs(evtText: String, lev: Int) {
        AppLogStore.append(evtText, lev)
    }

    /** Рисует app-log TextView из [entries] (parse HTML), автоскролл вниз. */
    fun renderAppLogs(entries: List<AppLogEntry>) {
        if (!this::appLogText.isInitialized || !this::appLogView.isInitialized) {
            return
        }
        appLogText.text = Html.fromHtml(AppLogStore.toHtml(entries), Html.FROM_HTML_MODE_COMPACT)
        appLogView.post {
            appLogView.fullScroll(ScrollView.FOCUS_DOWN)
        }
    }
    /*
    *   Обновление логов
    *
    *	0 -     Отсутствие события
    *	1 -     Включение прибора
    *	2 -     превышение уровня 1
    *	3 -     превышение уровня 2
    *	4 -     превышение уровня 3
    *	5 -     нормальный уровень
    *   6 -     сброс дозиметра
    *   7 -     сброс спектрометра
    *   8 -     запись данных во флеш
    *   9 -     запуск спектрометра
    *   10 -    останов спектрометра
    *   11 -    Очистка лога
    *   12 -    Сброс спектрометра при переключении разрешения
    *   13 -    Изменение количества бит в канале
    *   14 -    Перегрузка
    *   15 -    Калибровка аккумулятора
    */
    /**
     * Перерисовывает hardware-log TextView из массива [logData] (50 [LG] записей).
     *
     * Для каждого ненулевого `act` (код события 1..18) выбирается имя события + цвет:
     *  - Turn on, Level 1/2/3, Normal, Dosimeter/Spectrometer reset, Write to flash,
     *    Start/Stop spectrometer, Clear logs, Change resolution, Change bits, Overload,
     *    Calibrate Batt, Low battery, Clear history, Need upgrade
     *
     * Время вычисляется как `unixNow - (messTm - tm) * 1000` — конвертация относительного
     * timestamp прибора в абсолютный.
     */
    fun updateLogs() {
        logsText.text = ""
        //var TZ: TimeZone = TimeZone.getDefault()
        val unixTime = Date().time
        //Log.i("BluZ-BT", "UT: $unixTime")
        var s: String = ""
        for (idx: Int in 0 until LOG_BUFFER_SIZE) {
            if (logData[idx].act > 0u) {
                var eventStr: String = ""
                eventStr = when (logData[idx].act.toInt() ) {
                    1 -> "Turn on"
                    2 -> "<font color=#FFBF00>Level 1"
                    3 -> "<font color=#C80000>Level 2"
                    4 -> "<font color=#B02EE8>Level 3"
                    5 -> "<font color=#1AFF00>Normal"
                    6 -> "Dosimeter reset"
                    7 -> "Spectrometer reset"
                    8 -> "Write to flash"
                    9 -> "Start spectrometer"
                    10 -> "Stop spectrometer"
                    11 -> "Clear logs"
                    12 -> "Change resolution"
                    13 -> "Change bits of chan"
                    14 -> "<font color=#FF2EE8>Overload"
                    15 -> "Calibrate Batt"
                    16 -> "<font color=#FF2EE8>Low battery"
                    17 -> "Clear history"
                    18 -> "<font color=#FF2EE8>Need upgrade."
                    19 -> "Request HW config."
                    20 -> "<font color=#FF2EE8>Timer recovered"
                    else -> "Unknown: ${logData[idx].act.toInt()}"
                }
                //Log.i("BluZ-BT", "LT: " + GO.messTm.toString())
                var logTime = unixTime - (GO.messTm.toInt() - logData[idx].tm.toLong()) * 1000
                s = s + sdf.format(logTime) + " " + eventStr + "</font><br>"
            }
        }
        logsText.text = Html.fromHtml(s, Html.FROM_HTML_MODE_COMPACT)
    }
}