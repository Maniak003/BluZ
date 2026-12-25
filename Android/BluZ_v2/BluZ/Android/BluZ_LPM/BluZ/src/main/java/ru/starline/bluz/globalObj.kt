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
import ru.starline.bluz.GO
import ru.starline.bluz.data.AppDatabase
import ru.starline.bluz.data.dao.DosimeterDao
import ru.starline.bluz.data.entity.TrackDetail
import kotlin.math.pow
import kotlin.math.round
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Глобальный объект состояния приложения (псевдоним `GO`).
 *
 * **Антипаттерн с точки зрения чистой архитектуры**, но переписывать на полный DI/MVVM
 * никто не будет — слишком велик объём. Содержит:
 *  - Ссылки на [BluetoothInterface], БД-DAO, MapKit-карту
 *  - Все измерения с прибора ([cps], [tempMC], [battLevel], [PCounter], [messTm], etc)
 *  - `prop*`-поля (то, что пользователь хочет — настройки в SharedPreferences `device.properties`)
 *  - `HW*`-поля (то, что прибор сейчас имеет — копируется из [DeviceFrame.hw])
 *  - Ссылки на View (lateinit для долгоживущих в Activity, nullable для view внутри фрагментов)
 *  - Палитру [radClrs] для отрисовки треков на карте
 *  - Справочник изотопов через [loadIsotop]
 *  - 6 draw-объектов ([drawSPECTER], [drawHISTORY], etc) — создаются в `App.onCreate`,
 *    живут на протяжении всей жизни процесса
 *
 * **Соглашения:**
 *  - View-ссылки внутри фрагмента (Spectrum hero, Dose hero, History numbers) — `TextView?`,
 *    привязываются в `onViewCreated`, обнуляются в `onDestroyView`
 *  - View-ссылки в Activity (`txtStat1`, `bzCpsValue`) — `lateinit var TextView`, не сбрасываются
 *  - Числовые поля (`cps`, `tempMC`, etc) — обычные, не сбрасываются между фрагментами
 *  - `prop*` ↔ `HW*` синхронизируются через [readConfigFormDevice] (HW→prop) и
 *    [SettingsFragment] Save+Write (prop → прибор)
 *
 * Создан 27 июня 2024 автором приложения. Текущий объём ~1100 строк.
 *
 * @see [updateSpecSubtitle] — пример типового метода-обновления UI из состояния
 * @see [formatClock] — утилита форматирования длительности с днями
 * @see [showStatistics] — центральная функция рендеринга StatusStrip + secondary stats
 */
class globalObj {
    public val propCfgADDRESS: String = "Address"
    public val propCfgBLEDeviceName: String = "BluZ"
    public val propCfgSpectrGraphType: String = "SpecterGraphType"
    public val propCfgColorDozimeter: String = "ColorDozimeter"
    public val propCfgColorDozimeterSMA: String = "ColorDozimeterSMA"
    public val propCfgColorSpecterLin: String = "ColorLin"
    public val propCfgColorSpecterLog: String = "ColorLog"
    public val propCfgColorSpecterFone: String = "ColorFone"
    public val propCfgColorSpecterFoneLg: String = "ColorFoneLg"
    public val propCfgColorSpecterLinGisto: String = "ColorLinGisto"
    public val propCfgColorSpecterLogGisto: String = "ColorLogGisto"
    public val propCfgColorSpecterFoneGisto: String = "ColorFoneGisto"
    public val propCfgColorSpecterFoneLgGisto: String = "ColorFoneLgGisto"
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
    public val propCfgCoef1024A: String = "CoeffA"
    public val propCfgCoef1024B: String = "CoeffB"
    public val propCfgCoef1024C: String = "CoeffC"
    public val propCfgCoef2048A: String = "Coeff2048A"
    public val propCfgCoef2048B: String = "Coeff2048B"
    public val propCfgCoef2048C: String = "Coeff2048C"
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
    public val propCfgSMAWindow: String = "SMAWindow"
    public val propCfgRejectCann: String = "RejectConn"
    public val propCfgSaveSpecterType: String = "saveSpecterType"
                                          //0.013870353993599009
    public val acuricyPatern : String = "###0.##################"
    public val propAquracy : String = "AquracyDozimeter"
    public val propFullScrn: String = "FullScreen"
    public val propNightMode: String = "NightMapMode"
    public val propSaveTrackType: String = "SaveTrackType"
    public val propSampleTime: String = "SampleTime"
    public val propLogLevel: String = "applicationLogLevel"
    public val propPaddingLeft: String = "PaddingLeft"
    public val propPaddingRight: String = "PaddingRight"
    public val propXZoom: String = "XZoom"
    public val propUnits: String = "UnitsMess"
    public val propDetector: String = "DetectorType"
    public val propAutoLoadDeviceCfg: String = "AutoLoadDeviceCfg"
    public val propShowBatteryPercent: String = "ShowBatteryPercent"
    /** Чувствительность ВВ → канал пика. Заполняется при первой «Первичной автокалибровке».
     *  Δch = hvSensitivity × (V_old − V_new), т.к. ВВ работает наоборот (меньше DAC = выше реальное напряжение). */
    public val propHvSensitivity: String = "HvSensitivity"
    /** Последний рабочий уровень компаратора, найденный автокалибровкой. Используется
     *  «Повторной калибровкой» как стартовая точка вместо итеративного подбора. */
    public val propCompNoiseLevel: String = "CompNoiseLevel"

    public var autoLoadDeviceCfg: Boolean = false
    public var showBatteryPercent: Boolean = false
    public var hvSensitivity: Float = 0.0f
    public var compNoiseLevel: Int = 0

    public var allPermissionAccept: Boolean = false
    public var LEMAC: String = ""               // default 00:08:E1:2A:12:34
    public lateinit var mainContext: Context
    public lateinit var drawSPECTER: drawSpecter
    public lateinit var drawSG: drawSGramm
    public var drawSGinit = false
    public val deltaSPCT = DoubleArray(1024)
    public var startTimeSGram: Long = 0
    public lateinit var sGramView: ImageView
    public var deltaStartIdx: Int = 0
    public var deltaEndIdx: Int = 0
    public var deltaCursorStartIdx: Int = 0
    public var deltaCursorEndIdx: Int = -1
    public lateinit var sGrammCursorView: ImageView
    public lateinit var deltaSpectrViewCursor: ImageView
    public lateinit var deltaSpectrView: ImageView
    public lateinit var sGramRowText: TextView
    public lateinit var sGrammTextCounter: TextView
    public lateinit var sGramStartTimeText: TextView
    public lateinit var drawHISTORY: drawHistory
    public lateinit var drawDOZIMETER: drawDozimeter
    public lateinit var drawCURSOR: drawCursor
    public lateinit var drawHistoryCURSOR:drawHistoryCursor
    public lateinit var drawLOG: drawLogs
    public var appLogBuffer: String = ""
    public var appLogLevel: Int = 0
    public var whVersInfo: UInt = 0u
    public var paddingLeft: Int = 0
    public var paddingRight: Int = 0
    public var xZoom: Float = 1.0f
    public var xZoomHistory: Float = 1.0f
    public var xPosition: Float = 0.0f
    public var xPositionHistory: Float = 0.0f
    public var unitsMess: Int = 0
    public lateinit var drawExamp: drawExmple
    public var drawObjectInit: Boolean = true
    public var drawObjectInitHistory: Boolean = true
    public var drawDozObjectInit: Boolean = true
    public var drawCursorObjectInit: Boolean = true
    public var drawHistoryCursorObjectInit: Boolean = true
    public var exampleObjectInit: Boolean = true
    public var pagerFrame: Int = 1
    public lateinit var BTT:  BluetoothInterface
    public var initBT: Boolean = false
    public var initDOZ: Boolean = false
    public lateinit var adapter: NumberAdapter
    public lateinit var textMACADR: EditText
    public val bColor: buttonColor = buttonColor()
    public lateinit var indicatorBT: TextView
    public lateinit var viewPager: ViewPager2
    public lateinit var PP: propControl
    public lateinit var scanButton: Button
    public lateinit var btnSpecterSS: ImageButton
    public var btnSpecterSSisInit: Boolean = false
    public var specterRunning: Boolean = false          // true = идёт запись спектра (иконка стоп, фон red)
    public lateinit var btnReadFromDevice: Button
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
    public lateinit var  enrgCalc: energyCalculator
    public var focusSetVw: Int = 0                      // Выбор элемента в закладке настроек.
    public var inhibitAlarm : Boolean = false           // Флаг состояния запрета тревоги

