package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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

class drawSGramm(private val spectrumRenderer: drawSpecter) {
    var clr = IntArray(256)
    var hSize: Int = 0
    var vSize: Int = 0
    var isInitialized: Boolean = false
        private set
    private var imageView: ImageView? = null
    // Создаем битмап и канвас только когда размеры известны
    private lateinit var sGramCanvas: Canvas
    private lateinit var sGramBitmap: Bitmap
    /** Спектрограмма в разрешении буфера (колонки x строки кольца), на экран масштабируется целиком. */
    private lateinit var rowBitmap: Bitmap
    private val rowPixels = IntArray(spectrumRenderer.colsSGramm)
    private val srcRect = android.graphics.Rect()
    private val dstRect = android.graphics.RectF()

    private var spectrumMax = Double.NEGATIVE_INFINITY
    private var spectrumMin = Double.POSITIVE_INFINITY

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
        spectrumMax = Double.NEGATIVE_INFINITY
        spectrumMin = Double.POSITIVE_INFINITY

        for (i: Int in 1 until clr.size - 1) {
            val hue = i * 270f / clr.size               // От 0 до ~270 градусов
            val hsv = floatArrayOf(hue, 1.0f, 1.0f)     // Насыщенность и яркость = 100%
            clr[256 - i] = Color.HSVToColor(hsv)
        }
        clr[0] = 0

        //clr = generateTemperaturePalette(256)
        sGramBitmap = createBitmap(hSize, vSize)
        sGramCanvas = Canvas(sGramBitmap)
        if (!this::rowBitmap.isInitialized) {
            rowBitmap = createBitmap(spectrumRenderer.colsSGramm, spectrumRenderer.rowsSGramm)
        }
        isInitialized = true
        targetView.setImageBitmap(sGramBitmap)
    }

    fun attachView(targetView: ImageView) {
        imageView = targetView
        if (isInitialized) targetView.setImageBitmap(sGramBitmap)
    }

    /* Перерисовка спектрограммы */
    @RequiresApi(Build.VERSION_CODES.Q)
    @OptIn(ExperimentalUnsignedTypes::class)
    fun redraw(fullRedraw: Boolean = false) {
        redrawNow(fullRedraw)
    }

    private fun redrawNow(fullRedraw: Boolean) {
        if (!isInitialized || !this::sGramCanvas.isInitialized) return

        if (fullRedraw) {
            spectrumMax = Double.NEGATIVE_INFINITY
            spectrumMin = Double.POSITIVE_INFINITY
            for (row: Int in 0 until spectrumRenderer.rowsSGramm) {
                for (col: Int in 0 until spectrumRenderer.colsSGramm) {
                    val value = spectrumRenderer.sGrammBuffer[row][col]
                    if (value.isFinite()) {
                        if (spectrumMax < value) spectrumMax = value
                        if (spectrumMin > value) spectrumMin = value
                    }
                }
            }
        } else {
            val row = (spectrumRenderer.sGrammIndex - 1).mod(spectrumRenderer.rowsSGramm)
            for (col: Int in 0 until spectrumRenderer.colsSGramm) {
                val value = spectrumRenderer.sGrammBuffer[row][col]
                if (value.isFinite()) {
                    if (spectrumMax < value) spectrumMax = value
                    if (spectrumMin > value) spectrumMin = value
                }
            }
        }

        if (!spectrumMax.isFinite() || !spectrumMin.isFinite() || spectrumMax == spectrumMin) {
            sGramBitmap.eraseColor(Color.BLACK)
            imageView?.invalidate()
            return
        }

        val kfColor = (clr.size - 1).toFloat() / (spectrumMax - spectrumMin).toFloat()
        val cols = spectrumRenderer.colsSGramm
        val rows = spectrumRenderer.rowsSGramm

        /* Строка буфера -> строка пикселей rowBitmap (в физическом порядке кольца) */
        fun writeRow(row: Int) {
            for (col: Int in 0 until cols) {
                val normalized = (spectrumRenderer.sGrammBuffer[row][col] - spectrumMin).toFloat() * kfColor
                rowPixels[col] = clr[normalized.toInt().coerceIn(0, clr.size - 1)]
            }
            rowBitmap.setPixels(rowPixels, 0, cols, 0, row, cols, 1)
        }

        if (fullRedraw) {
            rowBitmap.eraseColor(Color.BLACK)
            for (row: Int in 0 until spectrumRenderer.sGrammCount) {
                writeRow(row)
            }
        } else {
            writeRow((spectrumRenderer.sGrammIndex - 1).mod(rows))
        }

        /*
         * Хронологический порядок: старые строки сверху, новые снизу, при переполнении картинка
         * скользит вверх. Кольцо [index, rows) — старшая часть, [0, index) — младшая.
         */
        val count = spectrumRenderer.sGrammCount
        val kfVSize = sGramCanvas.height.toFloat() / rows
        val dstWidth = sGramCanvas.width.toFloat()
        fun drawSegment(from: Int, to: Int, dstTopRow: Int) {
            if (to <= from) return
            srcRect.set(0, from, cols, to)
            dstRect.set(0f, dstTopRow * kfVSize, dstWidth, (dstTopRow + to - from) * kfVSize)
            sGramCanvas.drawBitmap(rowBitmap, srcRect, dstRect, null)
        }
        sGramBitmap.eraseColor(Color.BLACK)
        if (count < rows) {
            drawSegment(0, count, 0)
        } else {
            val index = spectrumRenderer.sGrammIndex
            drawSegment(index, rows, 0)
            drawSegment(0, index, rows - index)
        }

        imageView?.invalidate()
    }

    /* Очистка спектрограммы */
    @OptIn(ExperimentalUnsignedTypes::class)
    fun clear() {
        /* Очистим буфер спектрограммы */
        for (row: Int in 0 until spectrumRenderer.rowsSGramm )  {
            for (col: Int in 0  until spectrumRenderer.colsSGramm) {
                spectrumRenderer.sGrammBuffer[row][col] = 0.0
            }
        }
        spectrumRenderer.sGrammIndex = 0
        spectrumRenderer.sGrammCount = 0
        spectrumMax = Double.NEGATIVE_INFINITY
        spectrumMin = Double.POSITIVE_INFINITY
    }
}