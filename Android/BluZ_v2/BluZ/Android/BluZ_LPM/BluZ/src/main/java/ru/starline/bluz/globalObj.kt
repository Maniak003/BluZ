package ru.starline.bluz

import android.content.ClipData.Item
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.location.Location
import android.text.Html
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.Nullable
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.text.HtmlCompat
import androidx.loader.content.Loader.ForceLoadContentObserver
import androidx.viewpager2.widget.ViewPager2
import com.yandex.mapkit.map.MapWindow
import com.yandex.mapkit.mapview.MapView
import ru.starline.bluz.GO
import java.sql.Array
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import com.yandex.mapkit.map.Map
import com.yandex.mapkit.map.PlacemarkMapObject
import com.yandex.runtime.image.ImageProvider
import ru.starline.bluz.data.AppDatabase
import ru.starline.bluz.data.dao.DosimeterDao
import ru.starline.bluz.data.entity.TrackDetail
import kotlin.math.pow
import kotlin.math.round

/**
 * Глобальный объект состояния приложения (псевдоним `GO`).
 *
 * **Антипаттерн с точки зрения чистой архитектуры**, но переписывать на полный DI/MVVM
 * никто не будет — слишком велик объём. Содержит:
 *  - Ссылки на [BluetoothInterface], БД-DAO, MapKit-карту
 *  - Все измерения с прибора ([cps], [tempMC], [battLevel], etc)
 *  - Ссылки на View (lateinit для долгоживущих в Activity, nullable для view внутри фрагментов)
 *
 * **Соглашения:**
 *  - View-ссылки внутри фрагмента (Spectrum hero, Dose hero, History numbers) — `TextView?`,
 *    привязываются в `onViewCreated`, обнуляются в `onDestroyView`
 *  - View-ссылки для legacy-статистики и фрагментов
 *  - Числовые поля (`cps`, `tempMC`, etc) — обычные, не сбрасываются между фрагментами
 *
 * Создан 27 июня 2024 автором приложения. Текущий объём ~1100 строк.
 *
 * @see [formatClock] — утилита форматирования длительности с днями
 */
class globalObj {
    public val propCfgADDRESS: String = "Address"
    public val propCfgSaveSpecterType: String = "saveSpecterType"
                                          //0.013870353993599009
    public val propFullScrn: String = "FullScreen"
    public val propSaveTrackType: String = "SaveTrackType"
    public val propUnits: String = "UnitsMess"
    public val propShowBatteryPercent: String = "ShowBatteryPercent"

    public var showBatteryPercent: Boolean = false

    public var allPermissionAccept: Boolean = false
    public var LEMAC: String = ""               // default 00:08:E1:2A:12:34
    public lateinit var mainContext: Context
    public var whVersInfo: UInt = 0u
    public var unitsMess: Int = 0
    public lateinit var BTT:  BluetoothInterface
    public var initBT: Boolean = false
    public lateinit var PP: propControl
    public var needTerminate: Boolean = false
    public val tmFull = intervalTimer()

    // Phase C Spectrum hero — set by SpectrumFragment, nullable

    // Phase D History hero — nullable

    // Phase D2 Dose hero — nullable
    public var deviceReady: Boolean = false             // Handshake принят и получен первый полный кадр прибора
    //private var saveStat1: String = ""
    //private var saveStat2: String = ""
    //private var saveStat3: String = ""
    public var overloadFlag: Boolean = false            // Флаг перегрузки
    public var oneShotBLETimer: Boolean = false

    /* GPS */
    public var map: Map? = null
    //public var placemark: PlacemarkMapObject? = null
    public var currentTrck: Long = 0L
    public var trackIsRecordeed: Boolean = false
    public var saveTrackType: Int = 0

    /*
    *   Элементы управления закладки Setup
    */
    lateinit var editHVoltage: EditText
    lateinit var editHVTempCoef: EditText
    lateinit var textHVActual: TextView
    public var fullScrn: Boolean = false                // Флаг для полноэкранного режима
    /*
    *   Цвета для курсора
    */

