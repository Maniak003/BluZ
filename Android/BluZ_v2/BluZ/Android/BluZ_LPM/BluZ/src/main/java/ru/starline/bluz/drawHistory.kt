package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.widget.CheckBox
import android.widget.ImageView
import androidx.appcompat.widget.TooltipCompat
import androidx.core.graphics.createBitmap
import kotlin.math.ln

/**
 * Отрисовка исторического спектра, сохранённого в памяти прибора. Аналогична [drawSpecter],
 * но без MLEM, zoom/pan и калибровки — просто визуализация.
 *
 * Данные приходят в [DeviceFrame.historyData] для frameType 4..6 (по команде `5u`).
 *
 * **Подводный камень.** [historyView] на странице spectrum может стартовать с `visibility="gone"`
 * (если пользователь не свайпал на историю) → `width=height=0` → bitmap не создаётся.
 * [redrawSpecter] имеет guard `!histCanvas.isInitialized || HSize <= 0 || VSize <= 0`,
 * чтобы не падать при вызове до layout.
 */
class drawHistory {
    public var HSize: Int = 0
    public var VSize: Int = 0
    private lateinit var histBitmap: Bitmap
    private lateinit var histCanvas: Canvas
    public lateinit var imgView : ImageView
    public var historyData: DoubleArray = DoubleArray(4096)
    public var tmpHistoryData: DoubleArray = DoubleArray(4096)
    public var flagDNL: Boolean = false
    public var flagSMA: Boolean = false
    public var flagMEDIAN: Boolean = false
    public var ResolutionHistory: Int = 1024;
    public var koefLog: Double = 1.0
    public var koefLin: Double = 1.0
    public var xSize: Double = 1.0
    private var MF: DoubleArray = DoubleArray(3)
    private var indexMF: Int = 0
    public var cbDnl: CheckBox? = null

    /** DNL определён только для 4096 каналов: при 1024/2048 прибор суммирует соседние каналы. */
    fun applyDnlEnabled() {
        val box = cbDnl ?: return
        box.isEnabled = ResolutionHistory == 4096
        box.alpha = if (box.isEnabled) 1f else 0.35f
        /* Галочку не показываем, пока DNL не может работать; сам флаг сохраняется. */
        val guard = GO.propButtonInit
        GO.propButtonInit = false
        box.isChecked = flagDNL && box.isEnabled
        GO.propButtonInit = guard
        TooltipCompat.setTooltipText(box, box.context.getString(R.string.hintDnl4096))
    }

