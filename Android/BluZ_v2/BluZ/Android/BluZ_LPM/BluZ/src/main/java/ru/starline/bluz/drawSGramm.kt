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
     * Пиксельные ряды hSize x vSize со значениями CPS, сверху старые, снизу новые. Весь буфер ([SpectrogramBuffer.ROWS]
     * кадров) растягивается на vSize рядов дробным шагом: ряд y берёт кадры [y*ROWS/vSize, (y+1)*ROWS/vSize).
     * Значения внутри пикселя сворачиваются максимумом: по колонкам (hSize < COLS) и по времени.
     * Цвет считается при каждой отрисовке.
     */
    private lateinit var rowValues: FloatArray
    private lateinit var rowPixels: IntArray
    private lateinit var colFrom: IntArray
    private lateinit var colTo: IntArray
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
            /* Светлая тема: фон белый, поэтому ни одна точка палитры не светлая: от синего к тёмно-красному */
            val dayStops = listOf(
                ColorStop(0.0f, "#3B6FD8".toColorInt()),
                ColorStop(0.25f, "#00A0C0".toColorInt()),
                ColorStop(0.5f, "#2EA043".toColorInt()),
                ColorStop(0.7f, "#E89A00".toColorInt()),
                ColorStop(0.85f, "#D00000".toColorInt()),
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
        rowValues = FloatArray(hSize * vSize)
        rowPixels = IntArray(hSize)
        colFrom = IntArray(hSize) { x -> x * SpectrogramBuffer.COLS / hSize }
        colTo = IntArray(hSize) { x -> maxOf(colFrom[x] + 1, (x + 1) * SpectrogramBuffer.COLS / hSize) }
        isInitialized = true
        targetView.setImageBitmap(sGramBitmap)
    }

    fun attachView(targetView: ImageView) {
        imageView = targetView
        if (isInitialized) targetView.setImageBitmap(sGramBitmap)
    }

    /* Перерисовка спектрограммы: каждый раз пересчитывает ряды из буфера и рисует весь битмап */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redraw() {
        redrawNow()
    }

    private fun redrawNow() {
        if (!isInitialized || !this::sGramCanvas.isInitialized) return

        val rows = SpectrogramBuffer.ROWS
        val count = buffer.count
        val first = buffer.index - count
        /* Ряд y — кадры [start, end) от самого старого; пока буфер не полон, нижние ряды остаются пустыми */
        rowsUsed = 0
        for (y: Int in 0 until vSize) {
            val start = y * rows / vSize
            if (start >= count) break
            val end = maxOf(start + 1, (y + 1) * rows / vSize).coerceAtMost(count)
            fillRow(y, first, start, end)
            rowsUsed++
        }

        sGramBitmap.eraseColor(ContextCompat.getColor(imageView!!.context, R.color.bz_graph_bg))
        if (rowsUsed > 0) {
            /* Поиск максимального и минимального значений для раскраски */
            var maxValue = 0f
            var minValue = Float.MAX_VALUE
            for (i: Int in 0 until rowsUsed * hSize) {
                val value = rowValues[i]
                if (value > maxValue) maxValue = value
                if (value < minValue) minValue = value
            }
            val kfColor = (clr.size - 1) / (maxValue - minValue)

            for (y: Int in 0 until rowsUsed) {
                drawRow(y, minValue, kfColor)
            }
        }
        imageView?.invalidate()
    }

    private fun drawRow(y: Int, minValue: Float, kfColor: Float) {
        val base = y * hSize
        for (x: Int in 0 until hSize) {
            rowPixels[x] = clr[((rowValues[base + x] - minValue) * kfColor).toInt().coerceIn(0, clr.size - 1)]
        }
        sGramBitmap.setPixels(rowPixels, 0, hSize, 0, y, hSize, 1)
    }

    /* Кадры [start, end) от самого старого ([first] — индекс старого кадра в кольце буфера) -> максимум в ряд y */
    private fun fillRow(y: Int, first: Int, start: Int, end: Int) {
        for (x: Int in 0 until hSize) {
            var value = 0.0
            for (frame: Int in start until end) {
                val row = (first + frame).mod(SpectrogramBuffer.ROWS)
                for (col: Int in colFrom[x] until colTo[x]) {
                    val cell = buffer.cps(row, col)
                    if (cell.isFinite() && cell > value) value = cell
                }
            }
            rowValues[y * hSize + x] = value.toFloat()
        }
    }
}
