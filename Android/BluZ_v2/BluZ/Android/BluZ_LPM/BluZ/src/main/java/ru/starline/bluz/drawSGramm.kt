package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.util.Log
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.graphics.drawable.DrawableCompat
import kotlin.random.Random
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt

/**
 * Created by ed on 03,ноябрь,2026
 */
data class ColorStop(val position: Float, val color: Int)

class drawSGramm(private val buffer: SpectrogramBuffer) {
    var clr = IntArray(256)
    var hSize: Int = 0
    var vSize: Int = 0
    var isInitialized: Boolean = false
        private set
    private var imageView: ImageView? = null
    // Создаем битмап и канвас только когда размеры известны
    private lateinit var sGramCanvas: Canvas
    private lateinit var sGramBitmap: Bitmap
    /**
     * Кольцо готовых пиксельных рядов hSize x vSize: новый ряд пишется в [head], на экран кольцо выводится
     * двумя сегментами 1:1. Одна ячейка буфера попадает ровно в один пиксель, значения внутри пикселя
     * сворачиваются максимумом: по колонкам (hSize < COLS) и по времени ([framesPerRow] кадров на ряд).
     */
    private lateinit var ringBitmap: Bitmap
    private lateinit var rowMax: DoubleArray
    private lateinit var rowPixels: IntArray
    private lateinit var colFrom: IntArray
    private lateinit var colTo: IntArray
    private val srcRect = android.graphics.Rect()
    private val dstRect = android.graphics.Rect()
    private var framesPerRow = 1
    private var filled = 0
    private var head = 0
    private var rowsUsed = 0

    /** Верх шкалы цвета: максимум последних рядов, медленно затухающий; низ шкалы — 0. */
    private var scaleMax = 0.0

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

    /* Инициализация спектрограммы */
    fun init(hSz: Int, vSz: Int, targetView: ImageView) {
        hSize = hSz
        vSize = vSz
        imageView = targetView

        for (i: Int in 1 until clr.size - 1) {
            val hue = i * 270f / clr.size               // От 0 до ~270 градусов
            val hsv = floatArrayOf(hue, 1.0f, 1.0f)     // Насыщенность и яркость = 100%
            clr[256 - i] = Color.HSVToColor(hsv)
        }
        clr[0] = 0

        //clr = generateTemperaturePalette(256)
        sGramBitmap = createBitmap(hSize, vSize)
        sGramCanvas = Canvas(sGramBitmap)
        framesPerRow = (SpectrogramBuffer.ROWS + vSize - 1) / vSize
        ringBitmap = createBitmap(hSize, vSize)
        rowMax = DoubleArray(hSize)
        rowPixels = IntArray(hSize)
        colFrom = IntArray(hSize) { x -> x * SpectrogramBuffer.COLS / hSize }
        colTo = IntArray(hSize) { x -> maxOf(colFrom[x] + 1, (x + 1) * SpectrogramBuffer.COLS / hSize) }
        resetRing()
        isInitialized = true
        targetView.setImageBitmap(sGramBitmap)
    }

    fun attachView(targetView: ImageView) {
        imageView = targetView
        if (isInitialized) targetView.setImageBitmap(sGramBitmap)
    }

    private fun resetRing() {
        ringBitmap.eraseColor(Color.BLACK)
        scaleMax = 0.0
        filled = framesPerRow
        head = vSize - 1
        rowsUsed = 0
    }

    /* Перерисовка спектрограммы: полная пересобирает кольцо из буфера, обычная добавляет последнюю строку */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redraw(fullRedraw: Boolean = false) {
        redrawNow(fullRedraw)
    }

    private fun redrawNow(fullRedraw: Boolean) {
        if (!isInitialized || !this::sGramCanvas.isInitialized) return

        val rows = SpectrogramBuffer.ROWS
        if (fullRedraw) {
            resetRing()
            val count = minOf(buffer.count, vSize * framesPerRow)
            val first = buffer.index - count
            for (i: Int in 0 until count) {
                appendRow((first + i).mod(rows))
            }
        } else if (buffer.count > 0) {
            appendRow((buffer.index - 1).mod(rows))
        }

        /* Хронологический порядок: старые ряды сверху, новые снизу; head — самый новый ряд кольца */
        sGramBitmap.eraseColor(Color.BLACK)
        if (rowsUsed < vSize) {
            drawSegment(0, rowsUsed, 0)
        } else {
            drawSegment(head + 1, vSize, 0)
            drawSegment(0, head + 1, vSize - head - 1)
        }
        imageView?.invalidate()
    }

    private fun drawSegment(from: Int, to: Int, dstTop: Int) {
        if (to <= from) return
        srcRect.set(0, from, hSize, to)
        dstRect.set(0, dstTop, hSize, dstTop + to - from)
        sGramCanvas.drawBitmap(ringBitmap, srcRect, dstRect, null)
    }

    /* Строка буфера -> максимум в текущий ряд кольца; ряд перекрашивается целиком, цвет фиксируется при записи */
    private fun appendRow(row: Int) {
        if (filled >= framesPerRow) {
            head = (head + 1) % vSize
            if (rowsUsed < vSize) rowsUsed++
            filled = 0
        }
        var rowPeak = 0.0
        for (x: Int in 0 until hSize) {
            var value = 0.0
            for (col: Int in colFrom[x] until colTo[x]) {
                val cell = buffer[row, col]
                if (cell.isFinite() && cell > value) value = cell
            }
            if (filled > 0 && rowMax[x] > value) value = rowMax[x]
            rowMax[x] = value
            if (value > rowPeak) rowPeak = value
        }
        filled++

        scaleMax = maxOf(rowPeak, scaleMax * SCALE_DECAY)
        val kfColor = if (scaleMax > 0.0) (clr.size - 1) / scaleMax else 0.0
        for (x: Int in 0 until hSize) {
            rowPixels[x] = clr[(rowMax[x] * kfColor).toInt().coerceIn(0, clr.size - 1)]
        }
        ringBitmap.setPixels(rowPixels, 0, hSize, 0, head, hSize, 1)
    }

    private companion object {
        /** Затухание верха шкалы за одну строку буфера: после одиночной вспышки шкала возвращается за сотни строк. */
        const val SCALE_DECAY = 0.999
    }
}
