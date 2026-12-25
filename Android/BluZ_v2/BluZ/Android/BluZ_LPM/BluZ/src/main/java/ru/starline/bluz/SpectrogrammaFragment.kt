package ru.starline.bluz

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.doOnLayout // <-- Не забудьте этот импорт
import androidx.core.view.doOnNextLayout
import androidx.fragment.app.Fragment
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/**
 * Created by ed on 02,ноябрь,2026
 */
class SpectrogrammaFragment : Fragment() {
    // Переменные для хранения координат
    private var isSelecting = false
    private var isSelectingCursor = false
    private var hSize: Int = 0
    private var vSize: Int = 0
    private var deltaVsise: Int = 0
    private var deltaHsise: Int = 0
    private var cursorDeltaVsise: Int = 0
    private var cursorDeltaHsise: Int = 0
    private var selectionCursorDeltaStartX: Float = 0f
    private var selectionCursorDeltaEndX: Float = 0f
    private var selectionCursorStartY: Float = 0f
    private var selectionCursorEndY: Float = 0f

/*
    override fun onResume() {
        super.onResume()

        // Повторная инициализация после того, как Fragment стал видимым
        GO.deltaSpectrViewCursor.post {
            if (GO.deltaSpectrViewCursor.width > 0 && GO.deltaSpectrViewCursor.height > 0) {
                cursorDeltaHsise = GO.deltaSpectrViewCursor.width
                cursorDeltaVsise = GO.deltaSpectrViewCursor.height
                GO.drawSG.initCursorDelta(cursorDeltaHsise, cursorDeltaVsise)
                Log.i("BluZ-BT", "Re-init cursor delta in onResume: ${cursorDeltaHsise}x${cursorDeltaVsise}")
            }
        }
    }
*/

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.sgram_layout, container, false)

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        //Log.i("BluZ-BT", "Spectrogramma create.")
        val btnStartSGram: ImageButton = view.findViewById(R.id.btnStartSpectrogram)
        val btnClearSgram: ImageButton = view.findViewById(R.id.btnClearSgram)
        GO.sGramView = view.findViewById(R.id.sGrammaView)
        GO.sGramRowText = view.findViewById(R.id.countRows)
        GO.sGrammTextCounter = view.findViewById(R.id.textCounterSG)
        GO.sGrammCursorView = view.findViewById(R.id.sGramCursorView)
        GO.deltaSpectrViewCursor = view.findViewById(R.id.deltaSpectrViewCursor)
        GO.deltaSpectrView = view.findViewById(R.id.deltaSpectrView)
        GO.sGramStartTimeText = view.findViewById(R.id.textSGramStart)
        val running = GO.drawSPECTER.spectrogramActive
        btnStartSGram.setImageResource(if (running) R.drawable.ic_bz_stop else R.drawable.ic_bz_play)
        btnStartSGram.background = ContextCompat.getDrawable(
            view.context,
            if (running) R.drawable.bg_bz_circle_danger else R.drawable.bg_bz_circle_accent
        )

        val linePaintStart = Paint().apply {
            color = Color.RED
            strokeWidth = 3f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

        val linePaintEnd = Paint().apply {
            color = Color.GREEN
            strokeWidth = 3f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

        /* Управление курсором на спекрте дельты */
        @SuppressLint("ClickableViewAccessibility")
        GO.deltaSpectrViewCursor.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    selectionCursorDeltaStartX = event.x
                    selectionCursorDeltaEndX = event.x
                    GO.drawSG.deltaCursorCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    //GO.deltaCursorStartIdx = (1024f / view.width.toFloat() * selectionCursorDeltaStartX).toInt()
                    isSelectingCursor = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isSelectingCursor) {
                        selectionCursorDeltaEndX =  event.x
                        selectionCursorDeltaEndX = selectionCursorDeltaEndX.coerceIn(0f, view.width.toFloat())
                        GO.drawSG.deltaCursorCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        GO.drawSG.deltaCursorCanvas.drawLine(selectionCursorDeltaStartX,0f,selectionCursorDeltaStartX,GO.drawSG.deltaCursorCanvas.height.toFloat(),linePaintStart)
                        GO.drawSG.deltaCursorCanvas.drawLine(selectionCursorDeltaEndX,0f,selectionCursorDeltaEndX,GO.drawSG.deltaCursorCanvas.height.toFloat(),linePaintStart)
                        //GO.deltaCursorEndIdx = (1024f / view.width.toFloat() * selectionCursorDeltaEndX).toInt()
                        GO.deltaSpectrViewCursor.invalidate()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    if (isSelectingCursor) {
                        isSelectingCursor = false
                        val isClick = abs(selectionCursorDeltaStartX - selectionCursorDeltaEndX) < 10f
                        if (isClick) {
                            selectionCursorDeltaStartX = 0f
                            selectionCursorDeltaEndX = 0f
                            GO.deltaCursorEndIdx = -1
                            GO.deltaCursorStartIdx = 0
                            GO.drawSG.deltaCursorCanvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
                        } else {
                            GO.deltaCursorEndIdx = (1024f / view.width.toFloat() * selectionCursorDeltaEndX).toInt()
                            GO.deltaCursorStartIdx = (1024f / view.width.toFloat() * selectionCursorDeltaStartX).toInt()
                        }
                        GO.deltaSpectrViewCursor.invalidate()
                        GO.drawSG.drawDeltaSpecter()
                        //Log.d("BluZ-BT", "UP Start: ${GO.deltaCursorStartIdx} End: ${GO.deltaCursorEndIdx}")
                    }
                    true
                }
                else -> false
            }
        }

        /*
        GO.deltaSpectrViewCursor.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    GO.deltaSpectrViewCursor.viewTreeObserver.removeOnGlobalLayoutListener(this)

                    cursorDeltaHsise = GO.deltaSpectrViewCursor.width
                    cursorDeltaVsise = GO.deltaSpectrViewCursor.height

                    if (cursorDeltaHsise == 0 || cursorDeltaVsise == 0) {
                        Log.e("BluZ-BT", "Delta HSize: $cursorDeltaHsise, VSize: $cursorDeltaVsise")
                        return
                    }

                    Log.i("BluZ-BT", "Delta HSize: $cursorDeltaHsise, VSize: $cursorDeltaVsise")

                    if (!GO.drawSGinit) {
                        GO.drawSG = drawSGramm()
                        GO.drawSG.initCursorDelta(cursorDeltaHsise, cursorDeltaVsise)
                    } else {
                        GO.drawSG.initCursorDelta(cursorDeltaHsise, cursorDeltaVsise)
                    }
                }
            }
        )
*/
        /* Управление курсором на спектрограмме */
        @SuppressLint("ClickableViewAccessibility")
        GO.sGrammCursorView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    GO.drawSG.sGramCursorCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    // 1. Касание: запоминаем стартовую координату
                    selectionCursorStartY = event.y
                    selectionCursorEndY = event.y
                    isSelecting = true
                    //GO.drawSG.sGramCursorCanvas.drawLine(0f,GO.selectionCursorStartY,GO.drawSG.sGramCursorCanvas.width.toFloat(),GO.selectionCursorStartY,linePaintStart)
                    //GO.sGrammCursorView.invalidate()
                    if (GO.drawSPECTER.sGrammIndex == 0) {
                        GO.deltaStartIdx = 0
                    } else {
                        GO.deltaStartIdx = (GO.drawSPECTER.sGrammIndex.toFloat() / GO.drawSG.vSize.toFloat() * selectionCursorStartY).toInt()
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    // Движение: обновляем конечную координату
                    if (isSelecting) {
                        selectionCursorEndY = event.y

                        // Ограничиваем координаты границами View (на всякий случай)
                        selectionCursorEndY = selectionCursorEndY.coerceIn(0f, view.height.toFloat())
                        GO.drawSG.sGramCursorCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        GO.drawSG.sGramCursorCanvas.drawLine(0f, selectionCursorStartY,GO.drawSG.sGramCursorCanvas.width.toFloat(),selectionCursorStartY,linePaintStart)
                        GO.drawSG.sGramCursorCanvas.drawLine(0f,selectionCursorEndY,GO.drawSG.sGramCursorCanvas.width.toFloat(),selectionCursorEndY,linePaintStart)
                        GO.sGrammCursorView.invalidate()
                        if (GO.drawSPECTER.sGrammIndex == 0) {
                            GO.deltaEndIdx = 0
                        } else {
                            GO.deltaEndIdx = (GO.drawSPECTER.sGrammIndex.toFloat()  / GO.drawSG.vSize.toFloat() * selectionCursorEndY).toInt()
                        }
                        GO.drawSG.drawDeltaSpecter()
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    // 3. Отпускание (или отмена): фиксируем результат
                    if (isSelecting) {
                        selectionCursorEndY = event.y.coerceIn(0f, view.height.toFloat())
                        isSelecting = false
                        val isClick = abs(selectionCursorStartY - selectionCursorEndY) < 10f
                        if (isClick) {
                            selectionCursorStartY = 0f
                            selectionCursorEndY = 0f
                            GO.deltaStartIdx = 0
                            GO.deltaEndIdx = 0
                            GO.drawSG.sGramCursorCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        } else {
                            //GO.drawSG.sGramCursorCanvas.drawLine(0f,GO.selectionCursorEndY,GO.drawSG.sGramCursorCanvas.width.toFloat(),GO.selectionCursorEndY,linePaintEnd)
                            if (GO.drawSPECTER.sGrammIndex == 0) {
                                GO.deltaEndIdx = 0
                            } else {
                                GO.deltaEndIdx = (GO.drawSPECTER.sGrammIndex.toFloat() / GO.drawSG.vSize.toFloat() * selectionCursorEndY).toInt()
                            }
                        }
                        GO.sGrammCursorView.invalidate()
                        GO.drawSG.drawDeltaSpecter()
                    }
                    true
                }

                else -> {
                    Log.d("Touch", "Other event: ${event.actionMasked}")
                    false
                }
            }
        }

        GO.sGrammCursorView.isClickable = true
        GO.sGrammCursorView.isFocusable = true

        /* Кнопка обнуления спектрограммы */
        btnClearSgram.setOnClickListener {
            GO.drawSPECTER.sGrammIndex = 0
            for (ii: Int in GO.deltaSPCT.indices) {
                GO.deltaSPCT[ii] = 0.0
            }
            GO.startTimeSGram = System.currentTimeMillis()
            GO.drawSG.drawDeltaSpecter()
            GO.drawSG.redraw()
        }

        /* Запуск набора спектрограммы */
        btnStartSGram.setOnClickListener {
            GO.drawSPECTER.spectrogramActive = ! GO.drawSPECTER.spectrogramActive
            val running = GO.drawSPECTER.spectrogramActive
            btnStartSGram.setImageResource(if (running) R.drawable.ic_bz_stop else R.drawable.ic_bz_play)
            btnStartSGram.background = ContextCompat.getDrawable(
                view.context,
                if (running) R.drawable.bg_bz_circle_danger else R.drawable.bg_bz_circle_accent
            )
            if (running) {
                GO.startTimeSGram = System.currentTimeMillis()
            } else {
                GO.startTimeSGram = 0
            }
        }

        /* Инициализация курсора для дельты спектра */
        GO.deltaSpectrViewCursor.doOnNextLayout { imageView ->
            cursorDeltaHsise = imageView.width
            cursorDeltaVsise = imageView.height
            if (cursorDeltaHsise == 0 || cursorDeltaVsise == 0) {
                Log.e("BluZ-BT", "Delta HSize: $cursorDeltaHsise, VSize: $cursorDeltaVsise")
                return@doOnNextLayout
            }
            Log.i("BluZ-BT", "Delta HSize: $cursorDeltaHsise, VSize: $cursorDeltaVsise")
            if (! GO.drawSGinit) {
                GO.drawSG = drawSGramm()
                GO.drawSG.initCursorDelta(cursorDeltaHsise, cursorDeltaVsise)
            } else {
                GO.drawSG.initCursorDelta(cursorDeltaHsise, cursorDeltaVsise)
            }
        }

        /* Инициализация спектра для отображения дельты */
        GO.deltaSpectrView.doOnNextLayout { imageView ->
            deltaHsise = imageView.width
            deltaVsise = imageView.height

            if (deltaHsise == 0 || deltaVsise == 0) {
                Log.e("BluZ-BT", "Delta HSize: $deltaHsise, VSize: $deltaVsise")
                return@doOnNextLayout
            }

            if (! GO.drawSGinit) {
                GO.drawSG = drawSGramm()
                GO.drawSG.initDelta(deltaHsise, deltaVsise)
            } else {
                GO.drawSG.initDelta(deltaHsise, deltaVsise)
            }
            GO.drawSG.drawDeltaSpecter()
        }

        // doOnLayout выполнится, когда у sGramView появятся реальные размеры
        GO.sGramView.doOnNextLayout { imageView ->
            hSize = imageView.width
            vSize = imageView.height

            if (hSize == 0 || vSize == 0) {
                Log.e("BluZ-BT", "Spectrogramm HSize: $hSize, VSize: $vSize")
                return@doOnNextLayout
            }

            if (! GO.drawSGinit) {
                GO.drawSG = drawSGramm()
                GO.drawSG.init(hSize, vSize)
            } else {
                GO.drawSG.init(hSize, vSize)
            }
            GO.drawSG.redraw()

            // Принудительно обновляем ImageView, чтобы отрисовка сразу отобразилась
            imageView.invalidate()
        }

    }
}