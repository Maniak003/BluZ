package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import kotlin.math.ln
import kotlin.math.round

/**
 * Created by ed on 07,июль,2026
 */
data class HistoryCursorIsotope(
    val energy: Int,
    val name: String,
    val activity: Int,
)

class drawHistoryCursor(
    private val historyRenderer: drawHistory,
    private val cursorColorProvider: () -> Int,
    private val isotopeLookup: (Int) -> HistoryCursorIsotope,
    private val resolutionWindowProvider: () -> Int,
) {
    public var oldX: Float = 0.0f
    public var oldY: Float = 0.0f
    public var curChan: Int = 0
    public lateinit var cursorView: ImageView
    public var historyIsotopView: TextView? = null
    /** Показанный снапшот истории и калибровка активного конфига; ставятся фрагментом из state. */
    public var snapshot: SpectrumSnapshot? = null
    public var calibration: EnergyCalibration = EnergyCalibration()
    public var historyDisplayState: HistoryDisplayState = HistoryDisplayState()
    private var HSize: Int = 0
    private var VSize: Int = 0
    private lateinit var cursorBitmap: Bitmap
    private lateinit var cursorCanvas: Canvas
    public var drawCursorInit: Boolean = false
    private var Ylog: Float = 0.0f
    private var tmpCounts: Int = 0
    private var tmpEnergy: Int = 0
    private var tmpChann: Int = 0

    /** Создаёт или пересоздаёт bitmap для текущих размеров курсора.
     *  При успешной инициализации сбрасывает [oldX] / [oldY] — иначе `hideCursor` в новой
     *  ориентации стирал бы пиксели по координатам прошлой. */
    public fun init(forceRecreate: Boolean = false) {
        if (!this::cursorView.isInitialized) {
            Log.e("BluZ-BT", "cursorView not init.")
            return
        }
        // Пересоздаём bitmap при первом запуске или после изменения размеров view.
        // Иначе bitmap остаётся со старыми HSize/VSize, и курсор рисуется не на той позиции,
        // потому что новый cursorView имеет другие размеры.
        if (forceRecreate || !this::cursorBitmap.isInitialized) {
            HSize = cursorView.width
            VSize = cursorView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "History cursor HSize: $HSize, VSize: $VSize")
            } else {
                cursorBitmap = createBitmap(HSize, VSize)
                cursorCanvas = Canvas(cursorBitmap)
                drawCursorInit = true
                // Сбросим сохранённую позицию старого курсора, иначе hideCursor попытается
                // стереть пиксели по координатам прошлой ориентации экрана.
                oldX = 0.0f
                oldY = 0.0f
                cursorView.setImageBitmap(cursorBitmap)
            }
        }

        //cursorView.setImageBitmap(cursorBitmap)
    }

    /** Стирает старый курсор (вертикаль + круг + подписи) с canvas через
     *  `PorterDuff.Mode.CLEAR`. Использует сохранённые [oldX] / `Ylog` от предыдущего показа. */
    private fun hideCursor(isCalibrated: Boolean) {
        if (drawCursorInit) {
            val hCursor: Paint = Paint()
            hCursor.setXfermode(PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            hCursor.textSize = 20.0f;
            hCursor.isFilterBitmap = false;
            hCursor.isAntiAlias = false;
            hCursor.isDither = false;
            cursorCanvas.drawLine(oldX, 0.0f, oldX, VSize.toFloat(), hCursor);
            //cursorCanvas.drawLine(oldX - 5, Ylog, oldX + 5, Ylog, hCursor);
            hCursor.style = Paint.Style.STROKE;
            cursorCanvas.drawCircle(oldX, Ylog, 10.0f, hCursor)
            hCursor.style = Paint.Style.FILL;
            cursorCanvas.drawText(tmpCounts.toString(), oldX + 10, Ylog + 4, hCursor) //Erase counts text
            cursorCanvas.save()
            cursorCanvas.rotate(90f, oldX + 3, Ylog + 10 /*HSize - textVShift*/)
            if (!isCalibrated) {
                cursorCanvas.drawText(tmpEnergy.toString(),oldX + 3,Ylog + 10,  /*HSize - textVShift*/ hCursor)
            } else {
                cursorCanvas.drawText(tmpEnergy.toString() + "keV/" + tmpChann.toString(),oldX + 3,Ylog + 10,  /*HSize - textVShift*/ hCursor)
            }
            cursorCanvas.restore()
        }
    }

    /**
     * Перерисовывает курсор в новой позиции (x, y) — горизонтальная координата `x`
     * на экране, вертикальная `y` ведёт к канал-логарифм линии.
     *
     *  1. Стирает старый ([hideCursor])
     *  2. Рисует вертикаль от Y=0 до Y=[VSize]
     *  3. Вычисляет номер канала из координаты и history pan offset
     *  4. По полиному channelToEnergy (chan: Int) энергия в кэВ (если калибровка задана)
     *  5. Рисует кружок на пересечении с логарифмическим графиком + подписи
     *  6. Ищет изотоп через переданный lookup и показывает подсказку
     *
     * @param x Координата X в пикселях относительно [cursorView].
     * @param y Координата Y. Не используется напрямую — y определяется значением спектра.
     */
    public fun showCorsor(x: Float, y: Float) {
        if (drawCursorInit) {
            val calibration = calibration
            val channels = snapshot?.channels ?: 1024
            val hasCalibration = calibration.isCalibrated
            val aCursor: Paint = Paint()
            aCursor.color = cursorColorProvider()
            aCursor.textSize = 20.0f;
            aCursor.isFilterBitmap = false;
            aCursor.isAntiAlias = false;
            aCursor.isDither = false;
            hideCursor(hasCalibration)
            /* Вертикальный курсор — до низа canvas, т.е. до VSize, а не HSize */
            cursorCanvas.drawLine(x, 0.0f, x, VSize.toFloat(), aCursor);

            /* Указатель горизонтального положения */
            curChan = (x / historyRenderer.xSize + historyDisplayState.horizontalOffset).toInt()
            if (curChan > 4095) {
                curChan = 4095
            }
            if (curChan < 0) {
                curChan = 0
            }
            tmpChann = curChan
            if (!hasCalibration) {
                tmpEnergy = curChan
            } else {
                /* Пересчет канала в энергию */
                tmpEnergy = calibration.channelToEnergy(curChan, channels).toInt()
            }
            tmpCounts = historyRenderer.tmpHistoryData[curChan].toInt()
            if (historyRenderer.tmpHistoryData[curChan] != 0.0) {
                if (historyRenderer.tmpHistoryData[curChan] == 1.0) {    // Курсор по линейному графику при 0 значения логарифмического.
                    Ylog = (VSize - historyRenderer.koefLin).toFloat()
                } else {
                    Ylog = (VSize - ln(historyRenderer.tmpHistoryData[curChan]) * historyRenderer.koefLog).toFloat()
                }
            } else {
                Ylog = VSize.toFloat()
            }
            //cursorCanvas.drawLine(x - 5, Ylog, x + 5, Ylog, aCursor);
            aCursor.style = Paint.Style.STROKE;
            cursorCanvas.drawCircle(x, Ylog, 10.0f, aCursor)
            aCursor.style = Paint.Style.FILL;
            cursorCanvas.drawText(tmpCounts.toString(), x + 10, Ylog + 4, aCursor) // Counts
            cursorCanvas.withRotation(90f, x + 3, Ylog + 10 /*HSize - textVShift*/) {
                if (!hasCalibration) {
                    drawText(tmpEnergy.toString(), x + 3, Ylog + 10 /*HSize - textVShift*/, aCursor); // Energy
                } else {
                    drawText(tmpEnergy.toString() + "keV/" + tmpChann.toString(), x + 3, Ylog + 10 /*HSize - textVShift*/, aCursor); // Energy
                }
            }

            oldX = x
            oldY = y
            cursorView.setImageBitmap(cursorBitmap)

            /* Вывод данных из справочника изотопов */
            if (hasCalibration) {
                val isotope = isotopeLookup(tmpEnergy)
                if (isotope.energy == 0) {
                    historyIsotopView?.visibility = android.view.View.INVISIBLE
                    historyIsotopView?.text = ""
                } else {
                    historyIsotopView?.visibility = android.view.View.VISIBLE
                    val resolutionWindow = resolutionWindowProvider()
                    val isotopeChannel = calibration.energyToChannel(isotope.energy.toFloat(), channels)
                    val low = isotopeChannel - resolutionWindow
                    val high = isotopeChannel + resolutionWindow
                    val historyData = snapshot?.counts
                    val n = historyData?.size ?: 0
                    // Активность считается только если окно [low..high] целиком внутри спектра
                    // и в справочнике указана энергозависимая чувствительность (Activity > 0).
                    val historyTime = snapshot?.acquisitionTimeSeconds ?: 0u
                    if (historyData == null || isotope.activity == 0 || low < 0 || high >= n || historyTime == 0u) {
                        historyIsotopView?.text = historyIsotopView?.context?.getString(R.string.isotope_info, isotope.name, isotope.energy.toString())
                    } else {
                        /*
                        *   Расчитываем фоновую активность
                        *   (Y[isotopeChannel - resolutionWindow] + Y[isotopeChannel + resolutionWindow]) / 2 * 2 * resolutionWindow
                        */
                        val cntFon = resolutionWindow * (historyData[low].toInt() + historyData[high].toInt())

                        /* Получим количество импульсов в диапазоне разрешения */
                        var cntPulse: Int = 0
                        for (ixCh in low .. high) {
                            cntPulse += historyData[ixCh].toInt()
                        }
                        /* Расчет активности */
                        cntPulse -= cntFon
                        var activ: Float = isotope.activity.toFloat() * cntPulse / historyTime.toFloat()
                        if (activ < 0.0f) {     // Да, такое может быть из-за не правильного расчета фона
                            activ = 0.0f
                        }
                        historyIsotopView?.text = historyIsotopView?.context?.getString(R.string.isotope_info_activity, isotope.name, isotope.energy.toString(), round(activ).toString())
                    }
                }
            } else {
                // Калибровки нет — справочник не имеет смысла, скрываем подсказку.
                historyIsotopView?.visibility = android.view.View.INVISIBLE
            }

        } else {
            init()
        }
    }
}