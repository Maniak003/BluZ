package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.text.Html
import android.util.Log
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.TooltipCompat
import androidx.collection.emptyLongSet
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.internal.synchronized
import ru.starline.bluz.MainActivity
import java.lang.Math.log
import java.lang.Math.round
import java.lang.Math.sqrt
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import androidx.core.graphics.createBitmap


/**
 * Отрисовка живого спектра излучения через [Canvas]/[Bitmap].
 *
 * Один экземпляр живёт в `App.onCreate` (`App.spectrumRenderer`) — переживает пересоздание Activity
 * при повороте экрана, чтобы не терять накопленный спектр [spectrData] (4096 значений).
 *
 * **Цикл отрисовки** ([redrawSpecter]):
 *  0. Коррекция DNL ([DnlCorrector]) если [flagDNL] — применяется первой
 *  1. SMA-фильтр с окном из `AppUiState.appSettings.graph`
 *  2. Медианный фильтр (3 точки) если [flagMEDIAN]
 *  3. Энергокомпенсация MLEM (через [DoseCalculator.calculateH10DoseSafe]),
 *     если [flagMLEM] и есть калибровка
 *  4. Поиск максимума → коэффициенты [koefLin] / [koefLog]
 *  5. Цикл по каналам → `canvas.drawLine` (style=line) или `drawLine` сверху-вниз (histogram)
 *
 * **Реинициализация bitmap** ([init]) выполняется при смене размеров изображения.
 *
 * @see drawHistory — то же, но для накопленного исторического спектра
 * @see drawCursor — overlay поверх специтра (вертикальная линия, информация об изотопе)
 */
class drawSpecter {
    public var HSize: Int = 0
    public var VSize: Int = 0
    private lateinit var specBitmap: Bitmap
    private lateinit var specCanvas: Canvas
    public lateinit var imgView : ImageView
    @OptIn(ExperimentalUnsignedTypes::class)
    public var sGrammBuffer = Array(2048) { DoubleArray(1024) }
    @OptIn(ExperimentalUnsignedTypes::class)
    val rowsSGramm = sGrammBuffer.size
    @OptIn(ExperimentalUnsignedTypes::class)
    val colsSGramm = sGrammBuffer[0].size
    var sGrammIndex: Int = 0
    public var mlemBuffer = DoubleArray(4096)
    private var updatingDnlCheckBox = false
    var onSpectrogramUpdated: (() -> Unit)? = null
    var onCompMedCalculated: ((Float) -> Unit)? = null
    public var oldSpecter = DoubleArray(4096)
    public var deltaSpectr = DoubleArray(4096)
    public var firstCompare = true
    public var spectrData: DoubleArray = DoubleArray(4096)
    public var tmpSpecterData: DoubleArray = DoubleArray(4096)
    public var flagDNL: Boolean = false
    public var flagSMA: Boolean = false
    public var flagMEDIAN: Boolean = false
    public var flagMLEM: Boolean = false
    public var flagMARKER: Boolean = false
    private var spectrogramActive: Boolean = false
    public var ResolutionSpectr: Int = 1024;
    private var lastViewModelSpectrumChannels: Int? = null
    private var lastViewModelSpectrumRevision: Long? = null
    public var koefLog: Double = 1.0
    public var koefLin: Double = 1.0
    public var xSize: Double = 1.0                          // Размер для одного канала.
    private var MF: DoubleArray = DoubleArray(3)
    private var indexMF: Int = 0
    private val dnlCorrector = DnlCorrector()
    public var cbDnl: CheckBox? = null
    private var renderState: AppUiState? = null

    fun setSpectrumSnapshot(snapshot: SpectrumSnapshot) {
        if (lastViewModelSpectrumRevision == snapshot.revision) return

        require(snapshot.channels in setOf(1024, 2048, 4096))
        val resolutionChanged = lastViewModelSpectrumChannels != snapshot.channels
        val values = snapshot.counts.toDoubleArray()
        require(values.size == snapshot.channels)
        spectrData.fill(0.0)
        values.copyInto(spectrData)
        ResolutionSpectr = snapshot.channels
        if (resolutionChanged) {
            firstCompare = true
            dnlCorrector.reset()
        }
        lastViewModelSpectrumChannels = snapshot.channels
        lastViewModelSpectrumRevision = snapshot.revision
    }