    public var cps: Float = 0.0f                    // Среднее cps
    // TODO: выяснить назначение накопительного среднего CPS и счётчика интервалов.
    public var battLevel: Float = 0.0f              // Уровень батареии
    public var tempMC: Float = 0.0f                 // Температура МК
    public var pulsePerSec: UInt = 0u               // CPS за короткий интервал.


    /*
    *   Формат сохранения спектра
    *   0 - BqMon
    *   1 - SPE
    */
    public var saveSpecterType: Int = 0
    public var saveSpecterType1: String = ""
    public var saveSpecterType2: String = ""

    /*
    * Формат буфера для передачи
                           * Значения заголовка и формат данных для передачи
                           *
                           * Управляющие данные uint8_t
                           * 0,1,2 - Маркер начала <B>
                           * 3 -  Тип передачи
                           *    0    - Данные дозиметра и лог (6 MTU)
                           *    1    - Данные дозиметра, лог и спектр 1024 (14 MTU)
                           *    2    - Данные дозиметра, лог и спектр 2048 (23 MTU)
                           *    3    - Данные дозиметра, лог и спектр 4096 (39 MTU)
                           *    4	 - Данные дозиметра, лог и исторический спектр 1024
                           *    5	 - Данные дозиметра, лог и исторический спектр 2048
                           *    6	 - Данные дозиметра, лог и исторический спектр 4096
                           * 4 -  Дополнительные параметры
                           *    0   - Отключение/включение тревоги
                           *    5,6,7 - Зарезервировано
                           *
                           * Статистика и когфигурация uint16_t
                           *
                           * 5, 6   - Общее число импульсов от начала измерения uint32_t
                           * 7, 8   - Число импульсов за последнюю секунду. uint32_t
                           * 9, 10  - Общее время в секундах uint32_t
                           * 11, 12 - Среднее количество имльсов в секунду. float
                           * 13, 14 - Температура в гр. цельсия
                           * 15, 16 - Напряжение батареи в вольтах
                           * 17, 18 - Reserved
                           * 19, 20 - Reserved
                           * 21, 22 - Reserved
                           * 23, 24 - Коэффициент пересчета uRh/cps
                           * 25     - Значение высокого напряжения
                           * 26     - Значение порога компаратора
                           * 27     - Уровень первого порога
                           * 28     - Уровень второго порога
                           * 29     - Уровень третьего порога
                           * 30     - Битовая конфигурация
                           *     0 - Индикация кванта светодиодом
                           *     1 - Индикация кванта звуком
                           *     2 - Звук первого уровня
                           *     3 - Звук второго уровня
                           *     4 - Звук третьего уровня
                           *     5 - Вибро первого уровня
                           *     6 - Вибро второго уровня
                           *     7 - Вибро третьего уровня
                           *     8 - Автозапуск спектрометра при включении
                           * 31, 32 - Reserved
                           * 33, 34 - Коэффициент полинома D для 4096 каналов
                           * 35, 36 - Коэффициент полинома E для 4096 каналов
                           * 37, 38 - Коэффициент полинома A для 4096 каналов
                           * 39, 40 - Коэффициент полинома B для 4096 каналов
                           * 41, 42 - Коэффициент полинома C для 4096 каналов
                           * 43, 44 - Время работы спектрометра в секундах
                           * 45, 46 - Количество импульсов от спектрометра
                           *    47  - Погрешность измерения дозиметра
                           *  48(L) - Разрдность канала (младший байт)
                           *  48(H) - Время выборки АЦП - три бита в старшем байте
                           * 49  - Конец заголовка
                           *
                           * 50  - Данные дозиметра
                           * 572 - Данные лога
                           * 652 - Данные спектра
                           *
                           * 652 или 1676 или 2700 или 4748 - Контрольная сумма.
    */