    // Phase B StatusStrip — discrete values with icons
    public lateinit var bzCpsValue: TextView
    public lateinit var bzClockValue: TextView
    public lateinit var bzTempValue: TextView
    public lateinit var bzBattValue: TextView
    public lateinit var bzBtDot: View
    public lateinit var bzBtIcon: android.widget.ImageView
    public lateinit var bzBtRssi: TextView
    public lateinit var bzStatusStrip: View
    public lateinit var imageAlarmActive: android.widget.ImageView

    // Phase C Spectrum hero — set by SpectrumFragment, nullable
    public var bzSpecDoseValue: TextView? = null
    public var bzSpecAvgValue: TextView? = null
    public var bzSpecDoseUnit: TextView? = null
    public var bzSpecAvgUnit: TextView? = null
    public var bzRecClock: TextView? = null
    public var bzRecLabel: TextView? = null
    public var bzSpecSubtitle: TextView? = null    // "КАНАЛОВ · 2048 · 12 – 3014 кэВ" над "Гамма-спектр"
    public var bzSpecPageIsHistory: Boolean = false // true когда нижний pager на странице "История"
    public var bzTotalSpectrPulses: TextView? = null

    // Phase D History hero — nullable
    public var bzHistDuration: TextView? = null
    public var bzHistIntegralValue: TextView? = null
    public var bzHistAvgCpsValue: TextView? = null

    // Phase D2 Dose hero — nullable
    public var bzDoseHeroValue: TextView? = null
    public var bzDoseHeroUnit: TextView? = null
    public var bzDoseHeroUnit1: TextView? = null
    public var bzDoseAvgLabel: TextView? = null
    public var bzDoseStatusPill: TextView? = null
    public var bzDoseStatusTitle: TextView? = null
    public var configDataReady: Boolean = false         // Флаг готовности параметров из прибора
    public var propButtonInit: Boolean = false          // Флаг активности изменения состояния переключателей
    public var bluetoothRunning: Boolean = false        // Флаг активности таймера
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
    public var clockShowSecondsHist: Boolean = false   // Режим таймера дозиметра/истории
    public var currentDetector: Long = 0L
    public var curretnDetectorName: String = ""
    public lateinit var recordTrc: Button
    public var trackIsRecordeed: Boolean = false
    public var saveTrackType: Int = 0
    public lateinit var rbTrackFmt: RadioGroup
    public lateinit var rbKMLType: RadioButton
    public lateinit var rbGPXType: RadioButton
    public lateinit var buttonSaveTrack: Button
    public var Current_RSSI: Int = -400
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
    var aqureValue: Int = 100
    public lateinit var cbFullScrn: CheckBox            // Управление полноэкранным режимом
    public var fullScrn: Boolean = false                // Флаг для полноэкранного режима
    /*
    *   Цвета для курсора
    */
    public var ColorEraseCursor: Int = 0
    public var ColorActiveCursor: Int = 0

    /*
    *   Цвета для графика дозиметра
    */
    public var ColorDosimeter: Int = 0              // Цвет графика дозиметра
    public var ColorDosimeterSMA: Int = 0           // Цвет графика SMA дозиметра
    /*
     *  Цвета для графика спектра типа линия
     */
    public var ColorLin: Int = 0                    // Цвет линейного графика
    public var ColorLog: Int = 0                    // Цвет логарифмического графика
    public var ColorFone: Int = 0                   // Цвет линейного графика фона
    public var ColorFoneLg: Int = 0                 // Цвет логарифмического графика фона
    /*
     *  Цвета для графика типа гистограмма
     */
    public var ColorLinGisto: Int = 0
    public var ColorLogGisto: Int = 0
    public var ColorFoneGisto: Int = 0
    public var ColorFoneLgGisto: Int = 0

    public var specterType: Int = 0                 // Разрешение спектра полученное из прибора
    public var specterGraphType: Int = 0            // Тип отображаемого спектра 0 - Линия, 1 - Гистограмма
    public var spectrResolution: Int = 0            // Разрешение спектра из настроек
    public var needCalibrate: Boolean = false       // Флаг для инициализации закладки настроек под текущее разрешение прибора
    public var PCounter: UInt = 0u                  // Всего принято частиц
    public var cps: Float = 0.0f                    // Среднее cps
    public var cpsAVG: Float = 0.0f                 // Среднее значение за длительный интервал.
    public var cpsIntervalCount: Int = 0            // Количество интервалов для усреднения CPS
    public var messTm:UInt = 0u                     // Время измерения
    public var spectrometerTime:UInt = 0u           // Время работы спектрометра
    public var historyTime: UInt = 0u               // Время набора истории
    public var spectrometerPulse: UInt = 0u         // Количество импульсов от спектрометра
    public var battLevel: Float = 0.0f              // Уровень батареии
    public var compMED: Float = 0.0f                // Компенсированный МЭД
    public var tempMC: Float = 0.0f                 // Температура МК
    public var pulsePerSec: UInt = 0u               // CPS за короткий интервал.
    public var rejectChann: Int = 10                // Количество каналов от начала, не отображаемых на гистограмме
    public var realResolution: Int = 30             // Разрешение на линии 662 кЭв в каналах

    /* Параметры для хранения в приборе */
    public var propSoundKvant: Int = 0              // Озвучка прихода частицы
    public var propLedKvant: Int = 0                // Подсветка прихода частицы
    public var propLevel1: Int = 0                  // Значение первого уровня
    public var propLevel2: Int = 0                  // Значение второго уровня
    public var propLevel3: Int = 0                  // Значение третьего уровня
    public var propSoundLevel1: Boolean = true      // Разрешение звука первого уровня
    public var propSoundLevel2: Boolean = true      // Разрешение звука второго уровня
    public var propSoundLevel3: Boolean = true      // Разрешение звука третьего уровня
    public var propVibroLevel1: Boolean = true      // Разрешение вибро первого уровня
    public var propVibroLevel2: Boolean = true      // Разрешение вибро второго уровня
    public var propVibroLevel3: Boolean = true      // Разрешение вибро третьего уровня
    public var propAutoStartSpectrometr: Boolean = false
    public var propCPS2UR: Float = 0.0f             // Коэффициент пересчета CPS в uRh
    public var propCPSLevel1: Float = 0.0f
    public var propCPSLevel2: Float = 0.0f
    public var propCPSLevel3: Float = 0.0f
    //public var propCoef1024A: Float = 0.0f          // Коэффициенты полинома преобразования канала в энергию
    //public var propCoef1024B: Float = 0.0f
    //public var propCoef1024C: Float = 0.0f
    //public var propCoef2048A: Float = 0.0f
    //public var propCoef2048B: Float = 0.0f
    //public var propCoef2048C: Float = 0.0f
    public var propCoef4096A: Float = 0.0f
    public var propCoef4096B: Float = 0.0f
    public var propCoef4096C: Float = 0.0f
    public var propCoef4096D: Float = 0.0f
    public var propCoef4096E: Float = 0.0f
    public var propComparator: UShort = 0u          // Уровень компаратора
    public var propHVoltage: UShort = 0u            // Уровень высокого напряжения
    public var propHVTempCoef: Int = 0             // Температурная коррекция высокого напряжения, 0.001 кода DAC на °C
    public var windowSMA: Int = 5
    public var sampleTime: Int = 0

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


