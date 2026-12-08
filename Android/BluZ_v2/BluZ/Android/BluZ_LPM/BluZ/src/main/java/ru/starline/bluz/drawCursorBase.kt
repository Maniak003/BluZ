package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import kotlin.math.ln
import kotlin.math.round

data class HistoryCursorIsotope(
    val energy: Int,
    val name: String,
    val activity: Int,
)

/**
 * Общая часть overlay-курсоров поверх спектра ([drawCursor]) и истории ([drawHistoryCursor]).
 * Рисует вертикальную линию, кружок на пересечении с логарифмическим графиком, подпись
 * «keV/channel» и информацию об изотопе (если задана калибровка), включая расчёт активности.
 *
 * **Отдельный bitmap** [cursorBitmap] над bitmap рендерера — позволяет стирать курсор без
 * перерисовки спектра. Стирание — `PorterDuff.Mode.CLEAR` в [hideCursor].
 *
 * Наследник задаёт источник данных и геометрию графика: [data], [xSize], [koefLog], [koefLin],
 * [channelOffset].
 */
abstract class drawCursorBase(
    private val cursorColorProvider: () -> Int,
    private val isotopeLookup: (Int) -> HistoryCursorIsotope,
    private val resolutionWindowProvider: () -> Int,
) {
    public var oldX: Float = 0.0f
    public var oldY: Float = 0.0f
    public var curChan: Int = 0
    public lateinit var cursorView: ImageView
    public var isotopeInfoView: TextView? = null
    /** Показанный снапшот и калибровка активного конфига; ставятся фрагментом из state. */
    public var snapshot: SpectrumSnapshot? = null
    public var calibration: EnergyCalibration = EnergyCalibration()
    private var HSize: Int = 0
    private var VSize: Int = 0
    private lateinit var cursorBitmap: Bitmap
    private lateinit var cursorCanvas: Canvas
    public var drawCursorInit: Boolean = false
    private var Ylog: Float = 0.0f
    /** Позиции подписей счётчика и энергии; сдвигаются вверх, если у низа графика не помещаются. */
    private var countsY: Float = 0.0f
    private var energyY: Float = 0.0f
    private var tmpCounts: Int = 0
    private var tmpEnergy: Int = 0
    private var tmpChann: Int = 0

    /** Сглаженные данные, по которым рисуется график. */
    protected abstract val data: DoubleArray
    /** Ширина одного канала в пикселях. */
    protected abstract val xSize: Double
    protected abstract val koefLog: Double
    protected abstract val koefLin: Double
    /** Номер канала, соответствующий x = 0 (для прокрутки истории). */
    protected open val channelOffset: Double get() = 0.0

    /** Создаёт или пересоздаёт bitmap для текущих размеров курсора.
     *  При успешной инициализации сбрасывает [oldX] / [oldY] — иначе `hideCursor` в новой
     *  ориентации стирал бы пиксели по координатам прошлой. */
    public fun init(forceRecreate: Boolean = false) {
        if (!this::cursorView.isInitialized) {
            Log.e("BluZ-BT", "cursorView not init.")
            return
        }
        // Пересоздаём bitmap при первом запуске или после изменения размеров view.
        // Иначе bitmap остаётся со старыми HSize/VSize, и курсор рисуется не на той позиции,
        // потому что новый cursorView имеет другие размеры.
        if (forceRecreate || !this::cursorBitmap.isInitialized || cursorView.width != HSize || cursorView.height != VSize) {
            HSize = cursorView.width
            VSize = cursorView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "Cursor HSize: $HSize, VSize: $VSize")
            } else {
                cursorBitmap = createBitmap(HSize, VSize)
                cursorCanvas = Canvas(cursorBitmap)
                drawCursorInit = true
                // Сбросим сохранённую позицию старого курсора, иначе hideCursor попытается
                // стереть пиксели по координатам прошлой ориентации экрана.
                oldX = 0.0f
                oldY = 0.0f
                cursorView.setImageBitmap(cursorBitmap)
            }
        }
    }

    /** Стирает старый курсор (вертикаль + круг + подписи) с canvas через
     *  `PorterDuff.Mode.CLEAR`. Использует сохранённые [oldX] / `Ylog` от предыдущего показа. */
    private fun hideCursor() {
        if (drawCursorInit) {
            val hCursor = Paint()
            hCursor.setXfermode(PorterDuffXfermode(PorterDuff.Mode.CLEAR))
            hCursor.textSize = 20.0f
            hCursor.isFilterBitmap = false
            hCursor.isAntiAlias = false
            hCursor.isDither = false
            cursorCanvas.drawLine(oldX, 0.0f, oldX, VSize.toFloat(), hCursor)
            hCursor.style = Paint.Style.STROKE
            cursorCanvas.drawCircle(oldX, Ylog, 10.0f, hCursor)
            hCursor.style = Paint.Style.FILL
            cursorCanvas.drawText(tmpCounts.toString(), oldX + 10, countsY, hCursor) //Erase counts text
            cursorCanvas.save()
            cursorCanvas.rotate(90f, oldX + 3, energyY)
            cursorCanvas.drawText(energyLabel(), oldX + 3, energyY, hCursor)
            cursorCanvas.restore()
        }
    }

    private fun energyLabel(): String =
        if (!calibration.isCalibrated) tmpEnergy.toString() else tmpEnergy.toString() + "keV/" + tmpChann.toString()

    /**
     * Перерисовывает курсор в новой позиции (x, y) — горизонтальная координата `x`
     * на экране, вертикальная `y` ведёт к канал-логарифм линии.
     *
     *  1. Стирает старый ([hideCursor])
     *  2. Рисует вертикаль от Y=0 до Y=[VSize]
     *  3. Вычисляет номер канала из координаты и [channelOffset]
     *  4. По полиному channelToEnergy (chan: Int) энергия в кэВ (если калибровка задана)
     *  5. Рисует кружок на пересечении с логарифмическим графиком + подписи
     *  6. Ищет изотоп через `isotopeLookup` → подсказка в [isotopeInfoView]
     *
     * @param x Координата X в пикселях относительно [cursorView].
     * @param y Координата Y. Не используется напрямую — y определяется значением спектра.
     */
    public fun showCorsor(x: Float, y: Float) {
        if (!drawCursorInit) {
            init()
            return
        }
        val channels = snapshot?.channels ?: 1024
        val aCursor = Paint()
        aCursor.color = cursorColorProvider()
        aCursor.textSize = 20.0f
        aCursor.isFilterBitmap = false
        aCursor.isAntiAlias = false
        aCursor.isDither = false
        hideCursor()
        /* Вертикальный курсор — до низа canvas, т.е. до VSize, а не HSize */
        cursorCanvas.drawLine(x, 0.0f, x, VSize.toFloat(), aCursor)

        /* Указатель горизонтального положения */
        curChan = (x / xSize + channelOffset).toInt().coerceIn(0, 4095)
        tmpChann = curChan
        /* Пересчет канала в энергию */
        tmpEnergy = if (!calibration.isCalibrated) curChan else calibration.channelToEnergy(curChan, channels).toInt()
        val value = data[curChan]
        tmpCounts = value.toInt()
        Ylog = when (value) {
            0.0 -> VSize.toFloat()
            1.0 -> (VSize - koefLin).toFloat()    // Курсор по линейному графику при 0 значения логарифмического.
            else -> (VSize - ln(value) * koefLog).toFloat()
        }
        aCursor.style = Paint.Style.STROKE
        cursorCanvas.drawCircle(x, Ylog, 10.0f, aCursor)
        aCursor.style = Paint.Style.FILL
        countsY = Ylog + 4
        energyY = Ylog + 10
        // Подпись энергии идёт вниз от energyY; у низа графика (малые отсчёты) сдвигаем её
        // вверх, чтобы она не обрезалась, а счётчик ставим над ней.
        val energyBottom = energyY + aCursor.measureText(energyLabel())
        if (energyBottom > VSize) {
            energyY -= energyBottom - VSize
            countsY = energyY - 4
        }
        cursorCanvas.drawText(tmpCounts.toString(), x + 10, countsY, aCursor) // Counts
        cursorCanvas.withRotation(90f, x + 3, energyY) {
            drawText(energyLabel(), x + 3, energyY, aCursor) // Energy
        }

        oldX = x
        oldY = y
        cursorView.setImageBitmap(cursorBitmap)

        showIsotopeInfo(channels)
    }

    /** Вывод данных из справочника изотопов; имеет смысл только при наличии калибровки. */
    private fun showIsotopeInfo(channels: Int) {
        val view = isotopeInfoView ?: return
        if (!calibration.isCalibrated) {
            view.visibility = View.INVISIBLE
            return
        }
        val isotope = isotopeLookup(tmpEnergy)
        if (isotope.energy == 0) {   // Изотоп в справочнике не найден
            view.visibility = View.INVISIBLE
            view.text = ""
            return
        }
        view.visibility = View.VISIBLE
        val activity = isotopeActivity(isotope, channels)
        val context = cursorView.context
        view.text = if (activity == null) {
            context.getString(R.string.isotope_info, isotope.name, isotope.energy.toString())
        } else {
            context.getString(R.string.isotope_info_activity, isotope.name, isotope.energy.toString(), round(activity).toString())
        }
    }

    /**
     * Активность по площади пика минус фон по краям окна шириной `resolutionWindow`.
     * Фон: `(Y[low] + Y[high]) / 2 * (2 * resolutionWindow)`.
     * Возвращает `null`, если нет данных, время набора равно 0, окно [low..high] не лежит
     * целиком внутри спектра или в справочнике не указана чувствительность (Activity > 0).
     */
    private fun isotopeActivity(isotope: HistoryCursorIsotope, channels: Int): Float? {
        val counts = snapshot?.counts ?: return null
        val time = snapshot?.acquisitionTimeSeconds ?: 0u
        val resolutionWindow = resolutionWindowProvider()
        val isotopeChannel = calibration.energyToChannel(isotope.energy.toFloat(), channels)
        val low = isotopeChannel - resolutionWindow
        val high = isotopeChannel + resolutionWindow
        if (isotope.activity == 0 || time == 0u || low < 0 || high >= counts.size) return null

        val cntFon = resolutionWindow * (counts[low].toInt() + counts[high].toInt())
        var cntPulse = 0
        for (ixCh in low..high) {
            cntPulse += counts[ixCh].toInt()
        }
        cntPulse -= cntFon
        // Отрицательное значение возможно из-за неправильного расчёта фона.
        return (isotope.activity.toFloat() * cntPulse / time.toFloat()).coerceAtLeast(0.0f)
    }
}
