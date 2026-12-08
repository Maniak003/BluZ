package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
import java.lang.Math.log
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap

/**
 * Created by ed on 17,февраль,2025
 */
/**
 * Отрисовка гистограммы дозиметра — 512 значений (CPS за последние 512 секунд).
 *
 * Получает данные в [DeviceFrame.dosimeterData] на каждом BLE-фрейме. Текущее значение
 * слева — самое старое, справа — самое свежее. Содержит SMA-сглаживание (окно 20)
 * вторичным графиком.
 *
 * `init()` / `redrawDozimeter()` / `clearDozimeter()` — стандартный паттерн draw-классов
 * (см. [drawSpecter] для подробностей).
 */
class drawDozimeter {
    public var dozHSize: Int = 0
    public var dozVSize: Int = 0
    public lateinit var textMax: TextView
    public lateinit var textMin: TextView
    private val dozimeterSize = 512
    private lateinit var dozBitmap: Bitmap
    private lateinit var dozCanvas: Canvas
    public var dozimeterData: DoubleArray = DoubleArray(dozimeterSize)
    public var dozimeterSMA: DoubleArray = DoubleArray(dozimeterSize)
    public lateinit var dozView : ImageView
    public var dozxSize: Double = 4.0
    var graphColors: GraphColors = GraphColors()
    val isInitialized: Boolean
        get() = this::dozBitmap.isInitialized

    /** Копирует сэмплы; рисует вызывающий фрагмент. @return true, если данные изменились. */
    fun updateDosimeterSamples(samples: ImmutableDoubleSeries): Boolean {
        if (samples.size != dozimeterData.size) return false

        var changed = false
        for (index in dozimeterData.indices) {
            if (dozimeterData[index] != samples[index]) {
                changed = true
                break
            }
        }
        if (!changed) return false

        for (index in dozimeterData.indices) {
            dozimeterData[index] = samples[index]
        }
        return true
    }

    /** См. [drawSpecter.init]. Bitmap пересоздаётся при `forceRecreate` или при первом вызове. */
    fun Init(forceRecreate: Boolean = false) {
        if (!this::dozView.isInitialized) {
            Log.w("BluZ-BT", "dozView not initialized, call init() first")
            return
        }
        if (forceRecreate || !this::dozBitmap.isInitialized) {
            dozHSize = dozView.width
            dozVSize = dozView.height
            if ((dozHSize == 0) or (dozVSize == 0)) {
                Log.e("BluZ-BT", "HSize: $dozHSize, VSize: $dozVSize")
            } else {
                /* Подготавливаем bitmap для рисования */
                dozBitmap = createBitmap(dozHSize, dozVSize)
                dozCanvas = Canvas(dozBitmap)
            }
        } else {
            dozView.setImageBitmap(dozBitmap)
        }
    }

