package ru.starline.bluz

/**
 * Коррекция дифференциальной нелинейности 4096-канального АЦП, ширина каналов которого
 * повторяется каждые [PERIOD] каналов (алгоритм из AtomSpectra). Таблица ширин подбирается
 * по сырому накопленному спектру при каждом вызове; новые отсчёты делятся между равномерными
 * бинами, которые перекрывает их канал, пропорционально перекрытию и накапливаются,
 * поэтому скорректированный спектр не убывает, пока прибор набирает данные.
 * Пошаговое описание алгоритма: Android/BluZ_v2/dnl.html.
 */
class DnlCorrector {
    private var lastRaw: DoubleArray? = null
    private var accumulated = DoubleArray(CHANNEL_COUNT)

    fun reset() {
        lastRaw = null
    }

    fun apply(raw: DoubleArray): DoubleArray {
        if (raw.size != CHANNEL_COUNT) {
            reset()
            return raw.clone()
        }
        val widths = fit(raw)
        val last = lastRaw
        var anchor = last == null
        if (last != null) {
            for (i in raw.indices) {
                if (raw[i] < last[i]) {
                    anchor = true
                    break
                }
            }
        }
        if (anchor) accumulated = DoubleArray(CHANNEL_COUNT)
        val layout = widths?.let { Layout(it) }
        for (i in raw.indices) {
            val added = if (anchor) raw[i] else raw[i] - last!![i]
            if (added == 0.0) continue
            if (layout != null) spread(i, added, layout) else accumulated[i] += added
        }
        val corrected = DoubleArray(CHANNEL_COUNT) { Math.round(accumulated[it]).toDouble() }
        lastRaw = raw.clone()
        return corrected
    }

    private fun spread(channel: Int, added: Double, layout: Layout) {
        val start = layout.start(channel)
        val end = layout.end(channel)
        val width = end - start
        val base = channel - channel % PERIOD
        if (!(width > MIN_SPREAD_WIDTH)) {
            accumulated[base + minOf(PERIOD - 1, start.toInt())] += added
            return
        }
        val last = minOf(PERIOD - 1, Math.ceil(end).toInt() - 1)
        for (bin in start.toInt()..last) {
            accumulated[base + bin] += added * (minOf(end, bin + 1.0) - maxOf(start, bin.toDouble())) / width
        }
    }

    /** Ширины каналов: по channel % PERIOD, а первого канала каждого периода — по номеру периода. */
    private class Widths(val table: DoubleArray, val edge: DoubleArray)

    /**
     * Положение каналов на равномерной оси: ширины каждого периода масштабируются так, чтобы
     * в сумме давать PERIOD; позиции — в равномерных бинах от начала периода канала.
     */
    private class Layout(private val widths: Widths) {
        private val before = DoubleArray(PERIOD)
        private val scale = DoubleArray(CHANNEL_COUNT / PERIOD)

        init {
            var sum = 0.0
            for (phase in 1 until PERIOD) {
                before[phase] = sum
                sum += widths.table[phase]
            }
            for (block in scale.indices) scale[block] = PERIOD / (sum + widths.edge[block])
        }

        fun start(channel: Int): Double {
            val phase = channel % PERIOD
            return if (phase == 0) 0.0 else (widths.edge[channel / PERIOD] + before[phase]) * scale[channel / PERIOD]
        }

        fun end(channel: Int): Double {
            val phase = channel % PERIOD
            if (phase == PERIOD - 1) return PERIOD.toDouble()
            val width = if (phase == 0) widths.edge[channel / PERIOD] else widths.table[phase]
            return start(channel) + width * scale[channel / PERIOD]
        }
    }