    fun setSpectrogramActive(active: Boolean) {
        if (spectrogramActive != active) {
            spectrogramActive = active
            if (active) {
                firstCompare = true
            }
        }
    }

    fun setRenderState(state: AppUiState) {
        state.measurements.liveSpectrum?.let(::setSpectrumSnapshot)
        renderState = state
        if (spectrogramActive != state.spectrogramActive) {
            spectrogramActive = state.spectrogramActive
            if (spectrogramActive) {
                firstCompare = true
            }
        }
    }

    /** DNL определён только для 4096 каналов: при 1024/2048 прибор суммирует соседние каналы. */
    fun applyDnlEnabled(dnlEnabled: Boolean) {
        val box = cbDnl ?: return
        box.isEnabled = ResolutionSpectr == 4096
        box.alpha = if (box.isEnabled) 1f else 0.35f
        updatingDnlCheckBox = true
        box.isChecked = dnlEnabled && box.isEnabled
        updatingDnlCheckBox = false
        TooltipCompat.setTooltipText(box, box.context.getString(R.string.hintDnl4096))
    }

    /**
     * Создаёт (или пересоздаёт) [specBitmap] и [specCanvas] под текущие размеры [imgView].
     *
    * Пересоздание срабатывает по запросу фрагмента, при изменении размеров или если bitmap ещё
    * не создан. Если `imgView.width / height == 0` (layout
     * ещё не отработал) — просто логирует ошибку и выходит.
     */
    fun init(forceRecreate: Boolean = false) {
        if (! this::imgView.isInitialized) {
            Log.e("BluZ-BT", "imgView not init.")
            return
        }
        if (forceRecreate || !this::specBitmap.isInitialized || imgView.width != HSize || imgView.height != VSize) {
            HSize = imgView.width
            VSize = imgView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize, Res: $ResolutionSpectr")
            } else {
                /* Подготавливаем bitmap для рисования */
                specBitmap = createBitmap(HSize, VSize)
                specCanvas = Canvas(specBitmap)
            }
        } else {
            imgView.setImageBitmap(specBitmap)
        }
        //txtStat1.text = saveStat1
        //txtStat2.text = saveStat2
        //txtStat3.text = saveStat3
    }

    /**
     * Полный цикл отрисовки спектра в [specCanvas]:
     *  1. Применение SMA-фильтра с параметрами из [AppUiState]
     *  2. Медианного фильтра ([flagMEDIAN]) — 3-точечного
     *  3. MLEM-компенсации ([flagMLEM]) через [DoseCalculator.calculateH10DoseSafe]
     *  4. Масштабирование по X ([xSize]) с учётом настроек из [AppUiState]
     *  5. Цикл по каналам с двумя `drawLine` — линейная (lin) и логарифмическая (log) шкала
     *  6. Для каждого канала индекс смещается по horizontalOffset из [AppUiState]
     *
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redrawSpecter() {
        if (!this::specBitmap.isInitialized) {
            Log.w("BluZ-BT", "specBitmap not initialized, call init() first")
            return
        }
        val state = renderState ?: return
        val hardwareConfig = state.hardwareConfig.activeConfig?.values
            ?: state.hardwareConfig.latestObserved?.values
        val graphSettings = state.appSettings.graph
        val displayState = state.spectrumDisplay
        val smoothingWindow = graphSettings.smoothingWindow.coerceIn(1, ResolutionSpectr)
        val rejectedChannels = graphSettings.rejectedChannels.coerceAtLeast(0)
        val zoom = graphSettings.spectrumZoom.takeIf { it > 0f } ?: 1f
        val horizontalOffset = displayState.horizontalOffset.coerceAtLeast(0f)
        val graphType = if (graphSettings.spectrumType == SpectrumGraphType.LINE) 0 else 1
        val colors = graphSettings.colors
        val context = imgView.context
        val colorLinear = colors.spectrumLineLinear ?: ContextCompat.getColor(context, R.color.specterColorLin)
        val colorLog = colors.spectrumLineLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorLog)
        val colorHistogramLinear = colors.spectrumBarLinear ?: ContextCompat.getColor(context, R.color.specterColorLinGisto)
        val colorHistogramLog = colors.spectrumBarLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorLogGisto)
        val colorBackgroundLinear = colors.spectrumLineBackgroundLinear ?: ContextCompat.getColor(context, R.color.specterColorFone)
        val colorBackgroundLog = colors.spectrumLineBackgroundLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorFoneLg)
        val colorHistogramBackgroundLinear = colors.spectrumBarBackgroundLinear ?: ContextCompat.getColor(context, R.color.specterColorFoneGisto)
        val colorHistogramBackgroundLog = colors.spectrumBarBackgroundLogarithmic ?: ContextCompat.getColor(context, R.color.specterColorFoneLgGisto)
        Log.i("BluZ-BT", "Draw specter.")
        val paintMarker = Paint()
        val hasCoef = (hardwareConfig?.cpsToMicroRoentgenPerHour ?: 0f) > 0f
        val doze = state.dose.currentRateMicroRoentgenPerHour
            ?: state.measurements.cp1s?.toFloat()
            ?: 0f
        /*
         *  Подготовка массива для отрисовки данных
         *  Функии фильтрации
         */

        var tmpSM: Double
        for (idx: Int in 0 until 3) {
            MF[idx] = 0.0
        }
        indexMF = 0
        applyDnlEnabled(displayState.dnlEnabled)
        /* DNL работает только с полным 4096-канальным спектром */
        val source = if (displayState.dnlEnabled && ResolutionSpectr == 4096) {
            dnlCorrector.apply(spectrData)
        } else {
            dnlCorrector.reset()    // копия спектра устарела, пока коррекция не применялась
            spectrData
        }
        var convert1024 = 1
        var summChan = 0.0
        when (ResolutionSpectr) {
            1024 -> {
                convert1024 = 1
            }

            2048 -> {
                convert1024 = 2
            }

            4096 -> {
                convert1024 = 4
            }
            else -> {
                convert1024 = 1
            }
        }


        for (ttt: Int in 0 until ResolutionSpectr - smoothingWindow) {
            if (ttt > rejectedChannels) {
                /* SMA фильтр */
                if (displayState.smaEnabled) {
                    /* SMA */
                    tmpSM = 0.0
                    for (k in 0 until smoothingWindow) {
                        tmpSM += source[ttt + k]
                    }
                    tmpSpecterData[ttt] = tmpSM / smoothingWindow
                } else {
                    tmpSpecterData[ttt] = source[ttt]
                }
                /* Медианный фильтр */
                /*
                if (flagMEDIAN) {
                    MF[indexMF] = tmpSpecterData[ttt]
                    tmpSpecterData[ttt] = MF.sorted()[1]
                    if (++indexMF >= 3) {
                        indexMF = 0
                    }
                }*/
                /* Сохранение дельты относительно предыдущего спектра */
                if (firstCompare) {
                    oldSpecter[ttt] = source[ttt]
                    deltaSpectr[ttt] = 0.0
                } else {
                    deltaSpectr[ttt] = source[ttt] - oldSpecter[ttt]
                    oldSpecter[ttt] = source[ttt]
                    /* Запись спектрограммы */
                    if (onSpectrogramUpdated != null) {
                        summChan += deltaSpectr[ttt]
                        if (ttt % convert1024 == 0) {
                            sGrammBuffer[sGrammIndex][ttt / convert1024] = summChan
                            summChan = 0.0
                        }
                    }
                }
            } else {
                tmpSpecterData[ttt] = 0.0       // Удалим данные из не используемых каналов
            }
        }

        /* Необходимость обновления спектрограммы */
        if (spectrogramActive) {
            firstCompare = false
            sGrammIndex++
            //Log.i("BluZ-BT", "Next sGram row. ${sGrammIndex}")
            if (sGrammIndex >= rowsSGramm) {
                sGrammIndex = 0
            }
            onSpectrogramUpdated?.invoke()
        }

        /* Флаг первого заполнения дельты спектра */
        if (displayState.markerEnabled) {
            firstCompare = false
        }

        xSize = HSize.toDouble() / ResolutionSpectr * zoom

        paintMarker.strokeWidth = 5.0f

        val isLineGraph = graphType == 0
        /* Поиск максимального значения массива MLEM */
        if (flagMLEM) { // Массив готов и можно прорисовывать
            /* Очистим младшие каналы, там всегда шум. */
            for (idxm in 0 until 20) {
                mlemBuffer[idxm] = 0.0
            }
        }
        val plotScale = SpectrumPlotRenderer.render(
            specCanvas,
            SpectrumPlotRequest(
                spectrum = SpectrumPlotSeries(
                    tmpSpecterData,
                    if (isLineGraph) colorLinear else colorHistogramLinear,
                    if (isLineGraph) colorLog else colorHistogramLog
                ),
                // Empty until a background spectrum source is connected.
                background = SpectrumPlotSeries(
                    SpectrumPlotRenderer.emptyBackgroundData,
                    if (isLineGraph) colorBackgroundLinear else colorHistogramBackgroundLinear,
                    if (isLineGraph) colorBackgroundLog else colorHistogramBackgroundLog
                ),
                resolution = ResolutionSpectr,
                canvasWidth = HSize,
                canvasHeight = VSize,
                zoom = zoom,
                xPosition = horizontalOffset,
                rejectChannels = rejectedChannels,
                graphType = graphType,
                onChannelRendered = { channel, sourceChannel, x, logarithmicY ->
                    if (displayState.markerEnabled && deltaSpectr[sourceChannel] > 0) {
                        if (hasCoef) {
                            paintMarker.color = when {
                                hardwareConfig?.level1?.let { doze < it } == true -> Color.GREEN
                                hardwareConfig?.level2?.let { doze < it } == true -> Color.YELLOW
                                hardwareConfig?.level3?.let { doze < it } == true -> Color.RED
                                else -> Color.MAGENTA
                            }
                        } else {
                            paintMarker.color = Color.MAGENTA
                        }
                        specCanvas.drawPoint(x, logarithmicY, paintMarker)
                    }
                }
            )
        )
        xSize = plotScale.xSize
        koefLin = plotScale.linear
        koefLog = plotScale.logarithmic

        imgView.setImageBitmap(specBitmap)

        //saveStat1 = txtStat1.text.toString()
        //saveStat2 = txtStat2.text.toString()
        //saveStat3 = txtStat3.text.toString()
        //analyzeChiVector(DoseCalculator.chiVectorOrg)
        //debugDoseCalculation(DoseCalculator.chiVectorOrg, spectrData, state.measurements.liveSpectrum?.acquisitionTimeSeconds?.toDouble() ?: 0.0)

        /* Проверим наличие калибровки */
        val maxEnergy = hardwareConfig?.let(::maximumCalibratedEnergyKeV) ?: 0.0
        val compensatedDose = if (
            hardwareConfig != null &&
            (hardwareConfig.calCoefficientA != 0f || hardwareConfig.calCoefficientB != 0f || hardwareConfig.calCoefficientC != 0f) &&
            maxEnergy > 0
        ) {
            DoseCalculator.calculateH10DoseSafe(
                DoseCalculator.chiVectorOrg,
                spectrData,
                false,
                state.measurements.liveSpectrum?.acquisitionTimeSeconds?.toDouble() ?: 0.0,
                maxEnergy.toFloat()
            ).toFloat()
        } else {
            0f
        }
        onCompMedCalculated?.invoke(compensatedDose)
    }

    private fun maximumCalibratedEnergyKeV(config: HardwareConfigValues): Double {
        val channel = 4095.0
        return config.calCoefficientA * channel.pow(4) +
            config.calCoefficientB * channel.pow(3) +
            config.calCoefficientC * channel.pow(2) +
            config.calCoefficientD * channel +
            config.calCoefficientE
    }

    fun analyzeChiVector(chi: DoubleArray) {
        val positive = chi.count { it > 0 }
        val negative = chi.count { it < 0 }
        val zero = chi.count { it == 0.0 }

        Log.d("CHI_ANALYSIS", """
        Размер: ${chi.size}
        Положительные: $positive (${100*positive/chi.size}%)
        Отрицательные: $negative (${100*negative/chi.size}%)
        Нули: $zero
        Сумма: ${"%.3e".format(chi.sum())}
        Среднее: ${"%.3e".format(chi.average())}
        Медиана: ${"%.3e".format(chi.sorted()[chi.size/2])}
    """.trimIndent())
    }

    fun debugDoseCalculation(
        chi: DoubleArray,
        spectrum: DoubleArray,
        acquisitionTimeSec: Double
    ) {
        Log.d("DOSE_DEBUG", "=== ОТЛАДКА РАСЧЁТА ДОЗЫ ===")

        // 1. Параметры χ
        Log.d("DOSE_DEBUG", "χ: size=${chi.size}, min=${"%.3e".format(chi.minOrNull() ?: 0.0)}, max=${"%.3e".format(chi.maxOrNull() ?: 0.0)}")

        // 2. Параметры спектра
        val specSum = spectrum.sum()
        val specMax = spectrum.maxOrNull() ?: 0.0
        Log.d("DOSE_DEBUG", "Спектр: size=${spectrum.size}, sum=$specSum, max=$specMax")

        // 3. Время
        Log.d("DOSE_DEBUG", "Время: $acquisitionTimeSec с")

        // 4. Расчёт полной дозы (без нормировки и времени)
        val rawDose = DoseCalculator.calculateH10DoseSafe(
            chi = chi,
            spectrum = spectrum,
            normalize = false,
            acquisitionTimeSec = 0.0  // Полная доза
        )
        Log.d("DOSE_DEBUG", "Полная доза (сырая): %.4e".format(rawDose))

        // 5. Расчёт мощности дозы
        val doseRate = if (acquisitionTimeSec > 0) {
            rawDose / acquisitionTimeSec * 3600.0
        } else {
            rawDose
        }
        Log.d("DOSE_DEBUG", "Мощность дозы: %.4f μR/ч (или пЗв/ч)".format(doseRate))

        // 6. Ожидаемая оценка по счётчику
        val cps = specSum / acquisitionTimeSec
        val estimatedDoseRate = cps * 0.1  // Грубая оценка: ~0.1 μR/ч на 1 cps для малого NaI
        Log.d("DOSE_DEBUG", "Оценка по cps: $cps cps → ~%.2f μR/ч".format(estimatedDoseRate))

        Log.d("DOSE_DEBUG", "===============================")
    }

    /** Заливает [specCanvas] чёрным, **не** сбрасывает [spectrData]. Используется
     *  перед перерисовкой, чтобы убрать старые штрихи. */
    fun clearSpecter() {
        //Log.d("BluZ-BT", "Clear specter.")
        if ((HSize > 0) and (VSize > 0)) {
            specCanvas.drawColor(Color.argb(255, 0, 0, 0))
            imgView.setImageBitmap(specBitmap)
        } else {
            Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize")
        }
    }
    /** **Сбрасывает данные спектра** ([spectrData], [tmpSpecterData] — обнуляет все 4096
     *  значений) и заливает canvas чёрным. Вызывается из обработчика `buttonClearSpectr` в
     *  SpectrumFragment перед `sendCommand(1u)` (очистка в приборе). */
    fun resetSpecter() {
        //Log.d("BluZ-BT", "Clear specter.")
        for (ttt: Int in 0 until 4096) {
            tmpSpecterData[ttt] = 0.0
            spectrData[ttt] = 0.0
        }
        dnlCorrector.reset()
        if ((HSize > 0) and (VSize > 0)) {
            specCanvas.drawColor(Color.argb(255, 0, 0, 0))
            imgView.setImageBitmap(specBitmap)
        } else {
            Log.e("BluZ-BT", "HSize: $HSize, VSize: $VSize")
        }
    }
}
