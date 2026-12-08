package ru.starline.bluz

/**
 * Overlay-курсор поверх спектра. Вся логика отрисовки, поиска изотопа и расчёта активности —
 * в [drawCursorBase]; здесь только источник данных и геометрия [drawSpecter].
 */
class drawCursor(
    private val spectrumRenderer: drawSpecter,
    cursorColorProvider: () -> Int,
    isotopeLookup: (Int) -> HistoryCursorIsotope,
    resolutionWindowProvider: () -> Int,
) : drawCursorBase(cursorColorProvider, isotopeLookup, resolutionWindowProvider) {
    override val data: DoubleArray get() = spectrumRenderer.tmpSpecterData
    override val xSize: Double get() = spectrumRenderer.xSize
    override val koefLog: Double get() = spectrumRenderer.koefLog
    override val koefLin: Double get() = spectrumRenderer.koefLin
}
