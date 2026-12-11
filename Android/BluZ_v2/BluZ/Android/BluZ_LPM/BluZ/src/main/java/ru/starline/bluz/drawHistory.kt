package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.content.ContextCompat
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
    /** Рабочий буфер отрисовки: заполняется из снапшота при каждой перерисовке, данных не хранит. */
    private val sourceData: DoubleArray = DoubleArray(4096)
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
    private var graphSettings: GraphSettings = GraphSettings()
    private var zoom: Float = 1f
    private var horizontalOffset: Float = 0f
    val isInitialized: Boolean
        get() = this::histCanvas.isInitialized

    fun applyDisplayState(state: HistoryDisplayState, graph: GraphSettings) {
        flagDNL = state.dnlEnabled
        flagSMA = state.smaEnabled
        zoom = state.zoom
        horizontalOffset = state.horizontalOffset
        graphSettings = graph
    }

    /** DNL определён только для 4096 каналов: при 1024/2048 прибор суммирует соседние каналы. */
    fun applyDnlEnabled(channels: Int) {
        val box = cbDnl ?: return
        box.isEnabled = channels == 4096
        box.alpha = if (box.isEnabled) 1f else 0.35f
        /* Галочку не показываем, пока DNL не может работать; сам флаг сохраняется. */
        TooltipCompat.setTooltipText(box, box.context.getString(R.string.hintDnl4096))
    }

    /** См. [drawSpecter.init] — аналогично: bitmap пересоздаётся при `forceRecreate` или при первом вызове. */
    fun init(forceRecreate: Boolean = false) {
        if (forceRecreate || !this::histBitmap.isInitialized) {
            HSize = imgView.width
            VSize = imgView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize, Res: $ResolutionHistory")
            } else {
                /* Подготавливаем bitmap для рисования */
                histBitmap = createBitmap(HSize, VSize)
                histCanvas = Canvas(histBitmap)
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
     *  ненулевые размеры — иначе тихо выходит. [snapshot] == null рисует пустой спектр. */
    fun redrawSpecter(spType: Int, snapshot: SpectrumSnapshot?) {
        if (!this::histCanvas.isInitialized || HSize <= 0 || VSize <= 0) {
            Log.w("BluZ-BT", "history canvas not ready: HSize=$HSize VSize=$VSize")
            return
        }
        val counts = snapshot?.counts
        if (snapshot != null) {
            if (snapshot.channels !in 1..sourceData.size || snapshot.counts.size != snapshot.channels) return
            ResolutionHistory = snapshot.channels
        }
        sourceData.fill(0.0)
        if (counts != null) {
            for (index in 0 until counts.size) {
                sourceData[index] = counts[index]
            }
        }
        Log.d("BluZ-BT", "Type: $spType HSize: $HSize VSize: $VSize, Res: $ResolutionHistory")
        //Log.d("BluZ-BT", "Draw specter.")
        /*
         *  Подготовка массива для отрисовки данных
         *  Функии фильтрации
         */

        var tmpSM: Double
        val smoothingWindow = graphSettings.smoothingWindow.coerceIn(1, ResolutionHistory)
        val rejectedChannels = graphSettings.rejectedChannels.coerceAtLeast(0)
        val (spectrumLinear, spectrumLog) = graphSettings.activeColors(imgView.context).spectrum(graphSettings.spectrumType, imgView.context)
        val (backgroundLinear, backgroundLog) = graphSettings.activeColors(imgView.context).background(graphSettings.spectrumType, imgView.context)
        for (idx: Int in 0 until 3) {
            MF[idx] = 0.0
        }
        indexMF = 0
        applyDnlEnabled(ResolutionHistory)
        /* Спектр событий приходит целиком, поэтому коррекция без накопления между вызовами */
        val source = if (flagDNL && ResolutionHistory == 4096) DnlCorrector().apply(sourceData) else sourceData
        for (ttt: Int in 0 until ResolutionHistory - smoothingWindow) {
            if (ttt > rejectedChannels) {
                /* SMA фильтр */
                if (flagSMA) {
                    /* SMA */
                    tmpSM = 0.0
                    for (k in 0 until smoothingWindow) {
                        tmpSM += source[ttt + k]
                    }
                    tmpHistoryData[ttt] = tmpSM / smoothingWindow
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
        val plotScale = SpectrumPlotRenderer.render(
            histCanvas,
            SpectrumPlotRequest(
                spectrum = SpectrumPlotSeries(
                    tmpHistoryData,
                    spectrumLinear,
                    spectrumLog
                ),
                background = SpectrumPlotSeries(
                    SpectrumPlotRenderer.emptyBackgroundData,
                    backgroundLinear,
                    backgroundLog
                ),
                resolution = ResolutionHistory,
                canvasWidth = HSize,
                canvasHeight = VSize,
                zoom = zoom,
                xPosition = horizontalOffset,
                rejectChannels = rejectedChannels,
                graphType = if (graphSettings.spectrumType == SpectrumGraphType.LINE) 0 else 1
            )
        )
        xSize = plotScale.xSize
        koefLin = plotScale.linear
        koefLog = plotScale.logarithmic
        imgView.setImageBitmap(histBitmap)
    }

    /** Заливает [histCanvas] чёрным. */
    fun clearHistory() {
        //Log.d("BluZ-BT", "Clear specter.")
        if ((HSize > 0) and (VSize > 0)) {
            histCanvas.drawColor(ContextCompat.getColor(imgView.context, R.color.bz_graph_bg))
            imgView.setImageBitmap(histBitmap)
        } else {
            Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize")
        }
    }

}
