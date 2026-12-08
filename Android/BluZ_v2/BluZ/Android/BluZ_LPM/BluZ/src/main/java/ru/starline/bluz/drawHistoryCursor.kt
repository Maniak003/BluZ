package ru.starline.bluz

/**
 * Created by ed on 07,июль,2026
 *
 * Overlay-курсор поверх истории. Вся логика — в [drawCursorBase]; здесь источник данных
 * [drawHistory] и горизонтальное смещение прокрутки.
 */
class drawHistoryCursor(
    private val historyRenderer: drawHistory,
    cursorColorProvider: () -> Int,
    isotopeLookup: (Int) -> HistoryCursorIsotope,
    resolutionWindowProvider: () -> Int,
) : drawCursorBase(cursorColorProvider, isotopeLookup, resolutionWindowProvider) {
    public var historyDisplayState: HistoryDisplayState = HistoryDisplayState()

    override val data: DoubleArray get() = historyRenderer.tmpHistoryData
    override val xSize: Double get() = historyRenderer.xSize
    override val koefLog: Double get() = historyRenderer.koefLog
    override val koefLin: Double get() = historyRenderer.koefLin
    override val channelOffset: Double get() = historyDisplayState.horizontalOffset.toDouble()
}
