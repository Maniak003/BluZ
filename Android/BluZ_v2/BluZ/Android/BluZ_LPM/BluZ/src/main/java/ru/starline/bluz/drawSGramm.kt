package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.drawable.DrawableCompat
import kotlin.random.Random
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import ru.starline.bluz.GO
import java.text.SimpleDateFormat
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Date
import java.util.Locale
import kotlin.math.ln

/**
 * Created by ed on 03,ноябрь,2026
 */
data class ColorStop(val position: Float, val color: Int)

class drawSGramm {
    var clr = IntArray(256)
    var hSize: Int = 0
    var vSize: Int = 0
    var deltaH: Int = 0
    public var deltaV: Int = 0
    //private val deltaSPCT = DoubleArray(1024)
    var cursorDeltaH: Int = 0
    var cursorDeltaV: Int = 0
    // Создаем битмап и канвас только когда размеры известны
    private lateinit var sGramCanvas: Canvas
    private lateinit var sGramBitmap: Bitmap
    private lateinit var deltaCanvas: Canvas
    private lateinit var deltaBitmap: Bitmap
    public lateinit var sGramCursorCanvas: Canvas
    private lateinit var sGramCursorBitmap: Bitmap
    public lateinit var deltaCursorCanvas: Canvas
    private lateinit var deltaCursorBitmap: Bitmap

    fun interpolateColor(progress: Float, stops: List<ColorStop>): Int {
        // Ограничиваем прогресс от 0.0 до 1.0
        val clampedProgress = progress.coerceIn(0.0f, 1.0f)

        // Находим две ключевые точки, между которыми находится наш прогресс
        var lower = stops.first()
        var upper = stops.last()

        for (i in 0 until stops.size - 1) {
            if (clampedProgress >= stops[i].position && clampedProgress <= stops[i + 1].position) {
                lower = stops[i]
                upper = stops[i + 1]
                break
            }
        }

        // Если попали точно в точку или диапазон нулевой
        if (lower.position == upper.position) return lower.color

        // Вычисляем коэффициент смешивания (от 0.0 до 1.0) между нижней и верхней точкой
        val range = upper.position - lower.position
        val factor = (clampedProgress - lower.position) / range

        // Извлекаем RGB-компоненты обоих цветов
        val r1 = Color.red(lower.color)
        val g1 = Color.green(lower.color)
        val b1 = Color.blue(lower.color)

        val r2 = Color.red(upper.color)
        val g2 = Color.green(upper.color)
        val b2 = Color.blue(upper.color)

        // Линейно интерполируем каждый канал
        val r = (r1 + factor * (r2 - r1)).toInt()
        val g = (g1 + factor * (g2 - g1)).toInt()
        val b = (b1 + factor * (b2 - b1)).toInt()

        return Color.rgb(r, g, b)
    }

    // 3. Основная функция генерации палитры
    fun generateTemperaturePalette(size: Int): IntArray {
        val clr = IntArray(size)

        val stopsPhysics = listOf(
            ColorStop(0.0f, Color.BLACK),                       // Холодно
            ColorStop(0.3f, "#8B0000".toColorInt()),     // Темно-красный
            ColorStop(0.5f, Color.RED),                         // Красный
            ColorStop(0.7f, "#FFAA00".toColorInt()),     // Оранжевый
            ColorStop(0.85f, Color.YELLOW),                     // Желтый
            ColorStop(0.95f, Color.WHITE),                      // Белый
            ColorStop(1.0f, "#AAEEFF".toColorInt())      // Сверхгорячий (голубоватый)
        )


        // Задаем ключевые точки: позиция (от 0.0 до 1.0) и цвет
        // Вы можете менять позиции (0.2f, 0.4f и т.д.), чтобы растянуть или сжать участки цветов
        val stops = listOf(
            ColorStop(0.0f, Color.BLACK),                       // 0%: Абсолютный минимум (Черный)
            ColorStop(0.2f, "#0000FF".toColorInt()),     // 20%: Холодный (Синий)
            ColorStop(0.45f, Color.RED),                        // 45%: Теплый (Красный)
            ColorStop(0.65f, "#FF8800".toColorInt()),    // 65%: Горячий (Оранжевый)
            ColorStop(0.85f, Color.YELLOW),                     // 85%: Очень горячий (Желтый)
            ColorStop(1.0f, Color.WHITE)                        // 100%: Максимум (Белый)
        )

        for (i in 0 until size) {
            // Нормализуем индекс массива в диапазон от 0.0 до 1.0
            val progress = i.toFloat() / (size - 1)
            clr[i] = interpolateColor(progress, stops)
            //clr[i] = interpolateColor(progress, stopsPhysics)
        }

        return clr
    }

