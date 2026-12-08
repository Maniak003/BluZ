package ru.starline.bluz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
import java.lang.Math.log
import kotlin.math.ln
import kotlin.math.round
import androidx.core.graphics.withRotation
import androidx.core.graphics.createBitmap

/**
 * Overlay-курсор поверх спектра. Рисует вертикальную линию, кружок на пересечении с
 * логарифмическим графиком, подпись «keV/channel», и опциональную информацию об изотопе
 * (если задана калибровка).
 *
 * **Отдельный bitmap** [cursorBitmap] над [drawSpecter.specBitmap] — позволяет стирать
 * курсор без перерисовки спектра. Стирание — `PorterDuff.Mode.CLEAR` в [hideCursor].
 *
 * **Поиск изотопа.** При наличии калибровки ([showCorsor]
 * видит `pA != 0.0f && pB != 0f && pC != 0f` у калькулятора энергии):
 *  1. Канал курсора → энергия по полиному channelToEnergy(chan: Int)
 *  2. `isotopeLookup` ищет ближайший по энергии в справочнике 47 изотопов
 *  3. Если найден — заполняет [isotopeInfoView] подсказкой
 *  4. Если в справочнике указана `Activity > 0` и канал не у края массива → расчёт активности
 *     по площади пика минус фоновая по краям окна шириной `realResolution`
 *
 * **Guard на out-of-bounds** при расчёте активности: проверяется `low >= 0 && high < n`,
 * иначе показывается только название и энергия без `Бк`.
 *
 * **Пересоздание bitmap при повороте** — [init] с `forceRecreate = true` из `OnGlobalLayoutListener`
 * после получения новых размеров `cursorView`.
 */
