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

    public var unitsMess: Int = 0
    public lateinit var PP: propControl

    // Phase C Spectrum hero — set by SpectrumFragment, nullable

    // Phase D History hero — nullable

    // Phase D2 Dose hero — nullable
    //private var saveStat1: String = ""
    //private var saveStat2: String = ""
    //private var saveStat3: String = ""
    public var overloadFlag: Boolean = false            // Флаг перегрузки

    /* GPS */
    public var map: Map? = null
    //public var placemark: PlacemarkMapObject? = null
    public var currentTrck: Long = 0L
    public var trackIsRecordeed: Boolean = false
    public var saveTrackType: Int = 0

    /*
    *   Элементы управления закладки Setup
    */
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

    /*
    *   Чтение всех параметров из конфигурационного файла
    */
    /**
     * Загружает прикладные настройки (MAC, формат сохранения, единицы и т.д.) из `device.properties`.
     *
     * Вызывается в [MainActivity.onCreate] при старте приложения.
     */
    fun readConfigParameters() {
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
}