    /**
     * Относительные ширины каналов по channel % PERIOD, подтянутые к 1 тем сильнее, чем слабее
     * картина выделяется из счётного шума; null, пока не выделяется. Первый канал периода берёт
     * собственную ширину там, где она отличается от средней для первых каналов более чем
     * на EDGE_SIGMA счётных ошибок.
     */
    private fun fit(raw: DoubleArray): Widths? {
        val table = DoubleArray(PERIOD) { 1.0 }
        val edge = DoubleArray(CHANNEL_COUNT / PERIOD) { 1.0 }
        val corrected = DoubleArray(raw.size)
        val counts = DoubleArray(PERIOD)
        val expected = DoubleArray(PERIOD)
        repeat(ITERATIONS) {
            for (i in raw.indices) {
                corrected[i] = raw[i] / (if (i % PERIOD == 0) edge[i / PERIOD] else table[i % PERIOD])
            }
            val baseline = baseline(corrected)
            counts.fill(0.0)
            expected.fill(0.0)
            for (i in FIRST_CHANNEL until LAST_CHANNEL) {
                if (baseline[i] <= MIN_BASELINE) continue
                counts[i % PERIOD] += raw[i]
                expected[i % PERIOD] += baseline[i]
            }
            val mean = counts.sum() / expected.sum()
            var chi2 = 0.0
            for (phase in 0 until PERIOD) {
                val deviation = counts[phase] - mean * expected[phase]
                chi2 += deviation * deviation / expected[phase]
            }
            if (!(chi2 >= MIN_CHI2)) return null
            val strength = 1 - (PERIOD - 1) / chi2
            for (phase in 0 until PERIOD) {
                table[phase] = 1 + strength * (counts[phase] / expected[phase] / mean - 1)
            }
            for (block in edge.indices) {
                val channel = block * PERIOD
                edge[block] = table[0]
                if (channel < FIRST_CHANNEL || channel >= LAST_CHANNEL || baseline[channel] <= MIN_BASELINE) continue
                val unitCounts = mean * baseline[channel]
                val expectedCounts = table[0] * unitCounts
                val deviation = raw[channel] - expectedCounts
                val chi2Channel = deviation * deviation / expectedCounts
                if (chi2Channel > EDGE_SIGMA * EDGE_SIGMA) {
                    val edgeStrength = 1 - EDGE_SIGMA * EDGE_SIGMA / chi2Channel
                    val width = table[0] + edgeStrength * (raw[channel] / unitCounts - table[0])
                    edge[block] = maxOf(MIN_EDGE_RATIO * table[0], minOf(MAX_EDGE_RATIO * table[0], width))
                }
            }
        }
        return Widths(table, edge)
    }

    // значение в каждом канале квадратичной аппроксимации по соседям, сам канал не учитывается
    private fun baseline(values: DoubleArray): DoubleArray {
        var s0 = 0.0
        var s2 = 0.0
        var s4 = 0.0
        for (x in -HALF_WIDTH..HALF_WIDTH) {
            if (x == 0) continue
            s0++
            s2 += x * x
            s4 += x.toDouble() * x * x * x
        }
        val determinant = s0 * s4 - s2 * s2
        val last = values.size - 1
        return DoubleArray(values.size) { i ->
            var t0 = 0.0
            var t2 = 0.0
            for (x in -HALF_WIDTH..HALF_WIDTH) {
                if (x == 0) continue
                val value = values[minOf(last, maxOf(0, i + x))]
                t0 += value
                t2 += x * x * value
            }
            (s4 * t0 - s2 * t2) / determinant
        }
    }

    private companion object {
        const val CHANNEL_COUNT = 4096
        const val PERIOD = 64
        // полуширина локальной квадратичной аппроксимации, заменяющей спектр без DNL
        const val HALF_WIDTH = 12
        const val FIRST_CHANNEL = 100
        const val LAST_CHANNEL = 4000
        const val MIN_BASELINE = 2.0
        // свёрнутый хи-квадрат (PERIOD - 1 степеней свободы, шум Пуассона), ниже которого картину не отличить от шума
        const val MIN_CHI2 = 150.0
        const val ITERATIONS = 3
        const val EDGE_SIGMA = 3.0
        const val MIN_EDGE_RATIO = 0.5
        const val MAX_EDGE_RATIO = 2.0
        const val MIN_SPREAD_WIDTH = 1e-9
    }
}