class drawCursor(
    private val spectrumRenderer: drawSpecter,
    private val cursorColorProvider: () -> Int,
    private val isotopeLookup: (Int) -> HistoryCursorIsotope,
    private val resolutionWindowProvider: () -> Int,
) {
    public var oldX: Float = 0.0f
    public var oldY: Float = 0.0f
    public var curChan: Int = 0
    public lateinit var cursorView: ImageView
    public var isotopeInfoView: TextView? = null
    /** Показанный снапшот живого спектра и калибровка активного конфига; ставятся фрагментом из state. */
    public var snapshot: SpectrumSnapshot? = null
    public var calibration: EnergyCalibration = EnergyCalibration()
    private var HSize: Int = 0
    private var VSize: Int = 0
    private lateinit var cursorBitmap: Bitmap
    private lateinit var cursorCanvas: Canvas
    public var drawCursorInit: Boolean = false
    private var Ylog: Float = 0.0f
    private var tmpCounts: Int = 0
    private var tmpEnergy: Int = 0
    private var tmpChann: Int = 0

    /** Создаёт (или пересоздаёт при `forceRecreate`) [cursorBitmap].
     *  При успешной инициализации сбрасывает [oldX] / [oldY] — иначе `hideCursor` в новой
     *  ориентации стирал бы пиксели по координатам прошлой. */
    public fun init(forceRecreate: Boolean = false) {
        if (!this::cursorView.isInitialized) {
            Log.e("BluZ-BT", "cursorView not init.")
            return
        }
        // Пересоздаём bitmap при первом запуске или после поворота экрана.
        // Иначе bitmap остаётся со старыми HSize/VSize, и курсор рисуется не на той позиции,
        // потому что новый cursorView имеет другие размеры.
        if (forceRecreate || !this::cursorBitmap.isInitialized || cursorView.width != HSize || cursorView.height != VSize) {
            HSize = cursorView.width
            VSize = cursorView.height
            if ((HSize == 0) or (VSize == 0)) {
                Log.e("BluZ-BT", "Cursor HSize: $HSize, VSize: $VSize")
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
    private fun hideCursor() {
        if (drawCursorInit) {
            val hCursor: Paint = Paint()
            //hCursor.color = GO.ColorEraseCursor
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
            if(!calibration.isCalibrated) {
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
     *  3. Вычисляет номер канала: `(x / xSize).toInt()` (горизонтального смещения нет: `GO.xPosition` никогда не записывался)
     *  4. По полиному channelToEnergy (chan: Int) энергия в кэВ (если калибровка задана)
     *  5. Рисует кружок на пересечении с логарифмическим графиком + подписи
    *  6. Ищет изотоп в справочнике через `isotopeLookup` → подсказка в [isotopeInfoView]
     *
     * @param x Координата X в пикселях относительно [cursorView].
     * @param y Координата Y. Не используется напрямую — y определяется значением спектра.
     */
    public fun showCorsor(x: Float, y: Float) {
        if (drawCursorInit) {
            val aCursor: Paint = Paint()
            aCursor.color = cursorColorProvider()
            val calibration = calibration
            val channels = snapshot?.channels ?: 1024
            val resolutionWindow = resolutionWindowProvider()
            aCursor.textSize = 20.0f;
            aCursor.isFilterBitmap = false;
            aCursor.isAntiAlias = false;
            aCursor.isDither = false;
            hideCursor()
            /* Вертикальный курсор — до низа canvas, т.е. до VSize, а не HSize */
            cursorCanvas.drawLine(x, 0.0f, x, VSize.toFloat(), aCursor);

            /* Указатель горизонтального положения */
            curChan = (x / spectrumRenderer.xSize).toInt()
            if (curChan > 4095) {
                curChan = 4095
            }
            if (curChan < 0) {
                curChan = 0
            }
            tmpChann = curChan
            if (!calibration.isCalibrated) {
                tmpEnergy = curChan
            } else {
                /* Пересчет канала в энергию */
                tmpEnergy = calibration.channelToEnergy(curChan, channels).toInt()
            }
            tmpCounts = spectrumRenderer.tmpSpecterData[curChan].toInt()
            if (spectrumRenderer.tmpSpecterData[curChan] != 0.0) {
                if (spectrumRenderer.tmpSpecterData[curChan] == 1.0) {    // Курсор по линейному графику при 0 значения логарифмического.
                    Ylog = (VSize - spectrumRenderer.koefLin).toFloat()
                } else {
                    Ylog = (VSize - ln(spectrumRenderer.tmpSpecterData[curChan]) * spectrumRenderer.koefLog).toFloat()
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
                if (!calibration.isCalibrated) {
                    drawText(tmpEnergy.toString(), x + 3, Ylog + 10 /*HSize - textVShift*/, aCursor); // Energy
                } else {
                    drawText(tmpEnergy.toString() + "keV/" + tmpChann.toString(), x + 3, Ylog + 10 /*HSize - textVShift*/, aCursor); // Energy
                }
            }

            oldX = x
            oldY = y
            cursorView.setImageBitmap(cursorBitmap)

            /* Вывод данных из справочника изотопов */
            if(calibration.isCalibrated) {      // Имеет смысл только при наличии коэффициентов полинома
                val isotop = isotopeLookup(tmpEnergy)
                if (isotop.energy == 0) {   // Изотоп в справочнике не найден
                    isotopeInfoView?.visibility = android.view.View.INVISIBLE
                    isotopeInfoView?.text = ""
                } else {
                    isotopeInfoView?.visibility = android.view.View.VISIBLE
                    val isotopChannel = calibration.energyToChannel(isotop.energy.toFloat(), channels)
                    val low = isotopChannel - resolutionWindow
                    val high = isotopChannel + resolutionWindow
                    val counts = snapshot?.counts
                    val n = counts?.size ?: 0
                    val spectrometerTimeSeconds = snapshot?.acquisitionTimeSeconds ?: 0u
                    // Активность считается только если окно [low..high] целиком внутри спектра
                    // и в справочнике указана энергозависимая чувствительность (Activity > 0).
                    if (counts == null || isotop.activity == 0 || low < 0 || high >= n) {
                        isotopeInfoView?.text = cursorView.context.getString(R.string.isotope_info, isotop.name, isotop.energy.toString())
                    } else {
                        /*
                        *   Расчитываем фоновую активность
                        *   (Y[isotopChannel - resolutionWindow] + Y[isotopChannel + resolutionWindow]) / 2 * 2 * resolutionWindow
                        */
                        var cntFon : Int = resolutionWindow * (counts[low].toInt() + counts[high].toInt())

                        /* Получим количество импульсов в диапазоне разрешения */
                        var cntPulse: Int = 0
                        for (ixCh in low .. high) {
                            cntPulse += counts[ixCh].toInt()
                        }
                        /* Расчет активности */
                        cntPulse -= cntFon
                        var activ: Float = isotop.activity.toFloat() * cntPulse / spectrometerTimeSeconds.toFloat()
                        if (activ < 0.0f) {     // Да, такое может быть из-за не правильного расчета фона
                            activ = 0.0f
                        }
                        isotopeInfoView?.text = cursorView.context.getString(R.string.isotope_info_activity, isotop.name, isotop.energy.toString(), round(activ).toString())
                    }
                }
            } else {
                // Калибровки нет — справочник не имеет смысла, скрываем подсказку.
                isotopeInfoView?.visibility = android.view.View.INVISIBLE
            }

        } else {
            init()
        }
    }
}