    /**
     * Рендерит все dose-readouts (Spectrum hero, Dose hero, legacy `txtStat3`, status pill
     * NORMAL/L1/L2/L3/OVERLOAD) из кэшированного состояния в [globalObj].
     *
     * **Не зависит от пришедшего фрейма** — берёт значения из `GO.pulsePerSec`, `GO.cps`,
     * `GO.overloadFlag`, `GO.unitsMess`, `activeConfig`. Поэтому
     * безопасно вызывать в любой момент (например, после клика на dose-readout —
     * мгновенная перерисовка без ожидания следующего BLE-фрейма).
     *
     * **Логика по `propCPS2UR`:**
     *  - `> 0` → расчёт дозы через [formatDoseScaled], с учётом единиц `unitsMess` (мкР/ч / мкЗв/ч)
     *    и авто-скейла μ → м → база
     *  - `<= 0` → показываем CPS как есть (`"425"`, `"412.34 cps"`), чтобы пользователь не
     *    думал, что прибор сломан, видя `"0.00 мкР/ч"`
     *
     * **Уровень тревоги** (`alarmLvl`):
     *  - 4 (OVERLOAD) → pill `bg_bz_chip_danger` / `bz_on_danger`, title "Перегрузка"
     *  - 3 (L3) → то же + title "Превышение порога 3"
     *  - 2 (L2) → pill `bg_bz_chip_accent` / `bz_alert_l2`, title "Превышение порога 2"
     *  - 1 (L1) → то же + `bz_warn`, title "Превышение порога 1"
     *  - 0 (NORMAL) → `bz_accent`, title "В норме"
     */
    /**
     * Фактическое (компенсированное) ВВ в окне настроек — та же формула, что `hvCompensate()` в прошивке:
     * HV = HV0 + HVTC/1000 · (20 − T), в пределах 0..1023. Без подключённого прибора — прочерк.
     */
    fun updateHvActual() {
        if (!::textHVActual.isInitialized) return
        val hv0 = editHVoltage.text.toString().trim().toIntOrNull()
        val tc = editHVTempCoef.text.toString().trim().toIntOrNull()
        textHVActual.text = if (!BTT.connected || hv0 == null || tc == null) {
            "—"
        } else {
            val level = (hv0 + tc / 1000.0f * (20.0f - tempMC)).coerceIn(0.0f, 1023.0f)
            (level + 0.5f).toInt().toString()
        }
    }

    /** Auto-scale dose-rate from base micro-unit (мкР/ч or мкЗв/ч) up to milli and base.
     *  Returns formatted value text + unit label. */
    /**
     * Авто-скейл единиц измерения дозы: μ → м → база.
     *
     * Берёт значение в **базовой микро-единице** (мкР/ч) и при больших полях переключает
     * на читаемую кратную: 1000 → м, 1_000_000 → база (Р/ч или Зв/ч).
     *
     * | microR | useSievert=false | useSievert=true (×0.01) |
     * |---|---|---|
     * | 425 | `"425.00 мкР/ч"` | `"4.250 мкЗв/ч"` |
     * | 1 500 | `"1.500 мР/ч"` | `"15.000 мкЗв/ч"` |
     * | 250 000 | `"250.000 мР/ч"` | `"2.500 мЗв/ч"` |
     * | 2 500 000 | `"2.500 Р/ч"` | `"25.000 мЗв/ч"` |
     *
     * @param microR Значение в мкР/ч (даже если `useSievert == true` — конвертация ×0.01 внутри).
     * @param useSievert true → семейство мкЗв/ч/мЗв/ч/Зв/ч, false → мкР/ч/мР/ч/Р/ч.
     * @return Пара `(formattedValue, unitLabel)`.
     */
    private fun formatDoseScaled(microR: Float, useSievert: Boolean): Pair<String, String> {
        // Convert from мкР/ч → мкЗв/ч if requested (factor 0.01 used elsewhere in the app)
        var value: Float = if (useSievert) microR * 0.01f else microR
        val units: kotlin.Array<String> = if (useSievert)
            arrayOf(R.string.setup_unit_usvh, R.string.unit_msvh, R.string.unit_svh).map { mainContext.getString(it) }.toTypedArray()
        else
            arrayOf(R.string.setup_unit_urh, R.string.unit_mrh, R.string.unit_rh).map { mainContext.getString(it) }.toTypedArray()

        val label: String
        val fmt: String
        when {
            value >= 1_000_000f -> {
                value /= 1_000_000f
                label = units[2]
                fmt = "%.3f"
            }
            value >= 1_000f -> {
                value /= 1_000f
                label = units[1]
                fmt = "%.3f"
            }
            else -> {
                label = units[0]
                fmt = if (useSievert) "%.3f" else "%.2f"
            }
        }
        return Pair(fmt.format(value), label)
    }


