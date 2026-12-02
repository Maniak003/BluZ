package ru.starline.bluz

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.ln

internal data class SpectrumPlotScale(
    val linear: Double,
    val logarithmic: Double,
    val xSize: Double
)

internal data class SpectrumPlotSeries(
    val data: DoubleArray,
    val linearColor: Int,
    val logarithmicColor: Int
)

internal data class SpectrumPlotRequest(
    val spectrum: SpectrumPlotSeries,
    val background: SpectrumPlotSeries,
    val resolution: Int,
    val canvasWidth: Int,
    val canvasHeight: Int,
    val zoom: Float,
    val xPosition: Float,
    val rejectChannels: Int,
    val graphType: Int,
    val onChannelRendered: ((Int, Int, Float, Float) -> Unit)? = null
)

internal object SpectrumPlotRenderer {
    val emptyBackgroundData = DoubleArray(0)

    private fun strokeWidthForResolution(resolution: Int): Float = when (resolution) {
        2048 -> 2f
        4096 -> 1f
        else -> 3f
    }

    fun render(canvas: Canvas, request: SpectrumPlotRequest): SpectrumPlotScale {
        val channelCount = minOf(request.resolution, request.spectrum.data.size)
        val xSize = request.canvasWidth.toDouble() / request.resolution * request.zoom
        val strokeWidth = strokeWidthForResolution(request.resolution)
        val spectrumLinearPaint = createPaint(request.spectrum.linearColor, strokeWidth)
        val spectrumLogarithmicPaint = createPaint(request.spectrum.logarithmicColor, strokeWidth)
        var maximum = 0.0
        for (channel in request.rejectChannels until channelCount) {
            if (request.spectrum.data[channel] > maximum) maximum = request.spectrum.data[channel]
        }

        val linearScale = request.canvasHeight / maximum
        val logarithmicScale = request.canvasHeight / ln(1.0 + maximum)
        val backgroundChannelCount = minOf(request.resolution, request.background.data.size)
        if (backgroundChannelCount > 0) {
            val backgroundLinearPaint = createPaint(request.background.linearColor, strokeWidth + 1f)
            val backgroundLogarithmicPaint = createPaint(request.background.logarithmicColor, strokeWidth + 1f)
            drawSeries(
                canvas,
                request.background.data,
                backgroundChannelCount,
                request.canvasHeight,
                xSize,
                request.xPosition,
                request.graphType,
                linearScale,
                logarithmicScale,
                backgroundLinearPaint,
                backgroundLogarithmicPaint
            )
        }

        drawSeries(
            canvas,
            request.spectrum.data,
            channelCount,
            request.canvasHeight,
            xSize,
            request.xPosition,
            request.graphType,
            linearScale,
            logarithmicScale,
            spectrumLinearPaint,
            spectrumLogarithmicPaint,
            request.onChannelRendered
        )

        return SpectrumPlotScale(linearScale, logarithmicScale, xSize)
    }

    private fun createPaint(color: Int, strokeWidth: Float) = Paint().apply {
        this.color = color
        this.strokeWidth = strokeWidth
    }

    private fun drawSeries(
        canvas: Canvas,
        data: DoubleArray,
        channelCount: Int,
        canvasHeight: Int,
        xSize: Double,
        xPosition: Float,
        graphType: Int,
        linearScale: Double,
        logarithmicScale: Double,
        paintLinear: Paint,
        paintLogarithmic: Paint,
        onChannelRendered: ((Int, Int, Float, Float) -> Unit)? = null
    ) {
        var previousLinearY = canvasHeight.toDouble()
        var previousLogarithmicY = canvasHeight.toDouble()
        var previousX = 0.0

        for (channel in 0 until channelCount) {
            val sourceChannel = (channel + xPosition).toInt().coerceAtMost(channelCount - 1)
            val linearY = (canvasHeight - data[sourceChannel] * linearScale).toFloat()
            val logarithmicY = if (data[sourceChannel] != 0.0) {
                (canvasHeight - ln(1.0 + data[sourceChannel]) * logarithmicScale).toFloat()
            } else {
                canvasHeight.toFloat()
            }

            if (graphType == 0) {
                if (!(previousLinearY == canvasHeight.toDouble() && data[sourceChannel] == 0.0)) {
                    canvas.drawLine(
                        (previousX * xSize).toFloat(),
                        previousLinearY.toFloat(),
                        (channel * xSize).toFloat(),
                        linearY,
                        paintLinear
                    )
                }
                if (!(previousLogarithmicY == canvasHeight.toDouble() && logarithmicY == canvasHeight.toFloat())) {
                    canvas.drawLine(
                        (previousX * xSize).toFloat(),
                        previousLogarithmicY.toFloat(),
                        (channel * xSize).toFloat(),
                        logarithmicY,
                        paintLogarithmic
                    )
                }
            } else {
                canvas.drawLine(
                    (channel * xSize).toFloat(),
                    linearY,
                    (channel * xSize).toFloat(),
                    canvasHeight.toFloat(),
                    paintLinear
                )
                canvas.drawLine(
                    (channel * xSize).toFloat(),
                    logarithmicY,
                    (channel * xSize).toFloat(),
                    canvasHeight.toFloat(),
                    paintLogarithmic
                )
            }

            onChannelRendered?.invoke(
                channel,
                sourceChannel,
                (channel * xSize).toFloat(),
                logarithmicY
            )
            previousLinearY = linearY.toDouble()
            previousLogarithmicY = logarithmicY.toDouble()
            previousX = channel.toDouble()
        }
    }
}