    /** См. [drawSpecter.init] — аналогично, но управляется флагом `GO.drawObjectInitHistory`. */
    fun init() {
        if (GO.drawObjectInitHistory) {
            HSize = imgView.width
            VSize = imgView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize, Res: $ResolutionHistory")
            } else {
                /* Подготавливаем bitmap для рисования */
                histBitmap = createBitmap(HSize, VSize)
                histCanvas = Canvas(histBitmap)
                GO.drawObjectInitHistory = false
            }
        } else {
            imgView.setImageBitmap(histBitmap)
        }
        //txtStat1.text = saveStat1
        //txtStat2.text = saveStat2
        //txtStat3.text = saveStat3
    }
    /** Отрисовка исторического спектра в [histCanvas]. Похожа на [drawSpecter.redrawSpecter],
     *  но без MLEM, zoom/pan и калибровки. Имеет guard на инициализацию [histCanvas] +
     *  ненулевые размеры — иначе тихо выходит. */
    fun redrawSpecter(spType: Int) {
        if (!this::histCanvas.isInitialized || HSize <= 0 || VSize <= 0) {
            Log.w("BluZ-BT", "history canvas not ready: HSize=$HSize VSize=$VSize")
            return
        }
        Log.d("BluZ-BT", "Type: $spType HSize: $HSize VSize: $VSize, Res: $ResolutionHistory")
        //Log.d("BluZ-BT", "Draw specter.")
        var paintLin: Paint = Paint()
        var paintLog: Paint = Paint()

        /*
         *  Подготовка массива для отрисовки данных
         *  Функии фильтрации
         */

        var tmpSM: Double
        for (idx: Int in 0 until 3) {
            MF[idx] = 0.0
        }
        indexMF = 0
        applyDnlEnabled()
        /* Спектр событий приходит целиком, поэтому коррекция без накопления между вызовами */
        val source = if (flagDNL && ResolutionHistory == 4096) DnlCorrector().apply(historyData) else historyData
        for (ttt: Int in 0 until ResolutionHistory - GO.windowSMA) {
            if (ttt > GO.rejectChann) {
                /* SMA фильтр */
                if (flagSMA) {
                    /* SMA */
                    tmpSM = 0.0
                    for (k in 0 until GO.windowSMA) {
                        tmpSM += source[ttt + k]
                    }
                    tmpHistoryData[ttt] = tmpSM / GO.windowSMA
                } else {
                    /* Без преобразования */
                    tmpHistoryData[ttt] = source[ttt]
                }
                /* Медианный фильтр */
                if (flagMEDIAN) {
                    MF[indexMF] = tmpHistoryData[ttt]
                    tmpHistoryData[ttt] = MF.sorted()[1]
                    if (++indexMF >= 3) {
                        indexMF = 0
                    }
                }
            } else {
                tmpHistoryData[ttt] = 0.0       // Удалим данные из не используемых каналов
            }
        }

        //xSize = HSize.toDouble() / ResolutionHistory
        xSize = HSize.toDouble() / ResolutionHistory * GO.xZoomHistory
        val strokeWidth = when (ResolutionHistory) {
            2048 -> 2f
            4096 -> 1f
            else -> 3f
        }
        paintLin.strokeWidth = strokeWidth
        paintLog.strokeWidth = strokeWidth

        if (GO.specterGraphType == 0) {         // Линейный стиль графика
            paintLin.color = GO.ColorLin        // Цвет для отображения линейного спектра
            paintLog.color = GO.ColorLog        // Цвет для отображения логарифмического спектра
        } else {                                // Стиль гистограмма
            paintLin.color = GO.ColorLinGisto   // Цвет для отображения линейного спектра
            paintLog.color = GO.ColorLogGisto   // Цвет для отображения логарифмического спектра
        }
        var oldYlin: Double = VSize.toDouble()
        var oldYlog: Double = VSize.toDouble()
        var oldX: Double = 0.0
        var maxYlin: Double = 0.0
        var maxYlog: Double = 0.0
        var tmpLog: Double

        /* Поиск максимального значения для масштабирования */
        for (idx in GO.rejectChann .. ResolutionHistory - 1) {
            if (maxYlin < tmpHistoryData[idx]) {
                maxYlin = tmpHistoryData[idx]
            }
        }
        maxYlog = ln(1.0 + maxYlin);
        //Log.d("BluZ-BT", "MAX: : $maxYlin")
        koefLin = VSize / maxYlin
        koefLog = VSize / maxYlog
        var Ylin: Float
        var Ylog: Float
        for (idx in 0 until ResolutionHistory) {
            var idx1 = (idx + GO.xPositionHistory).toInt()
            if (idx1 >= ResolutionHistory) {
                idx1 = ResolutionHistory - 1
            }
            Ylin = (VSize - tmpHistoryData[idx1] * koefLin).toFloat()
            if (tmpHistoryData[idx] != 0.0) {
                Ylog = (VSize - ln(1.0 + tmpHistoryData[idx1]) * koefLog).toFloat()
            } else {
                Ylog = VSize.toFloat()
            }
            if (GO.specterGraphType == 0) {         // Стиль графика - линия
                /* Прорисовка линейного графика */

                if ( ! (oldYlin == VSize.toDouble() && tmpHistoryData[idx1] == 0.0)) {
                    histCanvas.drawLine(
                        (oldX * xSize).toFloat(),   // Начальный X
                        oldYlin.toFloat(),          // Начальный Y
                        (idx * xSize).toFloat(),    // Конечный X
                        Ylin,                       // Конечный Y
                        paintLin
                    )
                }
                /* Прорисовка логарифмического графика */
                if ( ! (oldYlog == VSize.toDouble() /*&& spectrData[idx] == 0.0*/ && Ylog == VSize.toFloat())) {
                    histCanvas.drawLine(
                        (oldX * xSize).toFloat(),   // Начальный X
                        oldYlog.toFloat(),          // Начальный Y
                        (idx * xSize).toFloat(),    // Конечный X
                        Ylog,                       // Конечный Y
                        paintLog
                    )
                }
            } else {                                // Стиль графика - гистограмма
                /* Линейный график */
                histCanvas.drawLine((idx * xSize).toFloat(), Ylin, (idx * xSize).toFloat(),VSize.toFloat(), paintLin )
                /* Логарифмический график */
                histCanvas.drawLine((idx * xSize).toFloat(), Ylog, (idx * xSize).toFloat(),VSize.toFloat(), paintLog )
            }
            oldYlin = Ylin.toDouble()
            oldYlog = Ylog.toDouble()
            oldX = idx.toDouble()
        }
        imgView.setImageBitmap(histBitmap)
    }

    /** Заливает [histCanvas] чёрным. Не сбрасывает [historyData]. */
    fun clearHistory() {
        //Log.d("BluZ-BT", "Clear specter.")
        if ((HSize > 0) and (VSize > 0)) {
            histCanvas.drawColor(Color.argb(255, 0, 0, 0))
            imgView.setImageBitmap(histBitmap)
        } else {
            Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize")
        }
    }

}