    /* Форматирование длительности: секунды или hh:mm:ss (с dd: префиксом при >= 1 дня) */
    fun formatClock(totalSec: Int, showSeconds: Boolean): String {
        if (showSeconds) return mainContext.getString(R.string.clock_seconds, totalSec)
        val dd = totalSec / 86400
        val hh = (totalSec % 86400) / 3600
        val mm = (totalSec % 3600) / 60
        val ss = totalSec % 60
        return if (dd > 0) {
            String.format("%02d:%02d:%02d:%02d", dd, hh, mm, ss)
        } else {
            String.format("%02d:%02d:%02d", hh, mm, ss)
        }
    }

    fun initializeBluetoothInterface() {
        if (!::BTT.isInitialized) {
            BTT = BluetoothInterface(mainContext)
        }
    }

    /*
    *   Чтение всех параметров из конфигурационного файла
    */
    /**
     * Загружает прикладные настройки (MAC, формат сохранения, единицы и т.д.) из `device.properties`.
     *
     * Вызывается в [MainActivity.onCreate] при старте приложения.
     */
    fun readConfigParameters() {
        GO.LEMAC = GO.PP.getPropStr(propCfgADDRESS)
        /*
        *   Формат для сохранения спектра
        *   0 - BqMon
        *   1 - CSV
        */
        GO.saveSpecterType = GO.PP.getPropInt(propCfgSaveSpecterType)
        GO.fullScrn = GO.PP.getPropBoolean(propFullScrn)
        GO.saveTrackType = GO.PP.getPropInt(propSaveTrackType)
        GO.unitsMess = GO.PP.getPropInt(propUnits)
        GO.showBatteryPercent = GO.PP.getPropBoolean(propShowBatteryPercent)
    }

    /* Запуск таймера для автоматического подключения */
    /**
     * Запускает [tmFull] ([intervalTimer]) — авто-реконнект таймер. Каждые 10 секунд
     * проверяет [BluetoothInterface.connected]; если false → `destroyDevice + initLeDevice`.
     *
     * Вызывается в [MainActivity.onCreate] после получения всех разрешений и проверок.
     * Повторный запуск блокируется через [oneShotBLETimer], повторное расписание — через [intervalTimer].
     */
    fun startBluetoothTimer(onMacMissing: () -> Unit) {
        if (GO.oneShotBLETimer) {
            return
        }
        AppLogStore.append("Start BLE timer.", 4)
        GO.oneShotBLETimer = true
        GO.needTerminate = false
        Log.d("BluZ-BT", "mac addr: " + GO.LEMAC)

        if (GO.LEMAC.length == 17 &&  GO.LEMAC[0] != 'X') { // MAC адрес настроен, продолжаем работу.
            Log.d("BluZ-BT", "Start timer")
            GO.tmFull.startTimer();
        } else {                                            // MAC адрес не настроен, переходим к настройкам
            AppLogStore.append("MAC address not set.", 0)
            onMacMissing()
        }
    }
}
