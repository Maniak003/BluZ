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
 *  - Палитру [radClrs] для отрисовки треков на карте
 *  - Справочник изотопов через [loadIsotop]
 *  - 6 draw-объектов ([drawSPECTER], [drawHISTORY], etc) — создаются в `App.onCreate`,
 *    живут на протяжении всей жизни процесса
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
    public val propCfgBLEDeviceName: String = "BluZ"
    public val propCfgLevel1: String = "Level1"
    public val propCfgLevel2: String = "Level2"
    public val propCfgLevel3: String = "Level3"
    public val propCfgSoundLevel1: String = "soundLevel1"
    public val propCfgSoundLevel2: String = "soundLevel2"
    public val propCfgSoundLevel3: String = "soundLevel3"
    public val propCfgVibroLevel1: String = "vibroLevel1"
    public val propCfgVibroLevel2: String = "vibroLevel2"
    public val propCfgVibroLevel3: String = "vibroLevel3"
    public val propCfgCPS2UR: String = "CPS2UR"
    public val propCfgCoef4096A: String = "Coeff4096A"
    public val propCfgCoef4096B: String = "Coeff4096B"
    public val propCfgCoef4096C: String = "Coeff4096C"
    public val propCfgCoef4096D: String = "Coeff4096D"
    public val propCfgCoef4096E: String = "Coeff4096E"
    public val propCfgHV: String = "HVoltage"
    public val propCfgHVTempCoef: String = "HVTempCoef"
    public val propCfgComparator: String = "Comparator"
    public val propCfgSoundKvant: String = "SoundKvantN"
    public val propCfgLedKvant: String = "LedKvantN"
    public val propCfgResolution: String = "Resolution"
    public val propCfgStartSpectrometr: String = "AutoStartSpectrometr"
    public val propCfgSaveSpecterType: String = "saveSpecterType"
                                          //0.013870353993599009
    public val acuricyPatern : String = "###0.##################"
    public val propAquracy : String = "AquracyDozimeter"
    public val propFullScrn: String = "FullScreen"
    public val propNightMode: String = "NightMapMode"
    public val propSaveTrackType: String = "SaveTrackType"
    public val propSampleTime: String = "SampleTime"
    public val propUnits: String = "UnitsMess"
    public val propDetector: String = "DetectorType"
    public val propShowBatteryPercent: String = "ShowBatteryPercent"

    public var showBatteryPercent: Boolean = false

    public var allPermissionAccept: Boolean = false
    public var LEMAC: String = ""               // default 00:08:E1:2A:12:34
    public lateinit var mainContext: Context
    public lateinit var drawSPECTER: drawSpecter
    public lateinit var drawSG: drawSGramm
    public var drawSGinit = false
    public lateinit var sGramView: ImageView
    public lateinit var drawHISTORY: drawHistory
    public lateinit var drawDOZIMETER: drawDozimeter
    public lateinit var drawHistoryCURSOR:drawHistoryCursor
    public lateinit var drawLOG: drawLogs
    public var whVersInfo: UInt = 0u
    public var unitsMess: Int = 0
    public val isSievert: Boolean get() = unitsMess == 1    // true → мкЗв/ч, false → мкР/ч
    public lateinit var drawExamp: drawExmple
    public var drawObjectInit: Boolean = true
    public var drawHistoryCursorObjectInit: Boolean = true
    public var pagerFrame: Int = 1
    public lateinit var BTT:  BluetoothInterface
    public var initBT: Boolean = false
    public lateinit var adapter: NumberAdapter
    public lateinit var textMACADR: EditText
    public val bColor: buttonColor = buttonColor()
    public lateinit var indicatorBT: TextView
    public lateinit var viewPager: ViewPager2
    public lateinit var PP: propControl
    public lateinit var scanButton: Button
    public var lastFrameType: Int = 0
    public lateinit var buttonAlarmOff: Button          // Кнопка включения/выключения тревоги.
    public lateinit var btnWriteToDevice: Button
    public lateinit var mapView: MapView
    public var needTerminate: Boolean = false
    public val tmFull = intervalTimer()
    public lateinit var txtStat1: TextView
    public lateinit var txtStat2: TextView
    public lateinit var txtStat3: TextView
    public lateinit var txtCompMED: TextView
    public var txtIsotopInfo: TextView? = null          // Текст для вывода данных об изотопе (внутри chart card на Spectrum tab)
    public var txtHistoryIsotop: TextView? = null       // Название изотопа для закладки истории
    public var focusSetVw: Int = 0                      // Выбор элемента в закладке настроек.
    public var inhibitAlarm : Boolean = false           // Флаг состояния запрета тревоги

    // Phase C Spectrum hero — set by SpectrumFragment, nullable
    public var bzSpecDoseValue: TextView? = null
    public var bzSpecAvgValue: TextView? = null
    public var bzSpecDoseUnit: TextView? = null
    public var bzSpecAvgUnit: TextView? = null
    public var bzRecClock: TextView? = null
    public var bzRecLabel: TextView? = null
    public var bzTotalSpectrPulses: TextView? = null

    // Phase D History hero — nullable
    public var bzHistIntegralValue: TextView? = null
    public var bzHistAvgCpsValue: TextView? = null

    // Phase D2 Dose hero — nullable
    public var bzDoseHeroValue: TextView? = null
    public var bzDoseHeroUnit: TextView? = null
    public var bzDoseHeroUnit1: TextView? = null
    public var bzDoseAvgLabel: TextView? = null
    public var bzDoseStatusPill: TextView? = null
    public var bzDoseStatusTitle: TextView? = null
    public var deviceReady: Boolean = false             // Handshake принят и получен первый полный кадр прибора
    public var propButtonInit: Boolean = false          // Флаг активности изменения состояния переключателей
    //private var saveStat1: String = ""
    //private var saveStat2: String = ""
    //private var saveStat3: String = ""
    public var overloadFlag: Boolean = false            // Флаг перегрузки
    public var oneShotBLETimer: Boolean = false

    /* GPS */
    public var mapWindow: MapWindow? = null
    public var map: Map? = null
    public var locationManager: ContinuousLocationManager? = null
    //public var placemark: PlacemarkMapObject? = null
    public lateinit var lastPointLoc: Location
    public lateinit var impBLACK: ImageProvider
    //public lateinit var impRED: ImageProvider
    //public lateinit var impYELLOW: ImageProvider
    //public lateinit var impBLUE: ImageProvider
    //public lateinit var impGREEN: ImageProvider
    public val impArr = arrayOfNulls<ImageProvider?>(32)
    public var currentTrck: Long = 0L
    public lateinit var currentTrackName: TextView
    public var curretnTrcName: String = ""
    public var currentTrack4Show: Long = 0L
    public var clockShowSecondsSpec: Boolean = false   // Режим таймера спектра: false=hh:mm:ss(/dd), true=секунды
    public var currentDetector: Long = 0L
    public var curretnDetectorName: String = ""
    public lateinit var recordTrc: Button
    public var trackIsRecordeed: Boolean = false
    public var saveTrackType: Int = 0
    public lateinit var rbTrackFmt: RadioGroup
    public lateinit var rbKMLType: RadioButton
    public lateinit var rbGPXType: RadioButton
    public lateinit var buttonSaveTrack: Button
    val isButtonSaveTrackInitialized
        get() = ::buttonSaveTrack.isInitialized

    /* Цвета в формате AARRGGBB */
    val radClrs = arrayOf(
        0x7F0117FF, // clr00
        0x7F012FFF, // clr01
        0x7F0147ff, // clr02
        0x7F0060FF, // clr03
        0x7F0076FE, // clr04
        0x7F008EFE, // clr05
        0x7F01A6FF, // clr06
        0x7F01BEFF, // clr07
        0x7F01D6FF, // clr08
        0x7F00EDFF, // clr09
        0x7F06FFF9, // clr10
        0x7F1EFFDF, // clr11
        0x7F38FFC8, // clr12
        0x7F4FFEAF, // clr13
        0x7F67FF98, // clr14
        0x7F7EFF80, // clr15
        0x7F97FF68, // clr16
        0x7FAFFF4E, // clr17
        0x7FC6FF36, // clr18
        0x7FE0FF1E, // clr19
        0x7FF9FF07, // clr20
        0x7FFEED00, // clr21
        0x7FFFD600, // clr22
        0x7FFFBE00, // clr23
        0x7FFFA600, // clr24
        0x7FFF8E01, // clr25
        0x7FFF7701, // clr26
        0x7FFF5F01, // clr27
        0x7FFF4700, // clr28
        0x7FFF2F00, // clr29
        0x7FFF1700, // clr30
        0x7FFE0000  // clr31
    )

    /* Цвет в формате для KML AABBGGRR */
    val radClrsKml = arrayOf(
        "7FFF1701", // clr00
        "7FFF2F01", // clr01
        "7FFF4701", // clr02
        "7FFF6000", // clr03
        "7FFE7600", // clr04
        "7FFE8E00", // clr05
        "7FFFA601", // clr06
        "7FFFBE01", // clr07
        "7FFFD601", // clr08
        "7FFFED00", // clr09
        "7FF9FF06", // clr10
        "7FDFFF1E", // clr11
        "7FC8FF38", // clr12
        "7FAFFE4F", // clr13
        "7F98FF67", // clr14
        "7F80FF7E", // clr15
        "7F68FF97", // clr16
        "7F4EFFAF", // clr17
        "7F36FFC6", // clr18
        "7F1EFFE0", // clr19
        "7F07FFF9", // clr20
        "7F00EDFE", // clr21
        "7F00D6FF", // clr22
        "7F00BEFF", // clr23
        "7F00A6FF", // clr24
        "7F018EFF", // clr25
        "7F0177FF", // clr26
        "7F015FFF", // clr27
        "7F0047FF", // clr28
        "7F002FFF", // clr29
        "7F0017FF", // clr30
        "7F0000FE"  // clr31
    )
    /*
    *   Элементы управления закладки Setup
    */
    lateinit var rbGistogramSpectr: RadioButton
    lateinit var rbLineSpectr: RadioButton
    lateinit var rbClickNone: RadioButton
    lateinit var rbClick1: RadioButton
    lateinit var rbClick10: RadioButton
    lateinit var rbLedNone: RadioButton
    lateinit var rbLed1: RadioButton
    lateinit var rbLed10: RadioButton
    lateinit var cbLedKvantNone: RadioButton
    lateinit var cbLedKvant1: RadioButton
    lateinit var cbLedKvant10: RadioButton
    lateinit var cbMarker: CheckBox
    lateinit var editPolinomA: EditText
    lateinit var editPolinomB: EditText
    lateinit var editPolinomC: EditText
    lateinit var editPolinomD: EditText
    lateinit var editPolinomE: EditText
    lateinit var editLevel1: EditText
    lateinit var editLevel2: EditText
    lateinit var editLevel3: EditText
    lateinit var cbSoundLevel1: CheckBox
    lateinit var cbSoundLevel2: CheckBox
    lateinit var cbSoundLevel3: CheckBox
    lateinit var cbVibroLevel1: CheckBox
    lateinit var cbVibroLevel2: CheckBox
    lateinit var cbVibroLevel3: CheckBox
    lateinit var editCPS2Rh: EditText
    lateinit var rbResolution1024: RadioButton
    lateinit var rbResolution2048: RadioButton
    lateinit var rbResolution4096: RadioButton
    lateinit var editHVoltage: EditText
    lateinit var editHVTempCoef: EditText
    lateinit var textHVActual: TextView
    lateinit var editComparator: EditText
    lateinit var cbSpectrometr: CheckBox
    lateinit var editSMA: EditText
    lateinit var editRejectChann: EditText
    lateinit var rbSpctTypeBq: RadioButton
    lateinit var rbSpctTypeSPE: RadioButton
    lateinit var rbSpctType : RadioGroup
    lateinit var aqureEdit : EditText
    lateinit var sampleTimeEdit: EditText
    lateinit var textAppLogLevel: EditText
    lateinit var textXZoom: EditText
    public lateinit var cbFullScrn: CheckBox            // Управление полноэкранным режимом
    public var fullScrn: Boolean = false                // Флаг для полноэкранного режима
    /*
    *   Цвета для курсора
    */
    public var ColorEraseCursor: Int = 0
    public var ColorActiveCursor: Int = 0

    public var needCalibrate: Boolean = false       // Флаг для инициализации закладки настроек под текущее разрешение прибора
    public var cps: Float = 0.0f                    // Среднее cps
    // TODO: выяснить назначение накопительного среднего CPS и счётчика интервалов.
    public var cpsAVG: Float = 0.0f                 // Среднее значение за длительный интервал.
    public var cpsIntervalCount: Int = 0            // Количество интервалов для усреднения CPS
    public var battLevel: Float = 0.0f              // Уровень батареии
    public var tempMC: Float = 0.0f                 // Температура МК
    public var pulsePerSec: UInt = 0u               // CPS за короткий интервал.
    public var realResolution: Int = 30             // Разрешение на линии 662 кЭв в каналах


    public lateinit var btnSaveBQ: ImageButton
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

    /*
    *   Справочник изотопов
    */
    public data class IsotopsCls (
        var Energy: Int,
        var Name: String,
        var Activity: Int,
    )
    public var isotopSize: Int = 47     // Количество записей в справочнике изотопов.
    public var isotopDelta: Int = 3     // Погрешность поиска в справочнике.
    val isotopList = Array(isotopSize) {IsotopsCls(0, "", 0)}

    /*
    *   Функция находит изотоп по энергии в заданном диапазоне точности.
    *   Выдается первый найденный изотоп
    */
    /**
     * Ищет ближайший изотоп в справочнике [isoTbl] по энергии с допуском ±[realResolution]
     * каналов.
     *
     * Используется в [drawCursor.showCorsor] для отображения подсказки изотопа при тапе
     * по пику в спектре.
     *
     * @param Energy Энергия в кэВ (получена из канала через полином калибровки).
     * @return Найденный [IsotopsCls] или элемент-заглушка с `Energy == 0` если не найдено.
     */
    fun findIsotop(Energy: Int): IsotopsCls {
        var fndIsotop: IsotopsCls = IsotopsCls(0, "", 0)
        for (ii in 0 until isotopSize ) {
            if ((isotopList[ii].Energy >  Energy - isotopDelta) and (isotopList[ii].Energy <  Energy + isotopDelta)) {
                fndIsotop.Energy = isotopList[ii].Energy
                fndIsotop.Name = isotopList[ii].Name
                fndIsotop.Activity = isotopList[ii].Activity
                break
            }
        }
        return fndIsotop
    }

    /*
    *   Функция подготавливает справочник изотопов
    */
    /**
     * Инициализирует встроенный справочник из 47 наиболее частых γ-изотопов (Cs-137, K-40,
     * Co-60, Am-241, Ra-226 и др.).
     *
     * Для каждого — название, энергия пика в кэВ и (опционально) удельная активность для
     * расчёта количества Бк в источнике через площадь пика.
     *
     * Вызывается один раз в [MainActivity.onCreate]. Справочник захардкожен — не загружается
     * с диска или сервера.
     */
    fun loadIsotop() {
        var idxIst = 0
        isotopList[idxIst++] = IsotopsCls(26, "Am-241", 0)                           // 0
        isotopList[idxIst++] = IsotopsCls(30, "I-131", 0)                            // 1
        isotopList[idxIst++] = IsotopsCls(32, "Cs-137, Ba-137", 0)                   // 2
        isotopList[idxIst++] = IsotopsCls(35, "I-125", 0)                            // 3
        isotopList[idxIst++] = IsotopsCls(55, "Lu-176", 0)                           // 4
        isotopList[idxIst++] = IsotopsCls(59, "Am-241", 0)                           // 5
        isotopList[idxIst++] = IsotopsCls(75, "Pa-234m, U-238", 0)                   // 6
        isotopList[idxIst++] = IsotopsCls(81, "Xe-133", 0)                           // 7
        isotopList[idxIst++] = IsotopsCls(141, "Tc-99", 0)                           // 8
        isotopList[idxIst++] = IsotopsCls(160, "I-123", 0)                           // 9
        isotopList[idxIst++] = IsotopsCls(171, "In-111", 0)                          // 10
        isotopList[idxIst++] = IsotopsCls(186, "Ra-226, Bi-214, Pb-214", 0)          // 11
        isotopList[idxIst++] = IsotopsCls(190, "U-235, U-238, Pa-234m", 0)           // 12
        isotopList[idxIst++] = IsotopsCls(202, "Lu-176", 0)                          // 13
        isotopList[idxIst++] = IsotopsCls(208, "Lu-177", 0)                          // 14
        isotopList[idxIst++] = IsotopsCls(238, "Th-232, Ac-228, Tl-208", 0)          // 15
        isotopList[idxIst++] = IsotopsCls(242, "Ra-226, Pb-214, Bi-214", 0)          // 16
        isotopList[idxIst++] = IsotopsCls(245, "In-111", 0)                          // 17
        isotopList[idxIst++] = IsotopsCls(295, "Ra-226, Pb-214, Bi-214", 0)          // 18
        isotopList[idxIst++] = IsotopsCls(296, "Ir-192", 0)                          // 19
        isotopList[idxIst++] = IsotopsCls(307, "Lu-176", 0)                          // 20
        isotopList[idxIst++] = IsotopsCls(308, "Ir-192", 0)                          // 21
        isotopList[idxIst++] = IsotopsCls(317, "Ir-192", 0)                          // 22
        isotopList[idxIst++] = IsotopsCls(338, "Pb-212, Th-232, Ac-228, Tl-208", 0)  // 23
        isotopList[idxIst++] = IsotopsCls(351, "Ra-226, Pb-214, Bi-214", 0)          // 24
        isotopList[idxIst++] = IsotopsCls(364, "I-131", 0)                           // 25
        isotopList[idxIst++] = IsotopsCls(392, "In-113m", 0)                         // 26
        isotopList[idxIst++] = IsotopsCls(412, "Au-198", 0)                          // 27
        isotopList[idxIst++] = IsotopsCls(468, "Ir-192", 0)                          // 28
        isotopList[idxIst++] = IsotopsCls(511, "Annihilation", 0)                    // 29
        isotopList[idxIst++] = IsotopsCls(538, "Pb-212,Th-232,Ac-228", 0)            // 30
        isotopList[idxIst++] = IsotopsCls(583, "Tl-208, Th-232, Ac-228", 0)          // 31
        isotopList[idxIst++] = IsotopsCls(609, "Ra-226, Pb-214, Bi-214", 0)          // 32
        isotopList[idxIst++] = IsotopsCls(662, "Ba-137, Cs-137", 1683)               // 33
        isotopList[idxIst++] = IsotopsCls(750, "U-238, U-235, Pa-234m", 0)           // 34
        isotopList[idxIst++] = IsotopsCls(911, "Th-232, Pb-212, Ac-228, Tl-208", 0)  // 35
        isotopList[idxIst++] = IsotopsCls(920, "Tl-20", 0)                           // 36
        isotopList[idxIst++] = IsotopsCls(1001, "U-238, U-235, Pa-234m", 0)          // 37
        isotopList[idxIst++] = IsotopsCls(1120, "Ra-226, Pb-214, Bi-214", 0)         // 38
        isotopList[idxIst++] = IsotopsCls(1173, "Co-60", 0)                          // 39
        isotopList[idxIst++] = IsotopsCls(1332, "Co-60", 0)                          // 40
        isotopList[idxIst++] = IsotopsCls(1460, "K-40", 0)                           // 41
        isotopList[idxIst++] = IsotopsCls(1588, "Th-232, Ac-228", 0)                 // 42
        isotopList[idxIst++] = IsotopsCls(1600, "Th-232, Pb-212, Ac-228, Tl-208", 0) // 43
        isotopList[idxIst++] = IsotopsCls(1760, "Ra-226, Pb-214, Bi-214", 0)         // 44
        isotopList[idxIst++] = IsotopsCls(2200, "Ra-226, Pb-214, Bi-214", 0)         // 45
        isotopList[idxIst++] = IsotopsCls(2614, "Th-232, Pb-212, Ac-228, Tl-208", 0) // 46
    }

    fun initializeBluetoothInterface() {
        if (!::BTT.isInitialized) {
            BTT = BluetoothInterface()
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
        GO.currentDetector = GO.PP.getPropInt(propDetector).toLong()
    }

    /* Запуск таймера для автоматического подключения */
    /**
     * Запускает [tmFull] ([intervalTimer]) — авто-реконнект таймер. Каждые 10 секунд
     * проверяет [BluetoothInterface.connected]; если false → `destroyDevice + initLeDevice`.
     *
     * Вызывается в [MainActivity.onCreate] после получения всех разрешений и проверок.
     * Повторный запуск блокируется через [oneShotBLETimer], повторное расписание — через [intervalTimer].
     */
    fun startBluetoothTimer() {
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
            //GO.viewPager.setCurrentItem(0, false)
            //GO.viewPager.setCurrentItem(4, false)
            Toast.makeText(GO.mainContext, GO.mainContext.getString(R.string.mac_not_set), Toast.LENGTH_LONG ).show()
            GO.txtStat1.visibility = View.INVISIBLE
            GO.txtStat2.visibility = View.INVISIBLE
            GO.txtStat3.visibility = View.INVISIBLE
            GO.txtIsotopInfo?.visibility = View.INVISIBLE
            GO.viewPager.setCurrentItem(4, false)
        }
    }

    /* Создание радужного массива */
    private lateinit var bitmap: Bitmap
    private lateinit var canvas: Canvas
    val imp = arrayOfNulls<ImageProvider?>(16)
    /**
     * Подготавливает массив [impArr] из 32 [ImageProvider] — цветных точек для отрисовки
     * треков на карте. Цвета берутся из [radClrs] (синий → красный, ARGB с alpha 0x7F).
     *
     * Также создаёт [impBLACK] — fallback-иконка для точек без валидных данных (CPS == 0).
     *
     * Вызывается из [BluZMapFragment.onViewCreated] перед первой отрисовкой трека.
     */
    fun createRainbowColors() {
        val drawable = ContextCompat.getDrawable(GO.mainContext, R.drawable.ic_gps_point)!!.mutate()
        bitmap = createBitmap(drawable.intrinsicWidth, drawable.intrinsicHeight)
        canvas = Canvas(bitmap)
        for (i in imp.indices) {
            val hue = i * 270f / imp.size  // От 0 до ~270 градусов
            val hsv = floatArrayOf(hue, 1.0f, 1.0f)  // Насыщенность и яркость = 100%
            DrawableCompat.setTint(drawable, Color.HSVToColor(hsv))
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            imp[i] = ImageProvider.fromBitmap(bitmap.copy(Bitmap.Config.ARGB_8888, false))
        }
    }

    /* База данных */

    private var _database: AppDatabase? = null

    val database: AppDatabase
        get() {
            if (_database == null) {
                _database = AppDatabase.getDatabase(mainContext)
            }
            return _database!!
        }

    val dao: DosimeterDao
        get() = database.dosimeterDao()

}