    /* Инициализация курсора дельты */
    fun initCursorDelta(hSz: Int, vSz: Int) {
        GO.drawSGinit = true
        cursorDeltaH = hSz
        cursorDeltaV = vSz
        deltaCursorBitmap = createBitmap(cursorDeltaH, cursorDeltaV)
        deltaCursorCanvas = Canvas(deltaCursorBitmap)
        GO.deltaSpectrViewCursor.setImageBitmap(deltaCursorBitmap)
    }


    /* Инициализация дельты */
    fun initDelta( hSz: Int, vSz: Int) {
        GO.drawSGinit = true
        deltaH = hSz
        deltaV = vSz

        deltaBitmap = createBitmap(deltaH, deltaV)
        deltaCanvas = Canvas(deltaBitmap)
        GO.deltaSpectrView.setImageBitmap(deltaBitmap)
    }

    /* Инициализация спектрограммы */
    fun init( hSz: Int, vSz: Int) {
        hSize = hSz
        vSize = vSz
        //GO.drawSPECTER.sGrammIndex = 0

        for (i: Int in 1 until clr.size - 1) {
            val hue = i * 270f / clr.size               // От 0 до ~270 градусов
            val hsv = floatArrayOf(hue, 1.0f, 1.0f)     // Насыщенность и яркость = 100%
            clr[256 - i] = Color.HSVToColor(hsv)
        }
        clr[0] = 0

        //clr = generateTemperaturePalette(256)
        GO.drawSGinit = true
        sGramBitmap = createBitmap(hSize, vSize)
        sGramCanvas = Canvas(sGramBitmap)
        GO.sGramView.setImageBitmap(sGramBitmap)

        sGramCursorBitmap = createBitmap(hSize, vSize)
        sGramCursorCanvas = Canvas(sGramCursorBitmap)
        GO.sGrammCursorView.setImageBitmap(sGramCursorBitmap)
    }

    /* Перерисовка спектрограммы */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redraw() {
        /* Поиск максимально и минимального значений, для раскраски */
        var maxSGramm: Double = 0.0
        var minSGramm: Double = GO.drawSPECTER.sGrammBuffer[0][0]
        var sGramCounter :Int = 0
        for (row: Int in 0 until GO.drawSPECTER.rowsSGramm)  {
            for (col: Int in 0 until GO.drawSPECTER.colsSGramm) {
                /* Test */
                //sGrammBuffer[row][col] = col.toUInt()

                if (maxSGramm < GO.drawSPECTER.sGrammBuffer[row][col]) {
                    maxSGramm = GO.drawSPECTER.sGrammBuffer[row][col]
                }
                if (minSGramm > GO.drawSPECTER.sGrammBuffer[row][col]) {
                    minSGramm = GO.drawSPECTER.sGrammBuffer[row][col]
                }
                sGramCounter += GO.drawSPECTER.sGrammBuffer[row][col].toInt()
            }
        }

        /* Расчет коэффициента для раскраски спектрограммы */
        val kfColor: Float = (clr.size - 1) / (maxSGramm - minSGramm).toFloat()

        /* Прорисовка данных из массива на канвасе */
        val hSize = sGramCanvas.width
        val vSize = sGramCanvas.height
        val paintPixel = Paint().apply {
            strokeWidth = GO.drawSPECTER.colsSGramm.toFloat() / sGramCanvas.width * 2
            isAntiAlias = false
        }
        var lineSize: Float = 0f
        lineSize = if (GO.drawSPECTER.sGrammIndex > 0) {
            (vSize.toFloat() / GO.drawSPECTER.sGrammIndex)
        } else {
            1f
        }
        val kfHSize = (hSize.toFloat() / GO.drawSPECTER.colsSGramm)
        val kfVSize = (vSize.toFloat() / GO.drawSPECTER.rowsSGramm)
        //Log.i("BluZ-BT", "Draw spectrogramm: ${hSize}x${vSize}, index: ${GO.drawSPECTER.sGrammIndex}")
        GO.sGramRowText.text = "${GO.drawSPECTER.sGrammIndex}"
        GO.sGrammTextCounter.text = "$sGramCounter"
        val formatter = SimpleDateFormat("dd.MM.yy HH:mm:ss", Locale.getDefault())
        if (GO.startTimeSGram == 0L) {
            GO.sGramStartTimeText.text = "Остановлено"
        } else {
            GO.sGramStartTimeText.text = "${formatter.format(Date(GO.startTimeSGram))}"
        }
        //Log.d("BluZ-BT", "Spectrogramm HSize: $hSize, VSize: $vSize, kfHSize: $kfHSize, kfVSize: $kfVSize, rowsSGramm: ${GO.drawSPECTER.rowsSGramm}")
        /* Очистка канваса */
        sGramCanvas.drawColor(Color.BLACK)
        for (row: Int in 0 until GO.drawSPECTER.sGrammIndex ) {
            val y: Float = lineSize * row
            //Log.i("BluZ-BT", "ls: $lineSize, row: $row")
            for (col: Int in 0 until GO.drawSPECTER.colsSGramm) {
                val x: Float =  kfHSize * col
                val pntCol = (GO.drawSPECTER.sGrammBuffer[row][col] - minSGramm).toFloat() * kfColor
                val colorIndex = pntCol.toInt().coerceIn(0, clr.size - 1)
                paintPixel.color = clr[colorIndex]
                //sGramCanvas.drawPoint(x, y * paintPixel.strokeWidth , paintPixel)
                sGramCanvas.drawLine(x, y, x, y + lineSize, paintPixel)
            }
        }
        drawDeltaSpecter()
    }