    public var HWpropSoundKvant: Boolean = false      // Озвучка прихода частицы
    public var HWpropClick10: Boolean = false         // Деление на 10 при озвучке события
    public var HWpropLedKvant: Boolean = true         // Подсветка прихода частицы
    public var HWpropLed10: Boolean = false           // Деление на 10 при работе светодиода
    public var HWpropLevel1: Int = 0
    public var HWpropLevel2: Int = 0
    public var HWpropLevel3: Int = 0
    public var HWpropSoundLevel1: Boolean = true
    public var HWpropSoundLevel2: Boolean = true
    public var HWpropSoundLevel3: Boolean = true
    public var HWpropVibroLevel1: Boolean = true
    public var HWpropVibroLevel2: Boolean = true
    public var HWpropVibroLevel3: Boolean = true

    public var HWpropCPS2UR: Float = 0.0f

    public var HWpropHVoltage: UShort = 0u
    public var HWpropHVTempCoef: Int = 0

    public var HWpropComparator: UShort = 0u

    public var HWspectrResolution: Int = 0

    public var HWpropAutoStartSpectrometr: Boolean = false

    //public var HWCoef1024A: Float = 0.0f
    //public var HWCoef1024B: Float = 0.0f
    //public var HWCoef1024C: Float = 0.0f

    //public var HWCoef2048A: Float = 0.0f
    //public var HWCoef2048B: Float = 0.0f
    //public var HWCoef2048C: Float = 0.0f

    public var HWCoef4096A: Float = 0.0f
    public var HWCoef4096B: Float = 0.0f
    public var HWCoef4096C: Float = 0.0f
    public var HWCoef4096D: Float = 0.0f
    public var HWCoef4096E: Float = 0.0f
    public var HWAqureValue: UShort = 0u
    public var HWSampleTime: UByte = 0u

    /**
     * Рендерит все dose-readouts (Spectrum hero, Dose hero, legacy `txtStat3`, status pill
     * NORMAL/L1/L2/L3/OVERLOAD) из кэшированного состояния в [globalObj].
     *
     * **Не зависит от пришедшего фрейма** — берёт значения из `GO.pulsePerSec`, `GO.cps`,
     * `GO.overloadFlag`, `GO.unitsMess`, `GO.propCPS2UR`, `GO.propLevel1/2/3`. Поэтому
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

    fun applyDoseReadouts() {
        val hasCoef = GO.propCPS2UR > 0f

        val doseText: String; val doseUnit: String
        val avgText:  String; val avgUnit:  String
        val avgSpectrText: String;
        if (hasCoef) {
            val doze    = round(GO.pulsePerSec.toFloat() * GO.propCPS2UR * 100f) / 100f
            val avgDoze = round(GO.cps * GO.propCPS2UR * 100f) / 100f
            var avgSpectrDoze = 0f
            if (GO.spectrometerTime > 0u) {
                avgSpectrDoze = round(GO.spectrometerPulse.toFloat() / GO.spectrometerTime.toFloat() * GO.propCPS2UR * 100f) / 100f
            }
            val useSievert = GO.unitsMess == 1
            val (d, du) = formatDoseScaled(doze, useSievert)
            val (a, au) = formatDoseScaled(avgDoze, useSievert)
            val (s, su) = formatDoseScaled(avgSpectrDoze, useSievert)
            doseText = d; doseUnit = du; avgText = a; avgUnit = au; avgSpectrText = s
        } else {
            doseText = "%d".format((GO.spectrometerPulse.toFloat() / GO.pulsePerSec.toFloat()).toLong())
            avgSpectrText = "%d".format(GO.pulsePerSec.toLong())
            avgText  = "%.2f".format(GO.cps)
            doseUnit = "cps"
            avgUnit  = "cps"
        }
        val accurDose = if (GO.viewPager.currentItem == 0) {
            if (GO.spectrometerPulse == 0u) {
                ""
            } else {
                "(%.1f%%)".format(300.0 / kotlin.math.sqrt(GO.spectrometerPulse.toDouble()))
            }
        } else {
            "(%.1f%%)".format(300.0 / kotlin.math.sqrt(GO.PCounter.toDouble()))
        }
        /* Spectrum hero */
        GO.bzTotalSpectrPulses?.text = GO.spectrometerPulse.toString()
        GO.bzSpecDoseValue?.text = doseText
        GO.bzSpecAvgValue?.text  = avgSpectrText + accurDose
        GO.bzSpecDoseUnit?.text  = doseUnit
        GO.bzSpecAvgUnit?.text   = avgUnit
        GO.bzSpecDoseValue?.setTextColor(
            ContextCompat.getColor(
                GO.mainContext,
                if (GO.overloadFlag) R.color.bz_danger else R.color.bz_accent
            )
        )

        /* Dose hero */
        GO.bzDoseHeroValue?.text = doseText
        GO.bzDoseHeroUnit?.text  = doseUnit
        GO.bzDoseAvgLabel?.text  = "$avgText $accurDose"
        GO.bzDoseHeroUnit1?.text = avgUnit
        GO.bzDoseHeroValue?.setTextColor(
            ContextCompat.getColor(
                GO.mainContext,
                if (GO.overloadFlag) R.color.bz_danger else R.color.bz_accent
            )
        )
        // Состояние тревоги: 0=норма, 1/2/3=превышение порога L1/L2/L3, 4=перегрузка.
        // Пороги в CPS (propLevel1/2/3); если порог == 0, он не учитывается.
        val cpsNow = GO.pulsePerSec.toInt()
        val alarmLvl = when {
            GO.overloadFlag -> 4
            GO.propLevel3 > 0 && cpsNow >= GO.propLevel3 -> 3
            GO.propLevel2 > 0 && cpsNow >= GO.propLevel2 -> 2
            GO.propLevel1 > 0 && cpsNow >= GO.propLevel1 -> 1
            else -> 0
        }
        when (alarmLvl) {
            4 -> {
                GO.bzDoseStatusPill?.text = "OVERLOAD"
                GO.bzDoseStatusPill?.setBackgroundResource(R.drawable.bg_bz_chip_danger)
                GO.bzDoseStatusPill?.setTextColor(ContextCompat.getColor(GO.mainContext, R.color.bz_on_danger))
                GO.bzDoseStatusTitle?.text = "Перегрузка"
            }
            3 -> {
                GO.bzDoseStatusPill?.text = "L3"
                GO.bzDoseStatusPill?.setBackgroundResource(R.drawable.bg_bz_chip_danger)
                GO.bzDoseStatusPill?.setTextColor(ContextCompat.getColor(GO.mainContext, R.color.bz_on_danger))
                GO.bzDoseStatusTitle?.text = "Превышение порога 3"
            }
            2 -> {
                GO.bzDoseStatusPill?.text = "L2"
                GO.bzDoseStatusPill?.setBackgroundResource(R.drawable.bg_bz_chip_accent)
                GO.bzDoseStatusPill?.setTextColor(ContextCompat.getColor(GO.mainContext, R.color.bz_alert_l2))
                GO.bzDoseStatusTitle?.text = "Превышение порога 2"
            }
            1 -> {
                GO.bzDoseStatusPill?.text = "L1"
                GO.bzDoseStatusPill?.setBackgroundResource(R.drawable.bg_bz_chip_accent)
                GO.bzDoseStatusPill?.setTextColor(ContextCompat.getColor(GO.mainContext, R.color.bz_warn))
                GO.bzDoseStatusTitle?.text = "Превышение порога 1"
            }
            else -> {
                GO.bzDoseStatusPill?.text = "NORMAL"
                GO.bzDoseStatusPill?.setBackgroundResource(R.drawable.bg_bz_chip_accent)
                GO.bzDoseStatusPill?.setTextColor(ContextCompat.getColor(GO.mainContext, R.color.bz_accent))
                GO.bzDoseStatusTitle?.text = "В норме"
            }
        }

