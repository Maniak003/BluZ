package ru.starline.bluz

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Кольцевой буфер строк спектрограммы: каждая строка — дельта спектра между кадрами,
 * свёрнутая до [COLS] колонок. Владелец — [AppViewModel]; в [AppUiState] буфер не кладётся,
 * потому что изменяется на каждый кадр. Пишется и читается в главном потоке.
 *
 * Память (около 16 МБ) выделяется при первой записи, то есть только если спектрограмму включали.
 */
class SpectrogramBuffer {
    private var data: Array<DoubleArray>? = null
    private val _updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Сигнал о записи новой строки; сами данные читаются через [get], [index] и [count]. */
    val updates: SharedFlow<Unit> = _updates

    /** Индекс строки, в которую будет записана следующая. */
    var index: Int = 0
        private set

    /** Сколько строк записано в кольцо (не больше [ROWS]). */
    var count: Int = 0
        private set

    operator fun get(row: Int, col: Int): Double = data?.get(row)?.get(col) ?: 0.0

    /** Записывает строку: [delta], свёрнутая до [COLS] колонок, каналы до [rejectedChannels] не суммируются. */
    fun write(delta: ImmutableDoubleSeries, rejectedChannels: Int) {
        val buffer = data ?: Array(ROWS) { DoubleArray(COLS) }.also { data = it }
        val convert1024 = when (delta.size) {
            2048 -> 2
            4096 -> 4
            else -> 1
        }
        var summChan = 0.0
        for (channel in 0 until delta.size) {
            if (channel > rejectedChannels) {
                summChan += delta[channel]
            }
            if (channel % convert1024 == 0) {
                buffer[index][channel / convert1024] = summChan
                summChan = 0.0
            }
        }
        index++
        if (count < ROWS) count++
        if (index >= ROWS) {
            index = 0
        }
        _updates.tryEmit(Unit)
    }

    companion object {
        const val ROWS = 2048
        const val COLS = 1024
    }
}
