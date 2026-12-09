package ru.starline.bluz

/**
 * Состояние жеста двумя пальцами (pinch-zoom по X + pan) для спектра и истории.
 *
 * Расстояние между пальцами считается со знаком, зафиксированным в начале жеста: после
 * перекрещивания оно отрицательное и приводится к [minDist]. Когда расстояние упёрлось в минимум
 * (пальцы сведены или перекрещены), зум сразу 1.0, иначе масштабируется по отношению расстояний.
 */
class PinchTracker {
    private var lastDist = 0f
    private var sign = 0f
    private var xPos = 0f

    class Step(
        /** Сдвиг первого пальца по X с прошлого кадра (null - первый кадр жеста) */
        val panDelta: Float?,
        private val atMin: Boolean,
        private val factor: Float?,
    ) {
        /** Новый зум для текущего [current] (в пределах 1..5) или null, если менять рано. */
        fun zoom(current: Float): Float? = when {
            factor == null -> null
            atMin -> 1f
            else -> (current * factor).coerceIn(1f, 5f)
        }
    }

    /** Один палец или жест закончен - сбросить состояние */
    fun reset() {
        lastDist = 0f
        sign = 0f
        xPos = 0f
    }

    fun update(x1: Float, x2: Float, minDist: Float): Step {
        if (sign == 0f) sign = if (x1 >= x2) 1f else -1f
        val dist = ((x1 - x2) * sign * kotlin.math.sqrt(2f)).coerceAtLeast(minDist)
        val step = Step(
            panDelta = if (xPos > 0) xPos - x1 else null,
            atMin = dist <= minDist,
            factor = if (lastDist > 0) dist / lastDist else null,
        )
        lastDist = dist
        xPos = x1
        return step
    }

    companion object {
        /** Минимальное расстояние между пальцами (dp) */
        const val MIN_DIST_DP = 10f
    }
}
