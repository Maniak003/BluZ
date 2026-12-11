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
import androidx.core.content.ContextCompat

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
     * Кольцо пиксельных рядов hSize x vSize со значениями CPS: новый ряд пишется в [head], на экран кольцо выводится
     * 1:1. Одна ячейка буфера попадает ровно в один пиксель, значения внутри пикселя сворачиваются максимумом:
     * по колонкам (hSize < COLS) и по времени ([framesPerRow] кадров на ряд). Цвет считается при каждой отрисовке.
     */
    private lateinit var ringValues: FloatArray
    private lateinit var rowMax: DoubleArray
    private lateinit var rowPixels: IntArray
    private lateinit var colFrom: IntArray
    private lateinit var colTo: IntArray
    private var framesPerRow = 1
    private var filled = 0
    private var head = 0
    private var rowsUsed = 0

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

        clr.fill(0)
        if (ThemePrefs.isDayTheme(targetView.context)) {
            /* Светлая тема: фон белый, чем больше значение, тем темнее и насыщеннее */
            val dayStops = listOf(
                ColorStop(0.0f, Color.WHITE),
                ColorStop(0.25f, "#FFD966".toColorInt()),
                ColorStop(0.5f, "#FF8800".toColorInt()),
                ColorStop(0.75f, "#D00000".toColorInt()),
                ColorStop(1.0f, "#300000".toColorInt())
            )
            for (i: Int in 1 until clr.size) {
                clr[i] = interpolateColor(i.toFloat() / (clr.size - 1), dayStops)
            }
        } else {
            for (i: Int in 1 until clr.size - 1) {
                val hue = i * 270f / clr.size               // От 0 до ~270 градусов
                val hsv = floatArrayOf(hue, 1.0f, 1.0f)     // Насыщенность и яркость = 100%
                clr[256 - i] = Color.HSVToColor(hsv)
            }
        }
        //clr = generateTemperaturePalette(256)
        sGramBitmap = createBitmap(hSize, vSize)
        sGramCanvas = Canvas(sGramBitmap)
        /* Округляем вниз: полный буфер должен давать не меньше vSize строк, иначе снизу остаётся пустая полоса */
        framesPerRow = (SpectrogramBuffer.ROWS / vSize).coerceAtLeast(1)
        ringValues = FloatArray(hSize * vSize)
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
        ringValues.fill(0f)
        filled = framesPerRow
        head = vSize - 1
        rowsUsed = 0
    }

    /* Перерисовка спектрограммы: каждый раз пересобирает кольцо из буфера и рисует весь битмап */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redraw() {
        redrawNow()
    }

    private fun redrawNow() {
        if (!isInitialized || !this::sGramCanvas.isInitialized) return

        val rows = SpectrogramBuffer.ROWS
        resetRing()
        val count = minOf(buffer.count, vSize * framesPerRow)
        val first = buffer.index - count
        for (i: Int in 0 until count) {
            appendRow((first + i).mod(rows))
        }

        sGramBitmap.eraseColor(ContextCompat.getColor(imageView!!.context, R.color.bz_graph_bg))
        if (rowsUsed > 0) {
            /* Поиск максимального и минимального значений для раскраски */
            var maxValue = 0f
            var minValue = Float.MAX_VALUE
            for (i: Int in 0 until rowsUsed * hSize) {
                val value = ringValues[i]
                if (value > maxValue) maxValue = value
                if (value < minValue) minValue = value
            }
            val kfColor = (clr.size - 1) / (maxValue - minValue)

            /* Хронологический порядок: старые ряды сверху, новые снизу; head — самый новый ряд кольца */
            for (y: Int in 0 until rowsUsed) {
                val ringRow = if (rowsUsed < vSize) y else (head + 1 + y) % vSize
                drawRow(y, ringRow, minValue, kfColor)
            }
        }
        imageView?.invalidate()
    }

    private fun drawRow(y: Int, ringRow: Int, minValue: Float, kfColor: Float) {
        val base = ringRow * hSize
        for (x: Int in 0 until hSize) {
            rowPixels[x] = clr[((ringValues[base + x] - minValue) * kfColor).toInt().coerceIn(0, clr.size - 1)]
        }
        sGramBitmap.setPixels(rowPixels, 0, hSize, 0, y, hSize, 1)
    }

    /* Строка буфера (CPS) -> максимум в текущий ряд кольца */
    private fun appendRow(row: Int) {
        if (filled >= framesPerRow) {
            head = (head + 1) % vSize
            if (rowsUsed < vSize) rowsUsed++
            filled = 0
        }
        for (x: Int in 0 until hSize) {
            var value = 0.0
            for (col: Int in colFrom[x] until colTo[x]) {
                val cell = buffer.cps(row, col)
                if (cell.isFinite() && cell > value) value = cell
            }
            if (filled > 0 && rowMax[x] > value) value = rowMax[x]
            rowMax[x] = value
            ringValues[head * hSize + x] = value.toFloat()
        }
        filled++
    }
}