    /*
    *   Прорисовка данных дозиметра
    */
    /** Рисует две линии: основной сигнал (`dozPaint`, тонкая) и SMA-сглаживание окном 20
     *  (`dozPaintSMA`, толстая). Авто-масштабирование по [maxY] - [minY]. Если значения
     *  не меняются — линия по центру экрана. Слева — отступ [offsetX] для подписей. */
    fun redrawDozimeter() {
        //Log.d("BluZ-BT", "Dosimeter redraw.")
        if (!this::dozBitmap.isInitialized) {
            Log.w("BluZ-BT", "dozBitmap not initialized, call init() first")
            return
        }
        if (!this::dozView.isInitialized) {
            Log.w("BluZ-BT", "dozView not initialized, call init() first")
            return
        }
        var offsetX = 50.0f
        var maxY: Double = 0.0
        var minY: Double = 65536.0
        var maxYSMA: Double = 0.0
        var minYSMA: Double = 65536.0
        var oldY: Double = 0.0
        var oldYSMA: Double = 0.0
        var oldX: Double = offsetX.toDouble()
        var dozY: Float = 0.0f
        var dozYSMA: Float = 0.0f
        var dozX: Float = 0.0f
        var dozKoef: Double
        var SMAWindow: Int = 20
        var dozPaint: Paint = Paint()
        dozPaint.color = graphColors.dosimeter ?: ContextCompat.getColor(dozView.context, R.color.ColorDosimeter)
        dozPaint.strokeWidth = 2.0f
        var dozPaintSMA: Paint = Paint()
        dozPaintSMA.color = graphColors.dosimeterSma ?: ContextCompat.getColor(dozView.context, R.color.ColorDosimeterSMA)
        dozPaintSMA.strokeWidth = 4.0f
        var mIdx: Int = 0
        for (iii: Int in 0 until dozimeterSize) {
            if (maxY < dozimeterData[iii]) {
                maxY = dozimeterData[iii]
            }
            if (minY > dozimeterData[iii]) {
                minY = dozimeterData[iii]
                mIdx = iii
            }
        }

        var tmpSM: Double
        for (ttt: Int in 0 until dozimeterSize - SMAWindow) {
            tmpSM = 0.0
            for (k in 0 until SMAWindow) {
                tmpSM += dozimeterData[ttt + k]
            }
            dozimeterSMA[ttt] = tmpSM / SMAWindow
        }

        textMax.text = textMax.context.getString(R.string.dose_max_fmt, maxY.toInt())
        textMin.text = textMin.context.getString(R.string.dose_min_fmt, minY.toInt())

        var deltaY = maxY - minY
        if (deltaY > 0) {
            dozKoef = dozVSize / deltaY
        } else {
            if (maxY > 0) {
                dozKoef = dozVSize / maxY / 2       // Если нет измененний, выведем линию по середине экрана.
            } else {
                dozKoef = 1.0
            }
        }
        oldY = dozVSize - (dozimeterData[0] - minY) * dozKoef
        oldYSMA = dozVSize - (dozimeterSMA[0] - minY) * dozKoef
        oldX = offsetX.toDouble()
        dozxSize = ((dozHSize - offsetX) / dozimeterSize).toDouble()
        Log.d("BluZ-BT", "Draw dozimeter. dozxSize: $dozxSize  VSize $dozVSize, MAX: $maxY, MIN[$mIdx]: $minY")
        for (idx in 0 until dozimeterSize) {
            dozY = (dozVSize - (dozimeterData[idx] - minY) * dozKoef).toFloat()
            dozX = ((idx) * dozxSize  + offsetX).toFloat()
            dozCanvas.drawLine(
                oldX.toFloat(),       // Начальный X
                oldY.toFloat(),       // Начальный Y
                dozX,                 // Конечный X
                dozY,                 // Конечный Y
                dozPaint
            )

            if (idx < dozimeterSize - SMAWindow) {
                dozYSMA = (dozVSize - (dozimeterSMA[idx] - minY) * dozKoef).toFloat()
                dozCanvas.drawLine(
                    oldX.toFloat(),       // Начальный X
                    oldYSMA.toFloat(),    // Начальный Y
                    dozX,                 // Конечный X
                    dozYSMA,              // Конечный Y
                    dozPaintSMA
                )
            }
            oldY = dozY.toDouble()
            oldYSMA = dozYSMA.toDouble()
            oldX = dozX.toDouble()
        }
        dozView.setImageBitmap(dozBitmap)
    }
    /** Заливает [dozCanvas] чёрным. Не сбрасывает [dozimeterData]. */
    fun clearDozimeter() {
        //Log.d("BluZ-BT", "Clear dozimeter.")
        if ((dozHSize > 0) and (dozVSize > 0)) {
            dozCanvas.drawColor(Color.argb(255, 0, 0, 0))
            dozView.setImageBitmap(dozBitmap)
        } else {
            Log.e("BluZ-BT", "HSize: $dozHSize, VSize: $dozVSize")
        }
    }
}