    /* Перерисовка спектра дельты */
    fun drawDeltaSpecter() {
        if ((cursorDeltaH > 0) && (cursorDeltaV > 0)) {
            /* Очистка массива */
            for ( ii: Int in GO.deltaSPCT.indices) {
                GO.deltaSPCT[ii] = 0.0
            }
            var sidxC: Int = 0
            var eidxC: Int = 0
            //Log.i("BluZ-BT", "sidY: ${GO.deltaCursorStartIdx}, eidxY: ${GO.deltaCursorEndIdx}")
            //Log.i("BluZ-BT", "sidx: ${GO.deltaStartIdx}, eidx: ${GO.deltaEndIdx}")
            if (GO.deltaCursorEndIdx == -1) {
                sidxC = 0
                eidxC = 1023
            } else {
                sidxC = minOf(GO.deltaCursorStartIdx, GO.deltaCursorEndIdx)
                eidxC = maxOf(GO.deltaCursorStartIdx, GO.deltaCursorEndIdx)
                if (sidxC > 1023) {
                    sidxC = 1023
                }
                if (eidxC > 1023) {
                    eidxC = 1023
                }
            }
            var sidx: Int = 0
            var eidx: Int = 0
            if (GO.deltaEndIdx == 0) {
                sidx = 0
                eidx = GO.drawSPECTER.sGrammIndex - 1
            } else {
                sidx = minOf(GO.deltaStartIdx, GO.deltaEndIdx)
                eidx = maxOf(GO.deltaStartIdx, GO.deltaEndIdx)
            }

            val paintLin = Paint().apply {
                strokeWidth =  3f
                isAntiAlias = true
                color = GO.ColorLin
            }

            val paintLog = Paint().apply {
                strokeWidth =  3f
                isAntiAlias = true
                color = GO.ColorLog
            }
            var maxDeltaSpectr : Double = 0.0

            /* Очистка канваса со спектром */
            deltaCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            /* Прорисовка спектра для выделенной области */
            for (ii: Int in sidxC .. eidxC) {
                for (jj: Int in sidx ..  eidx) {
                    GO.deltaSPCT[ii] +=  GO.drawSPECTER.sGrammBuffer[jj][ii]
                }
                /* Найдем максимальное значение в массиве */
                if (GO.deltaSPCT[ii] > maxDeltaSpectr) {
                    maxDeltaSpectr = GO.deltaSPCT[ii]
                }
            }
            val yKoef = deltaV / maxDeltaSpectr
            val yKoefLog = deltaV / ln(1 + maxDeltaSpectr)
            val xKoef = deltaH.toFloat() / 1024f
            for (ii: Int in GO.deltaSPCT.indices) {
                val x = ii.toFloat() * xKoef
                val y = if (GO.deltaSPCT[ii] != 0.0) {
                    (deltaV - ln(1.0 + GO.deltaSPCT[ii]) * yKoefLog).toFloat()
                } else {
                    deltaV.toFloat()
                }
                deltaCanvas.drawLine(x, y, x,deltaV.toFloat(),  paintLog)
                deltaCanvas.drawLine(x, deltaV - (GO.deltaSPCT[ii] *  yKoef).toFloat(), x,deltaV.toFloat(),  paintLin)
                //deltaCanvas.drawPoint(x,deltaV - (deltaSPCT[ii] *  yKoef).toFloat(), paintLin)
                //deltaCanvas.drawPoint(x,deltaV - (ln(1 + deltaSPCT[ii]) *  yKoefLog).toFloat(), paintLog)
                GO.deltaSpectrView.invalidate()
            }
        }
    }

    /* Очистка спектрограммы */
    @OptIn(ExperimentalUnsignedTypes::class)
    fun clear() {
        /* Очистим буфер спектрограммы */
        for (row: Int in 0 until GO.drawSPECTER.rowsSGramm )  {
            for (col: Int in 0  until GO.drawSPECTER.colsSGramm) {
                GO.drawSPECTER.sGrammBuffer[row][col] = 0.0
            }
        }
    }
}