        /* Legacy CPS / dose line */
        if (GO.overloadFlag) {
            @Suppress("DEPRECATION")
            GO.txtStat3.setText(Html.fromHtml("<font color=#FF2EE8>Overload"))
        } else if (hasCoef) {
            GO.txtStat3.text = "CPS:%d (%s %s) Avg:%s %s".format(
                GO.pulsePerSec.toLong(), doseText, doseUnit, avgText, avgUnit
            )
        } else {
            GO.txtStat3.text = "CPS:%d Avg:%.2f cps".format(GO.pulsePerSec.toLong(), GO.cps)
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
            arrayOf("мкЗв/ч", "мЗв/ч", "Зв/ч")
        else
            arrayOf("мкР/ч", "мР/ч", "Р/ч")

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


    /** Обновляет subtitle на вкладке Spectrum: количество каналов + диапазон энергий
     *  (от первого "живого" канала с учётом GO.rejectChann до последнего) в кэВ.
     *  Диапазон не показывается, если калибровка не задана (коэффициент A == 0).
     *  Не трогает subtitle, когда сейчас активна страница "История". */
    fun updateSpecSubtitle() {
        val tv = bzSpecSubtitle ?: return
        if (bzSpecPageIsHistory) return
        val channels = when (GO.spectrResolution) {
            1 -> 2048
            2 -> 4096
            else -> 1024
        };
        /*
        when (GO.spectrResolution) {
            1 -> { a = GO.propCoef2048A; b = GO.propCoef2048B; c = GO.propCoef2048C }
            2 -> { a = GO.propCoef4096A; b = GO.propCoef4096B; c = GO.propCoef4096C }
            else -> { a = GO.propCoef1024A; b = GO.propCoef1024B; c = GO.propCoef1024C }
        }*/
        /*
        val powVal = when (GO.spectrResolution) {
            1 -> 2.0f
            2 -> 1.0f
            else -> 4.0f
        }*/
        if (GO.propCoef4096A == 0f && GO.propCoef4096B == 0f  && GO.propCoef4096C == 0f ) {
            // Калибровка не выставлена или 1:1 — диапазон не показываем.
            tv.text = "КАНАЛОВ · $channels"
            return
        } else {
            // Первый "живой" канал ограничен аппаратным порогом компаратора.
            //val firstCh = 0
            val lastCh = channels - 1
            val eFirst = 0
            val eLast = GO.enrgCalc.channelToEnergy(lastCh, GO.spectrResolution).toInt()
            /* Проверка корректности калибровки */
            if (eLast < 0f || eLast > 10000f) {
                tv.text = "КАНАЛОВ · $channels"
            } else {
                tv.text = "КАНАЛОВ · $channels · $eFirst – $eLast кэВ"
            }
        }
    }

    /* Форматирование длительности: секунды или hh:mm:ss (с dd: префиксом при >= 1 дня) */
    fun formatClock(totalSec: Int, showSeconds: Boolean): String {
        if (showSeconds) return "$totalSec сек"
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
    *   Вывод статистики для дозиметра и спектрометра
    */
    /**
     * Центральный метод обновления статистических TextView приложения.
     *
     * **Что обновляет:**
     *  - `bzClockValue` (часы в StatusStrip сверху) — всегда общий аптайм прибора (`messTm`)
     *    через [formatClock] с флагом `clockShowSecondsHist`
     *  - `bzRecClock` (нижний таймер на странице Spectrum) — время работы спектрометра
     *    (`spectrometerTime`) с флагом `clockShowSecondsSpec`
     *  - `bzHistDuration` (на странице history) — то же что bzClockValue
     *  - `txtStat1` (legacy скрытый) — температура, RSSI, заряд АКБ (цвет по уровню)
     *  - `txtStat2` (legacy) — Total impulse + accuracy (3 sigma) + Avg
     *  - `txtCompMED` (legacy) — компенсированный МЭД, если активна MLEM-фильтрация
     *
     * Вызывается из [MainActivity.applyFrameToUi] на каждый BLE-фрейм, а также из click
     * handlers (например при переключении секундного режима таймера).
     */
    fun showStatistics() {
        /*
        *  Перевод в дни, часы, минуты, секунды
        */
        //var dd: Int = GO.messTm.toInt() / 86400
        //var hh: Int = (GO.messTm.toInt() - dd * 86400) /  3600
        //var mm: Int = GO.messTm.toInt() / 60 % 60
        //var ss: Int = GO.messTm.toInt() / 1 % 60

        //var ddS: Int = GO.spectrometerTime.toInt() / 86400
        //var hhS: Int = (GO.spectrometerTime.toInt() - ddS * 86400) /  3600
        //var mmS: Int = GO.spectrometerTime.toInt() / 60 % 60
        //var ssS: Int = GO.spectrometerTime.toInt() / 1 % 60

        // Статусбар сверху — показания времени в зависимости от режима.
        //
        //val tmpStr: String = if (GO.viewPager.currentItem == 0) {
        //    String.format("Time:%02d:%02d:%02d:%02d", ddS, hhS, mmS, ssS)
        //} else {
        //    String.format("Time:%02d:%02d:%02d:%02d", dd, hh, mm, ss)
        //}
        if (::bzClockValue.isInitialized) {
            when (GO.viewPager.currentItem) {
                /* Закладка спектрометра */
                0 -> {
                    bzClockValue.text = formatClock(GO.spectrometerTime.toInt(), GO.clockShowSecondsHist)
                }
                /* Закладка спектрограммы */
                1 -> {
                    if (GO.startTimeSGram == 0L) {
                        bzClockValue.text = formatClock(0, GO.clockShowSecondsHist)
                    } else {
                        bzClockValue.text = formatClock(((System.currentTimeMillis() - GO.startTimeSGram) / 1000).toInt(), GO.clockShowSecondsHist)
                    }
                }
                /* Закладка исторического спектра */
                2 -> {
                    bzClockValue.text = formatClock(0, GO.clockShowSecondsHist)
                }
                /* Закладка дозиметра */
                3 -> {
                    bzClockValue.text = formatClock(GO.messTm.toInt(), GO.clockShowSecondsHist)
                }
                /* Закладка настроек */
                else -> {
                    bzClockValue.text = formatClock(GO.messTm.toInt(), GO.clockShowSecondsHist)
                }
            }
        }
        bzRecClock?.text = formatClock(GO.spectrometerTime.toInt(), GO.clockShowSecondsSpec)
        bzHistDuration?.text = formatClock(GO.messTm.toInt(), GO.clockShowSecondsHist)

        /*
        *   Вывод первой строки статистики
        */
        /* Уровень сигнала */
        //var str_rssi = ""
        //if (GO.Current_RSSI > -400) {
        //    str_rssi = String.format(" %sdBm ", GO.Current_RSSI.toString())
        //}

        /* Напряжение батареи */
        //if (GO.battLevel < 3.0f) {  // Уровень батареи низкий
        //    GO.txtStat1.setText(Html.fromHtml("${GO.tempMC.toInt()}&#176C ${str_rssi}<font color=#C80000> ${GO.battLevel} v </font>$tmpStr", HtmlCompat.FROM_HTML_MODE_LEGACY))
        //} else if (GO.battLevel < 3.5f) { // Уровнь батареи ниже 50%
        //    GO.txtStat1.setText(Html.fromHtml("${GO.tempMC.toInt()}&#176C ${str_rssi}<font color=#ffff00> ${GO.battLevel} v </font>$tmpStr", HtmlCompat.FROM_HTML_MODE_LEGACY))
        //} else {
        //    GO.txtStat1.setText(Html.fromHtml("${GO.tempMC.toInt()}&#176C ${str_rssi}<font color=#00ff00> ${GO.battLevel} v </font>$tmpStr", HtmlCompat.FROM_HTML_MODE_LEGACY))
        //}

        /*
        *   Вывод второй строки статистики
        */
        //var aquracy3S: Double
        //var cpsS: Float
        //var pulseS: Int

        //if (GO.viewPager.currentItem == 0) {        // Статистика для спектрометра
            /* Расчет погрешности по трем сигмам для спектрометра */
        //    aquracy3S = 300.0 / kotlin.math.sqrt(GO.spectrometerPulse.toDouble())
        //    cpsS = GO.spectrometerPulse.toFloat() / GO.spectrometerTime.toFloat()
        //    pulseS = GO.spectrometerPulse.toInt()
        //} else { // Статистика для дозиметра
            /* Расчет погрешности по трем сигмам для дозиметра */
        //    aquracy3S = 300.0 / kotlin.math.sqrt(GO.PCounter.toDouble())
        //    cpsS = GO.cps
        //    pulseS = GO.PCounter.toInt()
        //}

        //GO.txtStat2.text = String.format("Total:%d(%.2f%%) Avg:%.2f", pulseS, aquracy3S, cpsS)

        /* Вывод энергокомпенсированной дозы */
        if (GO.drawSPECTER.flagMLEM) {
            GO.txtCompMED.text = when (GO.unitsMess) {
                1 -> {
                    "EDR: %.3f uSv/h".format(GO.compMED * 0.01f)
                }
                else -> {
                    "EDR: %.2f uR/h".format(GO.compMED)
                }
            }
        } else {
            GO.txtCompMED.text = ""
        }
    }

    /*
    *   Справочник изотопов
    */
    public data class IsotopsCls (
        var Energy: Int,
        var Name: String,
        var Activity: Int,
        var Channel: Int
    )
    public var isotopSize: Int = 47     // Количество записей в справочнике изотопов.
    public var isotopDelta: Int = 3     // Погрешность поиска в справочнике.
    val isotopList = Array(isotopSize) {IsotopsCls(0, "", 0, 0)}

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
        var fndIsotop: IsotopsCls = IsotopsCls(0, "", 0, 0)
        for (ii in 0 until isotopSize ) {
            if ((isotopList[ii].Energy >  Energy - isotopDelta) and (isotopList[ii].Energy <  Energy + isotopDelta)) {
                fndIsotop.Energy = isotopList[ii].Energy
                fndIsotop.Name = isotopList[ii].Name
                fndIsotop.Activity = isotopList[ii].Activity
                fndIsotop.Channel = isotopList[ii].Channel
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
        isotopList[idxIst++] = IsotopsCls(26, "Am-241", 0, 0)                           // 0
        isotopList[idxIst++] = IsotopsCls(30, "I-131", 0, 0)                            // 1
        isotopList[idxIst++] = IsotopsCls(32, "Cs-137, Ba-137", 0, 0)                   // 2
        isotopList[idxIst++] = IsotopsCls(35, "I-125", 0, 0)                            // 3
        isotopList[idxIst++] = IsotopsCls(55, "Lu-176", 0, 0)                           // 4
        isotopList[idxIst++] = IsotopsCls(59, "Am-241", 0, 0)                           // 5
        isotopList[idxIst++] = IsotopsCls(75, "Pa-234m, U-238", 0, 0)                   // 6
        isotopList[idxIst++] = IsotopsCls(81, "Xe-133", 0, 0)                           // 7
        isotopList[idxIst++] = IsotopsCls(141, "Tc-99", 0, 0)                           // 8
        isotopList[idxIst++] = IsotopsCls(160, "I-123", 0, 0)                           // 9
        isotopList[idxIst++] = IsotopsCls(171, "In-111", 0, 0)                          // 10
        isotopList[idxIst++] = IsotopsCls(186, "Ra-226, Bi-214, Pb-214", 0, 0)          // 11
        isotopList[idxIst++] = IsotopsCls(190, "U-235, U-238, Pa-234m", 0, 0)           // 12
        isotopList[idxIst++] = IsotopsCls(202, "Lu-176", 0, 0)                          // 13
        isotopList[idxIst++] = IsotopsCls(208, "Lu-177", 0, 0)                          // 14
        isotopList[idxIst++] = IsotopsCls(238, "Th-232, Ac-228, Tl-208", 0, 0)          // 15
        isotopList[idxIst++] = IsotopsCls(242, "Ra-226, Pb-214, Bi-214", 0, 0)          // 16
        isotopList[idxIst++] = IsotopsCls(245, "In-111", 0, 0)                          // 17
        isotopList[idxIst++] = IsotopsCls(295, "Ra-226, Pb-214, Bi-214", 0, 0)          // 18
        isotopList[idxIst++] = IsotopsCls(296, "Ir-192", 0, 0)                          // 19
        isotopList[idxIst++] = IsotopsCls(307, "Lu-176", 0, 0)                          // 20
        isotopList[idxIst++] = IsotopsCls(308, "Ir-192", 0, 0)                          // 21
        isotopList[idxIst++] = IsotopsCls(317, "Ir-192", 0, 0)                          // 22
        isotopList[idxIst++] = IsotopsCls(338, "Pb-212, Th-232, Ac-228, Tl-208", 0, 0)  // 23
        isotopList[idxIst++] = IsotopsCls(351, "Ra-226, Pb-214, Bi-214", 0, 0)          // 24
        isotopList[idxIst++] = IsotopsCls(364, "I-131", 0, 0)                           // 25
        isotopList[idxIst++] = IsotopsCls(392, "In-113m", 0, 0)                         // 26
        isotopList[idxIst++] = IsotopsCls(412, "Au-198", 0, 0)                          // 27
        isotopList[idxIst++] = IsotopsCls(468, "Ir-192", 0, 0)                          // 28
        isotopList[idxIst++] = IsotopsCls(511, "Annihilation", 0, 0)                    // 29
        isotopList[idxIst++] = IsotopsCls(538, "Pb-212,Th-232,Ac-228", 0, 0)            // 30
        isotopList[idxIst++] = IsotopsCls(583, "Tl-208, Th-232, Ac-228", 0, 0)          // 31
        isotopList[idxIst++] = IsotopsCls(609, "Ra-226, Pb-214, Bi-214", 0, 0)          // 32
        isotopList[idxIst++] = IsotopsCls(662, "Ba-137, Cs-137", 1683, 0)               // 33
        isotopList[idxIst++] = IsotopsCls(750, "U-238, U-235, Pa-234m", 0, 0)           // 34
        isotopList[idxIst++] = IsotopsCls(911, "Th-232, Pb-212, Ac-228, Tl-208", 0, 0)  // 35
        isotopList[idxIst++] = IsotopsCls(920, "Tl-20", 0, 0)                           // 36
        isotopList[idxIst++] = IsotopsCls(1001, "U-238, U-235, Pa-234m", 0, 0)          // 37
        isotopList[idxIst++] = IsotopsCls(1120, "Ra-226, Pb-214, Bi-214", 0, 0)         // 38
        isotopList[idxIst++] = IsotopsCls(1173, "Co-60", 0, 0)                          // 39
        isotopList[idxIst++] = IsotopsCls(1332, "Co-60", 0, 0)                          // 40
        isotopList[idxIst++] = IsotopsCls(1460, "K-40", 0, 0)                           // 41
        isotopList[idxIst++] = IsotopsCls(1588, "Th-232, Ac-228", 0, 0)                 // 42
        isotopList[idxIst++] = IsotopsCls(1600, "Th-232, Pb-212, Ac-228, Tl-208", 0, 0) // 43
        isotopList[idxIst++] = IsotopsCls(1760, "Ra-226, Pb-214, Bi-214", 0, 0)         // 44
        isotopList[idxIst++] = IsotopsCls(2200, "Ra-226, Pb-214, Bi-214", 0, 0)         // 45
        isotopList[idxIst++] = IsotopsCls(2614, "Th-232, Pb-212, Ac-228, Tl-208", 0, 0) // 46

        /* Пересчитать канал для изотопов с активностью */
        for (ii in 0 until isotopSize) {
            if (isotopList[ii].Activity != 0) {         // Активность не нулевая, требуется получить номер канала для правильного выделения пика
                if ((GO.propCoef4096A != 0.0f) || (GO.propCoef4096B != 0.0f) || (GO.propCoef4096C != 0f)) {
                    isotopList[ii].Channel = GO.enrgCalc.energyToChannel(isotopList[ii].Energy.toFloat(), GO.spectrResolution)
                }
            }
        }
    }

    /*
    *   Чтение параметров прибора в закладку Setup
    */
    /**
     * Переносит значения, пришедшие из прибора (`HW*`-поля), в локальные `prop*`-поля.
     *
     * `HW*`-поля копируются в [MainActivity.applyFrameToState] из каждого `HardwareConfig`.
     * Этот метод вызывается когда пользователь хочет «подтянуть» текущую конфигурацию
     * прибора в UI настройки — например при нажатии Read в Settings или после выбора
     * нового MAC с включённым switch «Загружать настройки с BluZ».
     *
     * После вызова рекомендуется [writeConfigParameters] (сохранить в SharedPreferences)
     * и `reloadConfigParameters()` (обновить UI настроек).
     */
    fun readConfigFormDevice() {
        if (GO.HWpropLedKvant) {
            if (HWpropLed10) {
               GO.propLedKvant = 2
            } else {
               GO.propLedKvant = 1
            }
        } else {
            GO.propLedKvant = 0
        }
        //Log.d("BluZ-BT","LedKvant: ${GO.HWpropLedKvant}")
        if (GO.HWpropSoundKvant) {
            if (GO.HWpropClick10) {
                GO.propSoundKvant = 2
            } else {
                GO.propSoundKvant = 1
            }
        } else {
            GO.propSoundKvant = 0
        }
        /*
        GO.propCoef1024A = GO.HWCoef1024A
        GO.propCoef1024B = GO.HWCoef1024B
        GO.propCoef1024C = GO.HWCoef1024C
        GO.propCoef2048A = GO.HWCoef2048A
        GO.propCoef2048B = GO.HWCoef2048B
        GO.propCoef2048C = GO.HWCoef2048C
         */
        GO.propCoef4096A = GO.HWCoef4096A
        GO.propCoef4096B = GO.HWCoef4096B
        GO.propCoef4096C = GO.HWCoef4096C
        GO.propCoef4096D = GO.HWCoef4096D
        GO.propCoef4096E = GO.HWCoef4096E

        GO.propLevel1 = GO.HWpropLevel1
        GO.propLevel2 = GO.HWpropLevel2
        GO.propLevel3 = GO.HWpropLevel3

        GO.propSoundLevel1 = GO.HWpropSoundLevel1
        GO.propSoundLevel2 = GO.HWpropSoundLevel2
        GO.propSoundLevel3 = GO.HWpropSoundLevel3

        GO.propVibroLevel1 = GO.HWpropVibroLevel1
        GO.propVibroLevel2 = GO.HWpropVibroLevel2
        GO.propVibroLevel3 = GO.HWpropVibroLevel3

        GO.propCPS2UR = GO.HWpropCPS2UR
        GO.propCPSLevel1 = GO.propLevel1 * GO.propCPS2UR
        GO.propCPSLevel2 = GO.propLevel2 * GO.propCPS2UR
        GO.propCPSLevel3 = GO.propLevel3 * GO.propCPS2UR
        GO.propHVoltage = GO.HWpropHVoltage
        GO.propHVTempCoef = GO.HWpropHVTempCoef
        GO.propComparator = GO.HWpropComparator
        GO.propAutoStartSpectrometr = GO.HWpropAutoStartSpectrometr
        GO.aqureValue = GO.HWAqureValue.toInt()
        /* Время выборки АЦП */
        if (GO.HWSampleTime > 7u) {
            GO.sampleTime = 0
        } else {
            GO.sampleTime = GO.HWSampleTime.toInt()
        }
        /* Текущее разрешение спектрометра */
        GO.spectrResolution = GO.HWspectrResolution
    }
    /*
    *   Запись всех параметров в конфигурационный файл
    */
    /**
     * Сохраняет все `prop*`-поля в SharedPreferences `device.properties` через
     * [propControl] ([GO.PP]).
     *
     * Полный список ключей в верхней части файла ([propCfg*] константы).
     *
     * Вызывается из обработчика Save в Settings и из [applySelectedMac][SettingsFragment]
     * после автозагрузки конфигурации с прибора.
     */
    fun writeConfigParameters() {
        /* Сохраняем MAC адрес если корректный формат */
        val norm = GO.textMACADR.text.toString().trim()
        val macRegex = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        if (norm.matches(macRegex) && norm.split(":").all { it.toInt(16) in 0..255 }) {
            GO.LEMAC = GO.textMACADR.text.toString().uppercase()
        } else {
            Toast.makeText(GO.mainContext, "MAC: $norm incorrect", Toast.LENGTH_SHORT).show()
        }
        //Log.d("BluZ-BT", "Reject chann: " + GO.rejectChann )
        GO.PP.setPropInt(propCfgRejectCann, GO.rejectChann)                    // Сохраним количество не отображаемых каналов
        GO.PP.setPropStr(propCfgADDRESS, GO.LEMAC)                             // Сохраним MAC адрес устройства
        GO.PP.setPropInt(propCfgColorSpecterLin, GO.ColorLin)                  // Сохраним цвет линейного графика
        GO.PP.setPropInt(propCfgColorSpecterLog, GO.ColorLog)                  // Сохраним цвет логарифмического графика
        GO.PP.setPropInt(propCfgColorSpecterFone, GO.ColorFone)                // Сохраним цвет графика фона
        GO.PP.setPropInt(propCfgColorSpecterFoneLg, GO.ColorFoneLg)            // Сохраним цвет логарифмического графика фона
        GO.PP.setPropInt(propCfgColorSpecterLinGisto, GO.ColorLinGisto)        // Сохраним цвет линейного графика гистограммы
        GO.PP.setPropInt(propCfgColorSpecterLogGisto, GO.ColorLogGisto)        // Сохраним цвет логарифмического графика  гистограммы
        GO.PP.setPropInt(propCfgColorSpecterFoneGisto, GO.ColorFoneGisto)      // Сохраним цвет графика фона гистограммы
        GO.PP.setPropInt(propCfgColorSpecterFoneLgGisto, GO.ColorFoneLgGisto)  // Сохраним цвет логарифмического графика фона гистограммы
        GO.PP.setPropInt(propCfgColorDozimeter, GO.ColorDosimeter)             // Сохраним цвет дозиметра
        GO.PP.setPropInt(propCfgColorDozimeterSMA, GO.ColorDosimeterSMA)       // Сохраним цвет дозиметра
        GO.PP.setPropInt(propCfgSaveSpecterType, GO.saveSpecterType)
        GO.PP.setPropInt(propCfgResolution, GO.spectrResolution)
        GO.PP.setPropInt(propCfgComparator, GO.propComparator.toInt())     // Уровень Компаратора
        GO.PP.setPropInt(propCfgHV, GO.propHVoltage.toInt())               // Уровень высокого напряжения
        GO.PP.setPropInt(propCfgHVTempCoef, GO.propHVTempCoef)             // Температурная коррекция высокого напряжения
        GO.PP.setPropInt(propCfgSMAWindow, GO.windowSMA)
        //GO.PP.setPropFloat(propCfgCoef1024A, GO.propCoef1024A)             // A - полинома пересчета канала в энергию
        //GO.PP.setPropFloat(propCfgCoef1024B, GO.propCoef1024B)             // B - полинома пересчета канала в энергию
        //GO.PP.setPropFloat(propCfgCoef1024C, GO.propCoef1024C)             // C - полинома пересчета канала в энергию
        //GO.PP.setPropFloat(propCfgCoef2048A, GO.propCoef2048A)             // A - полинома пересчета канала в энергию
        //GO.PP.setPropFloat(propCfgCoef2048B, GO.propCoef2048B)             // B - полинома пересчета канала в энергию
        //GO.PP.setPropFloat(propCfgCoef2048C, GO.propCoef2048C)             // C - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCoef4096A, GO.propCoef4096A)             // A - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCoef4096B, GO.propCoef4096B)             // B - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCoef4096C, GO.propCoef4096C)             // C - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCoef4096D, GO.propCoef4096D)             // D - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCoef4096E, GO.propCoef4096E)             // E - полинома пересчета канала в энергию
        GO.PP.setPropFloat(propCfgCPS2UR, GO.propCPS2UR)                   // Коэффициент пересчета cps в uRh
        GO.PP.setPropBoolean(propCfgVibroLevel1, GO.propVibroLevel1)       // Вибро первого порога
        GO.PP.setPropBoolean(propCfgVibroLevel2, GO.propVibroLevel2)       // Вибро второго порога
        GO.PP.setPropBoolean(propCfgVibroLevel3, GO.propVibroLevel3)       // Вибро третьего порога
        GO.PP.setPropBoolean(propCfgSoundLevel1, GO.propSoundLevel1)       // Звук первого порога
        GO.PP.setPropBoolean(propCfgSoundLevel2, GO.propSoundLevel2)       // Звук второго порога
        GO.PP.setPropBoolean(propCfgSoundLevel3, GO.propSoundLevel3)       // Звук третьего порога
        GO.PP.setPropInt(propCfgLevel1, GO.propLevel1)                     // Значение первого порога
        GO.PP.setPropInt(propCfgLevel2, GO.propLevel2)                     // Значение второго порога
        GO.PP.setPropInt(propCfgLevel3, GO.propLevel3)                     // Значение третьего порога
        GO.PP.setPropBoolean(propCfgStartSpectrometr, GO.propAutoStartSpectrometr)
        GO.PP.setPropInt(propCfgLedKvant, GO.propLedKvant)
        GO.PP.setPropInt(propCfgSoundKvant, GO.propSoundKvant)
        GO.PP.setPropInt(propCfgSpectrGraphType, GO.specterGraphType)
        GO.PP.setPropInt(propAquracy, GO.aqureValue)                        // Точность усреднения для дозиметра, количество импульсов.
        GO.PP.setPropBoolean(propFullScrn, GO.fullScrn)                     // Полноэкранный режим
        GO.PP.setPropInt(propSaveTrackType, GO.saveTrackType)               // Формат для сохранения трека
        GO.PP.setPropInt(propSampleTime, GO.sampleTime)                     // Время выборки АЦП
        GO.PP.setPropInt(propLogLevel, GO.appLogLevel)                      // Включает запись логов приложения
        GO.PP.setPropFloat(propXZoom, GO.xZoom)                             // Масштабирование по Y
        GO.PP.setPropInt(propPaddingLeft, GO.paddingLeft)                   // Отступ слева
        GO.PP.setPropInt(propPaddingRight, GO.paddingRight)                 // Отступ справа
        GO.PP.setPropInt(propUnits, GO.unitsMess)                           // Единици измеения uR/h, uSv/h
        GO.PP.setPropBoolean(propAutoLoadDeviceCfg, GO.autoLoadDeviceCfg)   // Автозагрузка настроек с прибора при выборе MAC
        GO.PP.setPropBoolean(propShowBatteryPercent, GO.showBatteryPercent) // Показывать заряд АКБ в процентах вместо вольт
        GO.PP.setPropFloat(propHvSensitivity, GO.hvSensitivity)             // Чувствительность ВВ → масштаб спектра (для авто-калибровки)
        GO.PP.setPropInt(propCompNoiseLevel, GO.compNoiseLevel)             // Последний рабочий компаратор (для авто-калибровки)
        GO.PP.setPropInt(propDetector, GO.currentDetector.toInt())          // Детектор для энергокомпенсации
    }

    /*
    *   Чтение всех параметров из конфигурационного файла
    */
    /**
     * Загружает все `prop*`-поля из SharedPreferences `device.properties` в память.
     *
     * Вызывается в [MainActivity.onCreate] при старте приложения. После этого `prop*`
     * отражают сохранённое состояние; до получения первого фрейма от прибора `HW*` пустые.
     */
    fun readConfigParameters() {
        GO.LEMAC = GO.PP.getPropStr(propCfgADDRESS)
        /* Цвета для дозиметра */
        GO.ColorDosimeter = GO.PP.getPropInt(propCfgColorDozimeter)
        if (GO.ColorDosimeter == 0) {
            GO.ColorDosimeter = mainContext.resources.getColor(R.color.ColorDosimeter, GO.mainContext.theme)
        }
        GO.ColorDosimeterSMA = GO.PP.getPropInt(propCfgColorDozimeterSMA)
        if (GO.ColorDosimeterSMA == 0) {
            GO.ColorDosimeterSMA = mainContext.resources.getColor(R.color.ColorDosimeterSMA, GO.mainContext.theme)
        }

        /* Цвета для линейного графика */
        GO.ColorLin = GO.PP.getPropInt(propCfgColorSpecterLin)
        GO.ColorLog = GO.PP.getPropInt(propCfgColorSpecterLog)
        GO.ColorFone = GO.PP.getPropInt(propCfgColorSpecterFone)
        GO.ColorFoneLg = GO.PP.getPropInt(propCfgColorSpecterFoneLg)
        /* Цвета для гистограммы */
        GO.ColorLinGisto = GO.PP.getPropInt(propCfgColorSpecterLinGisto)
        GO.ColorLogGisto = GO.PP.getPropInt(propCfgColorSpecterLogGisto)
        GO.ColorFoneGisto = GO.PP.getPropInt(propCfgColorSpecterFoneGisto)
        GO.ColorFoneLgGisto = GO.PP.getPropInt(propCfgColorSpecterFoneLgGisto)

        /* Тип графика спектра: линейный, гистограмма */
        GO.specterGraphType = GO.PP.getPropInt(propCfgSpectrGraphType)
        GO.rejectChann = GO.PP.getPropInt(propCfgRejectCann)
        //Log.d("BluZ-BT", "Reject chann: " +GO.rejectCann )
        if (! bluetoothRunning) {
            bluetoothRunning = true
            GO.BTT = BluetoothInterface()
        }
        /*
        *       Параметры прибора
        */
        GO.propSoundKvant = GO.PP.getPropInt(propCfgSoundKvant)
        GO.propLedKvant = GO.PP.getPropInt(propCfgLedKvant)
        GO.propAutoStartSpectrometr = GO.PP.getPropBoolean(propCfgStartSpectrometr)
        GO.propSoundLevel1 = GO.PP.getPropBoolean(propCfgSoundLevel1)
        GO.propSoundLevel2 = GO.PP.getPropBoolean(propCfgSoundLevel2)
        GO.propSoundLevel3 = GO.PP.getPropBoolean(propCfgSoundLevel3)
        GO.propVibroLevel1 = GO.PP.getPropBoolean(propCfgVibroLevel1)
        GO.propVibroLevel2 = GO.PP.getPropBoolean(propCfgVibroLevel2)
        GO.propVibroLevel3 = GO.PP.getPropBoolean(propCfgVibroLevel3)
        GO.propLevel1 = GO.PP.getPropInt(propCfgLevel1)
        GO.propLevel2 = GO.PP.getPropInt(propCfgLevel2)
        GO.propLevel3 = GO.PP.getPropInt(propCfgLevel3)
        //GO.propCoef1024A = GO.PP.getPropFloat(propCfgCoef1024A)
        //GO.propCoef1024B = GO.PP.getPropFloat(propCfgCoef1024B)
        //GO.propCoef1024C = GO.PP.getPropFloat(propCfgCoef1024C)
        //GO.propCoef2048A = GO.PP.getPropFloat(propCfgCoef2048A)
        //GO.propCoef2048B = GO.PP.getPropFloat(propCfgCoef2048B)
        //GO.propCoef2048C = GO.PP.getPropFloat(propCfgCoef2048C)
        GO.propCoef4096A = GO.PP.getPropFloat(propCfgCoef4096A)
        GO.propCoef4096B = GO.PP.getPropFloat(propCfgCoef4096B)
        GO.propCoef4096C = GO.PP.getPropFloat(propCfgCoef4096C)
        GO.propCoef4096D = GO.PP.getPropFloat(propCfgCoef4096D)
        GO.propCoef4096E = GO.PP.getPropFloat(propCfgCoef4096E)
        GO.propCPS2UR = GO.PP.getPropFloat(propCfgCPS2UR)
        GO.propHVoltage = GO.PP.getPropInt(propCfgHV).toUShort()
        GO.propHVTempCoef = GO.PP.getPropInt(propCfgHVTempCoef)
        GO.propComparator = GO.PP.getPropInt(propCfgComparator).toUShort()
        GO.spectrResolution = GO.PP.getPropInt(propCfgResolution)
        GO.windowSMA = GO.PP.getPropInt(propCfgSMAWindow)
        if (GO.windowSMA < 3) {
            GO.windowSMA = 3
        }

        /*
        *   Формат для сохранения спектра
        *   0 - BqMon
        *   1 - CSV
        */
        GO.saveSpecterType = GO.PP.getPropInt(propCfgSaveSpecterType)
        GO.aqureValue = GO.PP.getPropInt(propAquracy)
        GO.sampleTime = GO.PP.getPropInt(propSampleTime)
        if (GO.sampleTime < 0 || GO.sampleTime > 7) {
            GO.sampleTime = 0
        }
        GO.fullScrn = GO.PP.getPropBoolean(propFullScrn)
        GO.saveTrackType = GO.PP.getPropInt(propSaveTrackType)
        GO.appLogLevel = GO.PP.getPropInt(propLogLevel)
        GO.paddingLeft = GO.PP.getPropInt(propPaddingLeft)
        GO.paddingRight = GO.PP.getPropInt(propPaddingRight)
        GO.xZoom = GO.PP.getPropFloat(propXZoom)
        if (GO.xZoom <= 0.0f) {
            GO.xZoom = 1.0f
        }
        GO.xZoomHistory = GO.xZoom
        GO.unitsMess = GO.PP.getPropInt(propUnits)
        GO.autoLoadDeviceCfg = GO.PP.getPropBoolean(propAutoLoadDeviceCfg)
        GO.showBatteryPercent = GO.PP.getPropBoolean(propShowBatteryPercent)
        GO.hvSensitivity = GO.PP.getPropFloat(propHvSensitivity)
        GO.compNoiseLevel = GO.PP.getPropInt(propCompNoiseLevel)
        GO.currentDetector = GO.PP.getPropInt(propDetector).toLong()
    }

    /**
     * Преобразует напряжение Li-ion (LiCoO2 / LiPo) в проценты заряда по
     * табличной кусочно-линейной аппроксимации разрядной кривой.
     *
     * Между узлами — линейная интерполяция. Ниже последнего узла = 0%, выше первого = 100%.
     * Точность ~±5% — реальная кривая зависит от тока разряда, температуры и износа аккумулятора.
     * Этого достаточно для UI-индикатора; полином или формула SOC с гистерезисом избыточны.
     *
     * @return целое 0..100.
     */
    public fun batteryPercent(voltage: Float): Int {
        // Таблица «напряжение → процент», от высокого к низкому. Стандарт для LiCoO2/LiPo (cut-off 2.9 В).
        val table: List<Pair<Float, Int>> = listOf(
            4.20f to 100,
            4.10f to  90,
            4.00f to  80,
            3.90f to  70,
            3.80f to  50,
            3.70f to  30,
            3.60f to  15,
            3.50f to  10,
            3.30f to   5,
            3.00f to   1,
            2.90f to   0,
        )
        if (voltage >= table.first().first) return 100
        if (voltage <= table.last().first) return 0
        for (i in 0 until table.size - 1) {
            val (vHi, pHi) = table[i]
            val (vLo, pLo) = table[i + 1]
            if (voltage in vLo..vHi) {
                val ratio = (voltage - vLo) / (vHi - vLo)
                return (pLo + ratio * (pHi - pLo)).toInt().coerceIn(0, 100)
            }
        }
        return 0
    }

    /**
     * Возвращает текст для отображения заряда АКБ в StatusStrip.
     * Учитывает флаг [showBatteryPercent]: если выключен — «X.XXV», если включён — «XX%».
     */
    public fun formatBattery(voltage: Float): String =
        if (GO.showBatteryPercent) "${batteryPercent(voltage)}%" else "%.2fV".format(voltage)

    /* Запуск таймера для автоматического подключения */
    /**
     * Запускает [tmFull] ([intervalTimer]) — авто-реконнект таймер. Каждые 10 секунд
     * проверяет [BluetoothInterface.connected]; если false → `destroyDevice + initLeDevice`.
     *
     * Вызывается в [MainActivity.onCreate] после получения всех разрешений и проверок.
     * Защита от дубля через флаг [bluetoothRunning].
     */
    fun startBluetoothTimer() {
        if (GO.oneShotBLETimer) {
            return
        }
        GO.drawLOG.appendAppLogs("Start BLE timer.", 4)
        GO.oneShotBLETimer = true
        GO.needTerminate = false
        Log.d("BluZ-BT", "mac addr: " + GO.LEMAC + " Resolution: " + GO.spectrResolution.toString())

        if (GO.LEMAC.length == 17 &&  GO.LEMAC[0] != 'X') { // MAC адрес настроен, продолжаем работу.
            Log.d("BluZ-BT", "Start timer")
            GO.tmFull.startTimer();
        } else {                                            // MAC адрес не настроен, переходим к настройкам
            GO.drawLOG.appendAppLogs("MAC address not set.", 0)
            //GO.viewPager.setCurrentItem(0, false)
            //GO.viewPager.setCurrentItem(4, false)
            Toast.makeText(GO.mainContext, "MAC address not set.\nScan your device.", Toast.LENGTH_LONG ).show()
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
