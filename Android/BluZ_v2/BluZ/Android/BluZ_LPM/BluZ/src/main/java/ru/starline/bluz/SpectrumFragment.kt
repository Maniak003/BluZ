package ru.starline.bluz

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Главная вкладка с гамма-спектром и накопленным историческим спектром.
 *
 * **Layout:** `spectr_layout.xml` (portrait), `layout-land/spectr_layout.xml` (landscape).
 *
 * **Структура:**
 *  - Title row: state-backed spectrum subtitle + «Гамма-спектр»/«История» +
 *    кнопки Save / Start-Stop (в title row, не внизу)
 *  - Hero readouts: МОЩНОСТЬ ДОЗЫ / СРЕДНЯЯ (или CPS если коэф `propCPS2UR == 0`)
 *  - Chart card — FrameLayout с тремя ImageView в стеке:
 *    - `specterView` ([drawSpecter] canvas) — VISIBLE на странице 0
 *    - `historyView` ([drawHistory] canvas) — VISIBLE на странице 1
 *    - `cursorView` ([drawCursor] overlay) — VISIBLE на странице 0, GONE на 1
 *  - Toolbar внутри chart card: SMA / MEDIAN / MLEM / Calibrate / Confirm / Clear
 *  - **Нижний swipe-pager** [androidx.viewpager2.widget.ViewPager2] — две страницы:
 *    - `bz_spec_bottom_meas.xml` — таймер измерения + подсказка
 *    - `bz_spec_bottom_history.xml` — Integral / Ср.CPS + Load/Save/Clear history
 *
 * **Touch на cursorView:**
 *  - 1 палец: перемещение курсора → [drawCursor.showCorsor]
 *  - 2 пальца: pinch-zoom (xZoom 1..5), pan (xPosition)
 *
 * **Калибровка:** кнопка `buttonCalibrate` → пользователь тапает 3 пика → вводит реальные
 * энергии → [Mtrx.sysEq] решает систему 3 уравнений, получает A, B, C коэффициенты полинома.
 *
 * **Page change callback** в onViewCreated синхронизирует видимость элементов chart card
 * при swipe нижнего pager (см. `pager.registerOnPageChangeCallback`).
 *
 * **Привязка View** в onViewCreated, обнуление в onDestroyView — обязательно (все
 * View-ссылки привязываются локально и освобождаются в `onDestroyView`.
 */
class SpectrumFragment : Fragment() {

    private val app: App
        get() = requireActivity().application as App
    private val spectrumRenderer: drawSpecter
        get() = app.spectrumRenderer
    private val cursorRenderer: drawCursor
        get() = app.cursorRenderer
    private val historyRenderer: drawHistory
        get() = app.historyRenderer
    private val historyCursorRenderer: drawHistoryCursor
        get() = app.historyCursorRenderer
    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }
    private var currentScaleX = 1f
    private var lastRenderedLiveRevision: Long? = null
    private var dnlCheckbox: CheckBox? = null
    private var smaCheckbox: CheckBox? = null
    private var markerCheckbox: CheckBox? = null
    private var syncingSpectrumControls = false
    private var spectrumDoseValue: TextView? = null
    private var spectrumAverageValue: TextView? = null
    private var spectrumDoseUnit: TextView? = null
    private var spectrumAverageUnit: TextView? = null
    private var spectrumPulseCount: TextView? = null
    private var saveSpectrumButton: ImageButton? = null
    private var spectrometerButton: ImageButton? = null
    private var clearSpectrumButton: ImageButton? = null
    private var spectrumSubtitle: TextView? = null
    private var isotopeInfoView: TextView? = null
    private var drawnKey: List<Any?>? = null
    private lateinit var btnCalibrate: Button
    private lateinit var btnConfirmCalibrate: Button

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.spectr_layout, container, false)

    override fun onResume() {
        super.onResume()
        /* Bitmap пересоздаётся здесь, первую отрисовку делает коллектор state (он стартует на RESUMED) */
        spectrumRenderer.init(forceRecreate = true)
        drawnKey = null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        /* Фрагмент рисует только пока виден; при каждом открытии первый state даёт одну отрисовку */
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                appViewModel.state.collect { state ->
                    renderSpectrumReadouts(state)
                    cursorRenderer.spectrometerTimeSeconds = state.measurements.liveSpectrum?.acquisitionTimeSeconds ?: 0u
                    cursorRenderer.channels = state.measurements.liveSpectrum?.channels ?: 1024
                    spectrumRenderer.flagMLEM = state.detector.chiVectorLoaded
                    cursorRenderer.calibration = state.hardwareConfig.activeConfig?.values?.energyCalibration() ?: EnergyCalibration()
                    renderSpectrumSubtitle(state)
                    renderSpectrometerButton(state)
                    renderSpectrumAvailability(state)
                    if (state.measurements.liveSpectrum != null) {
                        syncSpectrumControls(state)
                        renderLiveSpectrumIfNeeded(state)
                    }
                }
            }
        }

        saveSpectrumButton = view.findViewById(R.id.buttonSaveBQ)
        isotopeInfoView = view.findViewById(R.id.textIsotopInfo)
        spectrumSubtitle = view.findViewById(R.id.bzSpecSubtitle)
        cursorRenderer.isotopeInfoView = isotopeInfoView

        cursorRenderer.cursorView = view.findViewById(R.id.cursorView)
        spectrumRenderer.imgView = view.findViewById(R.id.specterView)

        spectrumRenderer.imgView.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    spectrumRenderer.imgView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    spectrumRenderer.init(forceRecreate = true)
                    drawnKey = null     // bitmap пересоздан и пуст
                    renderLatestLiveSpectrum()
                }
            }
        )

        cursorRenderer.cursorView.apply {
            isClickable = true
            isFocusable = true
        }

        // Пересоздание bitmap курсора под текущие размеры cursorView (важно после поворота:
        // у нового view другие width/height, старый bitmap не подходит — курсор рисуется криво).
        cursorRenderer.cursorView.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    cursorRenderer.cursorView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    cursorRenderer.init(forceRecreate = true)
                }
            }
        )

        var lastDist = 0.0f
        var resizeKf = 0.0f
        var xPos = 0.0f

        cursorRenderer.cursorView.setOnTouchListener { _, event ->
            when {
                event.pointerCount == 2 -> {
                    val x1 = event.getX(0)
                    val x2 = event.getX(1)
                    val dist = kotlin.math.hypot(x1 - x2, x2 - x1)
                    val viewState = appViewModel.state.value
                    if (xPos > 0) {
                        val maxOffset = (spectrumRenderer.ResolutionSpectr * spectrumRenderer.xSize - spectrumRenderer.HSize)
                            .toFloat().coerceAtLeast(0f)
                        val offset = (viewState.spectrumDisplay.horizontalOffset + (xPos - x1) * 0.5f)
                            .coerceIn(0f, maxOffset)
                        appViewModel.updateSpectrumDisplay(viewState.spectrumDisplay.copy(horizontalOffset = offset))
                    }
                    if (lastDist > 0) {
                        resizeKf = kotlin.math.abs(dist / lastDist)
                        val currentState = appViewModel.state.value
                        val graph = currentState.appSettings.graph
                        val zoom = (graph.spectrumZoom * resizeKf).coerceIn(1f, 5f)
                        appViewModel.updateAppSettings(
                            currentState.appSettings.copy(graph = graph.copy(spectrumZoom = zoom)),
                            persist = event.action == MotionEvent.ACTION_POINTER_UP || event.action == MotionEvent.ACTION_UP,
                        )
                    }
                    lastDist = dist
                    xPos = x1
                    true
                }
                event.pointerCount == 1 -> {
                    lastDist = 0.0f
                    xPos = 0.0f
                    val rawX = event.x
                    val rawY = event.y
                    if (event.action == MotionEvent.ACTION_DOWN ||
                        event.action == MotionEvent.ACTION_MOVE) {
                        val correctedX = rawX / currentScaleX.coerceAtLeast(0.001f)
                        if (cursorRenderer.oldX != correctedX) {
                            cursorRenderer.showCorsor(correctedX, rawY)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        val CBDNL: CheckBox = view.findViewById(R.id.cbDNL)
        val CBSMA: CheckBox = view.findViewById(R.id.cbSMA)
        //val CBMEDIAN: CheckBox = view.findViewById(R.id.cbMED)
        val CBMARKER: CheckBox = view.findViewById(R.id.cbMarker)
        dnlCheckbox = CBDNL
        smaCheckbox = CBSMA
        markerCheckbox = CBMARKER
        syncSpectrumControls(appViewModel.state.value)
        var calState: Int = 0
        //val matrx = Mtrx()

        /* Событие окончания калибровки и расчета СЛАУ */
        btnConfirmCalibrate = view.findViewById(R.id.buttonConfirmCalibrate)
        btnConfirmCalibrate.setOnClickListener {
            if (btnConfirmCalibrate.text == "V") {
                val points = appViewModel.spectrumCalibrationPoints()
                val result = appViewModel.fitSpectrumCalibration(calState - 1)
                if (result.isValid) {
                    val currentConfig = appViewModel.state.value.hardwareConfig.draft
                        ?: appViewModel.state.value.hardwareConfig.activeConfig?.values
                        ?: HardwareConfigValues()
                    val coefficients = when (calState) {
                        3 -> {
                            currentConfig.copy(
                                calCoefficientA = 0f,
                                calCoefficientB = 0f,
                                calCoefficientC = result.coefficients[2].toFloat(),
                                calCoefficientD = result.coefficients[1].toFloat(),
                                calCoefficientE = result.coefficients[0].toFloat(),
                            )
                        }
                        4 -> {
                            currentConfig.copy(
                                calCoefficientA = 0f,
                                calCoefficientB = result.coefficients[3].toFloat(),
                                calCoefficientC = result.coefficients[2].toFloat(),
                                calCoefficientD = result.coefficients[1].toFloat(),
                                calCoefficientE = result.coefficients[0].toFloat(),
                            )
                        }
                        else -> currentConfig.copy(
                            calCoefficientA = result.coefficients[4].toFloat(),
                            calCoefficientB = result.coefficients[3].toFloat(),
                            calCoefficientC = result.coefficients[2].toFloat(),
                            calCoefficientD = result.coefficients[1].toFloat(),
                            calCoefficientE = result.coefficients[0].toFloat(),
                        )
                    }
                    appViewModel.updateHardwareConfigDraft(coefficients)
                    for ((channel, expectedEnergy) in points) {
                        val calculatedEnergy = appViewModel.spectrumEnergyAt(channel.toInt(), coefficients.resolution) ?: continue
                        val error = abs(calculatedEnergy - expectedEnergy.toFloat())
                        Log.d("BluZ-BT", "Канал ${channel.toInt()}: ожидаемо=${expectedEnergy}%.1f, получено=${calculatedEnergy}%.1f, ошибка=${error}%.3f кэВ")
                    }
                    Log.d("BluZ-BT", "RMS ошибка: ${result.rmsError}%.3f кэВ")
                } else {
                    Log.e("BluZ-BT", "Калибровка не удалась: плохая сходимость или мало точек")
                }
                (activity as? MainActivity)?.openCalibrationSettings()
            }
            btnConfirmCalibrate.text = "X"
            btnCalibrate.text = "1"
            calState = 0
            appViewModel.clearSpectrumCalibrationPoints()
        }

        /* Ввод данных для калибровки, от 3, до 5 значений */
        btnCalibrate = view.findViewById(R.id.buttonCalibrate)
        btnCalibrate.setOnClickListener {
            btnConfirmCalibrate.text = "X"
            if (cursorRenderer.drawCursorInit) {
                val builder: AlertDialog.Builder = AlertDialog.Builder(it.context)
                builder.setTitle(getString(R.string.spec_dlg_enter_energy, cursorRenderer.curChan, calState + 1))
                val inEnergy = EditText(context)
                inEnergy.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                inEnergy.inputType = InputType.TYPE_CLASS_NUMBER
                builder.setView(inEnergy)
                builder.setPositiveButton(R.string.action_add) { _, _ ->
                    if (inEnergy.text.isNotEmpty()) {
                        if (calState == 0) {
                            appViewModel.clearSpectrumCalibrationPoints()
                        }
                        val channel = cursorRenderer.curChan.toDouble()
                        val energy = inEnergy.text.toString().toDouble()
                        appViewModel.addSpectrumCalibrationPoint(channel, energy)
                        calState++
                        if (calState > 2 && calState < 5) {         // Если 3 и более значения, можно начинать расчитывать коэффициенты
                            btnConfirmCalibrate.text = "V"
                            btnCalibrate.text = (calState + 1).toString()
                        } else if (calState >= 4) {
                            btnConfirmCalibrate.text = "V"
                            btnCalibrate.text = "1"
                        } else {
                            btnCalibrate.text = (calState + 1).toString()
                        }
                    }
                }
                    .setNegativeButton(R.string.action_cancel) { _, _ -> }
                builder.create()
                builder.show()
            }
        }

        CBDNL.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingSpectrumControls) {
                appViewModel.updateSpectrumDisplay(
                    appViewModel.state.value.spectrumDisplay.copy(dnlEnabled = isChecked)
                )
            }
        }

        CBSMA.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingSpectrumControls) {
                appViewModel.updateSpectrumDisplay(
                    appViewModel.state.value.spectrumDisplay.copy(smaEnabled = isChecked)
                )
            }
        }

        CBMARKER.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingSpectrumControls) {
                appViewModel.updateSpectrumDisplay(
                    appViewModel.state.value.spectrumDisplay.copy(markerEnabled = isChecked)
                )
            }
        }


        spectrometerButton = view.findViewById(R.id.buttonSpecterSS)
        clearSpectrumButton = view.findViewById(R.id.buttonClearSpectr)
        spectrometerButton?.setOnClickListener {
            appViewModel.sendDeviceCommand(2u)
        }

        saveSpectrumButton?.setOnClickListener {
            val saveBqMon = SaveBqMon()
            saveBqMon.saveSpecter(requireContext(), appViewModel.state.value)
            Toast.makeText(requireContext(), R.string.saveComplete, Toast.LENGTH_SHORT).show()
        }

        /* Очистка спектра */
        val btnClearSpecter: ImageButton = view.findViewById(R.id.buttonClearSpectr)
        btnClearSpecter.setOnClickListener {
            AlertDialog.Builder(view.context)
                .setTitle(R.string.spec_dlg_clear_title)
                .setMessage(R.string.history_dlg_message)
                .setPositiveButton(R.string.action_clear) { dialog, _ ->
                    if (appViewModel.sendDeviceCommand(1u)) {
                        spectrumRenderer.resetSpecter()
                    }
                }
                .setNegativeButton(R.string.action_cancel, null) // null автоматически закрывает диалог
                .setCancelable(true)               // позволяет закрыть по нажатию вне окна или кнопке Back
                .show()
        }

        // Phase C: register legacy hero readouts
        spectrumDoseValue = view.findViewById(R.id.bzSpecDoseValue)
        spectrumAverageValue = view.findViewById(R.id.bzSpecAvgValue)
        spectrumDoseUnit = view.findViewById(R.id.bzSpecDoseUnit)
        spectrumAverageUnit = view.findViewById(R.id.bzSpecAvgUnit)
        spectrumPulseCount = view.findViewById(R.id.textTotalCounter)
        val toggleUnits = View.OnClickListener {
            appViewModel.toggleDoseUnits()
        }
        spectrumDoseValue?.setOnClickListener(toggleUnits)
        spectrumAverageValue?.setOnClickListener(toggleUnits)
        spectrumDoseUnit?.setOnClickListener(toggleUnits)
        spectrumAverageUnit?.setOnClickListener(toggleUnits)


        // Bottom swipe pager: страница 0 — таймер измерения, страница 1 — данные истории
        //val pager = view.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.specBottomPager)
        //pager.adapter = BottomSwipeAdapter()

        // При свайпе нижнего pager переключаем верхний chart card: спектр <-> история
        val specToolbar = view.findViewById<View>(R.id.specToolbar)
        val cursorView = cursorRenderer.cursorView
        val specterView = spectrumRenderer.imgView
        val btnSS = spectrometerButton
        // В landscape-варианте title/subtitle нет (компактный header), findViewById вернёт null —
        // используем safe-call ниже, иначе при повороте NPE в onPageSelected.
        val subtitleTv: TextView? = view.findViewById(R.id.bzSpecSubtitle)
        //val titleTv: TextView? = view.findViewById(R.id.bzSpecTitle)
        renderLatestLiveSpectrum()
    }

    private fun renderLatestLiveSpectrum() {
        val state = appViewModel.state.value
        if (state.measurements.liveSpectrum != null) renderLiveSpectrumIfNeeded(state)
    }

    private fun syncSpectrumControls(state: AppUiState) {
        val channels = state.measurements.liveSpectrum?.channels
        syncingSpectrumControls = true
        dnlCheckbox?.let { checkbox ->
            checkbox.isEnabled = channels == 4096
            checkbox.alpha = if (checkbox.isEnabled) 1f else 0.35f
            checkbox.isChecked = state.spectrumDisplay.dnlEnabled && checkbox.isEnabled
        }
        smaCheckbox?.isChecked = state.spectrumDisplay.smaEnabled
        markerCheckbox?.isChecked = state.spectrumDisplay.markerEnabled
        syncingSpectrumControls = false
    }

    /** Картинка зависит только от кадра, настроек графика/отображения и конфигурации прибора. */
    private fun spectrumDrawKey(state: AppUiState): List<Any?> = listOf(
        state.measurements.liveSpectrum?.revision,
        state.spectrumDisplay,
        state.appSettings.graph,
        state.hardwareConfig,
        state.detector.chiVectorLoaded,
    )

    /** Рисует, если вкладка видна, view уже имеет размеры и входы отрисовки изменились. */
    private fun renderLiveSpectrumIfNeeded(state: AppUiState) {
        spectrumRenderer.setRenderState(state)
        spectrumRenderer.onCompMedCalculated = appViewModel::updateCompensatedDose
        val key = spectrumDrawKey(state)
        if (key == drawnKey || !isResumed || !spectrumRenderer.imgView.isLaidOut) return
        if (spectrumRenderer.HSize <= 0 || spectrumRenderer.VSize <= 0) return
        spectrumRenderer.clearSpecter()
        spectrumRenderer.redrawSpecter()
        drawnKey = key
    }

    override fun onDestroyView() {
        spectrumDoseValue = null
        spectrumAverageValue = null
        spectrumDoseUnit = null
        spectrumAverageUnit = null
        spectrumPulseCount = null
        super.onDestroyView()
    }

    private fun renderSpectrumReadouts(state: AppUiState) {
        val useSievert = state.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
        val activeConfig = state.hardwareConfig.activeConfig?.values
            ?: state.hardwareConfig.latestObserved?.values
        val hasDoseCoefficient = (activeConfig?.cpsToMicroRoentgenPerHour ?: 0f) > 0f
        val currentCps = state.measurements.cp1s
        val currentDose = state.dose.currentRateMicroRoentgenPerHour
        val averageCps = state.dose.spectrometerAverageCps
        val averageDose = state.dose.spectrometerAverageRateMicroRoentgenPerHour
        val unit = getString(if (useSievert) R.string.setup_unit_usvh else R.string.setup_unit_urh)

        if (hasDoseCoefficient && currentDose != null) {
            val (value, scaledUnit) = DoseDisplayFormatter.formatMicroRoentgenPerHour(requireContext(), currentDose, useSievert)
            spectrumDoseValue?.text = value
            spectrumDoseUnit?.text = scaledUnit
        } else {
            spectrumDoseValue?.text = currentCps?.toString() ?: "—"
            spectrumDoseUnit?.text = if (currentCps == null) unit else "cps"
        }

        if (hasDoseCoefficient && averageDose != null) {
            val (value, scaledUnit) = DoseDisplayFormatter.formatMicroRoentgenPerHour(requireContext(), averageDose, useSievert)
            spectrumAverageValue?.text = value
            spectrumAverageUnit?.text = scaledUnit
        } else {
            spectrumAverageValue?.text = averageCps?.let { "%.2f".format(it) } ?: "0.00"
            spectrumAverageUnit?.text = if (averageCps == null) unit else "cps"
        }

        val spectrometerPulses = state.measurements.liveSpectrum?.pulseCount
        spectrumPulseCount?.text = getString(R.string.spec_counts_fmt, spectrometerPulses?.toString() ?: "0")
        val overloadColor = if (state.measurements.overload == true) R.color.bz_danger else R.color.bz_accent
        val textColor = ContextCompat.getColor(requireContext(), overloadColor)
        spectrumDoseValue?.setTextColor(textColor)
        spectrumAverageValue?.setTextColor(textColor)
    }

    private fun renderSpectrumSubtitle(state: AppUiState) {
        val channels = state.measurements.liveSpectrum?.channels ?: return
        val resolution = when (channels) {
            1024 -> SpectrumResolution.CHANNELS_1024
            2048 -> SpectrumResolution.CHANNELS_2048
            else -> SpectrumResolution.CHANNELS_4096
        }
        val config = state.hardwareConfig.activeConfig?.values
            ?: state.hardwareConfig.latestObserved?.values
            ?: state.hardwareConfig.draft
        val calibrated = config != null &&
            (config.calCoefficientA != 0f || config.calCoefficientB != 0f || config.calCoefficientC != 0f)
        val maximumEnergy = if (calibrated) {
            appViewModel.spectrumEnergyAt(channels - 1, resolution)?.toInt()
        } else {
            null
        }
        spectrumSubtitle?.text = if (maximumEnergy != null && maximumEnergy in 0..10_000) {
            getString(R.string.spec_subtitle_range, channels, 0, maximumEnergy)
        } else {
            getString(R.string.spec_subtitle, channels)
        }
    }

    private fun renderSpectrometerButton(state: AppUiState) {
        val button = spectrometerButton ?: return
        val running = state.measurements.spectrometerRunning == true
        button.setImageResource(if (running) R.drawable.ic_bz_stop else R.drawable.ic_bz_play)
        button.background = ContextCompat.getDrawable(
            requireContext(),
            if (running) R.drawable.bg_bz_circle_danger else R.drawable.bg_bz_circle_accent,
        )
    }

    private fun renderSpectrumAvailability(state: AppUiState) {
        val available = state.connection.protocolReady
        spectrometerButton?.isEnabled = available
        clearSpectrumButton?.isEnabled = available
    }


    /**
     * Обновляет лейблы единиц измерения у hero-readouts (`bzSpecDoseUnit`, `bzSpecAvgUnit`).
     * Учитывает `appSettings.doseUnitMode`: 1 = мкЗв/ч, иначе мкР/ч.
     *
     * Вызывается в [onViewCreated] для начального состояния. Дальше единицы обновляются
     * через [MainActivity.applyDoseReadouts] на каждом BLE-фрейме.
     */
}
