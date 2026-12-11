package ru.starline.bluz

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled
import kotlin.math.sqrt

/**
 * Вкладка дозиметра.
 *
 * **Layout:** `dozimetr_layout.xml`.
 *
 * **Hero readouts** привязываются и обновляются здесь из [AppViewModel.state]:
 *  - `bzDoseHeroValue` / `bzDoseHeroUnit` — крупная мощность дозы + единица
 *  - `bzDoseAvgLabel` — «Среднее: X.XX мкР/ч»
 *  - `bzDoseStatusPill` — индикатор уровня тревоги (NORMAL / L1 / L2 / L3 / OVERLOAD)
 *  - `bzDoseStatusTitle` — текстовое описание состояния
 *
 * **Canvas дозиметра** ([drawDozimeter.dozView]) — гистограмма 512 значений за последние
 * 512 секунд. Привязка к renderer-у выполняется в этом фрагменте.
 *
 * **Click handlers:**
 *  - `buttonClearDoze` → `sendCommand(3u)` — сброс дозиметра в приборе
 *  - `bzDoseHeroValue/Unit`, `bzDoseAvgLabel` → [AppViewModel.toggleDoseUnits]
 */
class DoseFragment : Fragment() {
    private val app: App
        get() = requireActivity().application as App

    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }

    private var doseValueView: TextView? = null
    private var doseUnitView: TextView? = null
    private var averageValueView: TextView? = null
    private var averageUnitView: TextView? = null
    private var statusPillView: TextView? = null
    private var statusTitleView: TextView? = null
    private var dosimeterRenderer: drawDozimeter? = null
    /** Ссылка на уже нарисованный снапшот (не копия), чтобы не перерисовывать без изменений. */
    private var drawnSamples: ImmutableDoubleSeries? = null
    private var needsRedraw = true

    private companion object {
        /** Во сколько раз график шире видимой области: 2 в портрете, 1 (без прокрутки) в ландшафте. */
        const val DOSE_GRAPH_SCREENS_PORTRAIT = 2
        const val DOSE_GRAPH_SCREENS_LANDSCAPE = 1
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.dozimetr_layout, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        doseValueView = view.findViewById(R.id.bzDoseHeroValue)
        doseUnitView = view.findViewById(R.id.bzDoseHeroUnit)
        averageValueView = view.findViewById(R.id.bzDoseAvgLabel)
        averageUnitView = view.findViewById(R.id.bzDoseHeroUnit1)
        statusPillView = view.findViewById(R.id.bzDoseStatusPill)
        statusTitleView = view.findViewById(R.id.bzDoseStatusTitle)

        val renderer = drawDozimeter()
        dosimeterRenderer = renderer
        renderer.textMax = view.findViewById(R.id.txtMAXDoze)
        renderer.textMin = view.findViewById(R.id.txtMINDoze)
        renderer.dozView = view.findViewById(R.id.dozView)

        val toggleUnits = View.OnClickListener {
            appViewModel.toggleDoseUnits()
        }
        doseValueView?.setOnClickListener(toggleUnits)
        doseUnitView?.setOnClickListener(toggleUnits)
        averageUnitView?.setOnClickListener(toggleUnits)
        averageValueView?.setOnClickListener(toggleUnits)

        val btnClearDose: ImageButton = view.findViewById(R.id.buttonClearDoze)
        /* Рисуем только пока вкладка видна; при каждом открытии первый state даёт одну отрисовку */
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                needsRedraw = true
                appViewModel.state.collect { state ->
                    renderDoseReadouts(state)
                    val colors = state.appSettings.graph.activeColors(requireContext())
                    if (renderer.graphColors != colors) {
                        renderer.graphColors = colors
                        needsRedraw = true
                    }
                    if (state.measurements.dosimeterSamples != drawnSamples) {
                        needsRedraw = true
                    }
                    setControlsEnabled(listOf(btnClearDose), state.connection.deviceReady && !state.connection.commandBusy)
                    redrawDozimeterIfNeeded()
                }
            }
        }

        /* В портрете график шире видимой области и листается горизонтально. */
        val graphScreens = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            DOSE_GRAPH_SCREENS_LANDSCAPE
        } else {
            DOSE_GRAPH_SCREENS_PORTRAIT
        }
        val scroll: HorizontalScrollView = view.findViewById(R.id.dozScroll)
        fun initGraph() {
            /* Размеров ещё нет — повторяем на следующем layout, иначе рендерер так и не инициализируется */
            if (scroll.width == 0) {
                retryOnNextLayout(scroll, ::initGraph)
                return
            }
            /* HorizontalScrollView измеряет ребёнка по ширине как UNSPECIFIED и игнорирует
             * layoutParams.width, поэтому ширину задаём через minimumWidth. */
            renderer.dozView.minimumWidth = scroll.width * graphScreens
            renderer.dozView.post {
                renderer.Init(forceRecreate = true)
                if (!renderer.isInitialized) {
                    retryOnNextLayout(renderer.dozView, ::initGraph)
                    return@post
                }
                needsRedraw = true
                redrawDozimeterIfNeeded()
                /* Свежие данные справа — открываем график с правого края */
                scroll.scrollTo(renderer.dozView.width, 0)
            }
        }
        scroll.doOnLayout { initGraph() }

        btnClearDose.setOnClickListener {
            if (appViewModel.sendDeviceCommand(3u)) {
                Toast.makeText(requireContext(), R.string.resetDosimeter, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun retryOnNextLayout(view: View, action: () -> Unit) {
        view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
            ) {
                v.removeOnLayoutChangeListener(this)
                action()
            }
        })
    }

    /** Рисует, только если вкладка видна, bitmap уже создан (значит, размеры известны) и есть что обновлять. */
    private fun redrawDozimeterIfNeeded() {
        val renderer = dosimeterRenderer ?: return
        // isLaidOut не проверяем: после отсоединения от окна он false до следующего layout, а перерисовка нужна сразу
        if (!needsRedraw || !isResumed || !renderer.isInitialized) return
        val samples = appViewModel.state.value.measurements.dosimeterSamples ?: return
        renderer.clearDozimeter()
        renderer.redrawDozimeter(samples)
        drawnSamples = samples
        needsRedraw = false
    }

    override fun onDestroyView() {
        doseValueView = null
        doseUnitView = null
        averageValueView = null
        averageUnitView = null
        statusPillView = null
        statusTitleView = null
        dosimeterRenderer = null
        drawnSamples = null
        super.onDestroyView()
    }

    private fun renderDoseReadouts(state: AppUiState) {
        val context = context ?: return
        val useSievert = state.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
        val config = state.hardwareConfig.activeConfig?.values
            ?: state.hardwareConfig.latestObserved?.values
        val hasCoefficient = config?.cpsToMicroRoentgenPerHour?.let { it > 0f && it.isFinite() } == true
        val currentCps = state.measurements.cp1s
        val currentDose = state.dose.currentRateMicroRoentgenPerHour
        val baseUnit = getString(if (useSievert) R.string.setup_unit_usvh else R.string.setup_unit_urh)

        if (hasCoefficient && currentDose != null) {
            val (value, unit) = DoseDisplayFormatter.formatMicroRoentgenPerHour(context, currentDose, useSievert)
            doseValueView?.text = value
            doseUnitView?.text = unit
        } else {
            doseValueView?.text = currentCps?.toString() ?: "—"
            doseUnitView?.text = if (currentCps == null) baseUnit else "cps"
        }

        val averageCps = state.measurements.totalAvgCps
        val averageDose = state.dose.averageRateMicroRoentgenPerHour
        val (averageText, averageUnit) = if (hasCoefficient && averageDose != null) {
            DoseDisplayFormatter.formatMicroRoentgenPerHour(context, averageDose, useSievert)
        } else {
            (averageCps?.let { "%.2f".format(it) } ?: "0.00") to if (averageCps == null) baseUnit else "cps"
        }
        val totalPulses = state.measurements.totalPulses?.toDouble() ?: 0.0
        val accuracy = if (totalPulses > 0.0) " (%.1f%%)".format(300.0 / sqrt(totalPulses)) else ""
        averageValueView?.text = "$averageText$accuracy"
        averageUnitView?.text = averageUnit

        val doseColor = ContextCompat.getColor(
            context,
            if (state.measurements.overload == true) R.color.bz_danger else R.color.bz_accent,
        )
        doseValueView?.setTextColor(doseColor)

        when (state.dose.alarmLevel) {
            DoseAlarmLevel.OVERLOAD -> renderDoseAlarm("OVERLOAD", R.string.dose_status_overload, R.drawable.bg_bz_chip_danger, R.color.bz_on_danger)
            DoseAlarmLevel.LEVEL_3 -> renderDoseAlarm("L3", R.string.dose_status_l3, R.drawable.bg_bz_chip_danger, R.color.bz_on_danger)
            DoseAlarmLevel.LEVEL_2 -> renderDoseAlarm("L2", R.string.dose_status_l2, R.drawable.bg_bz_chip_accent, R.color.bz_alert_l2)
            DoseAlarmLevel.LEVEL_1 -> renderDoseAlarm("L1", R.string.dose_status_l1, R.drawable.bg_bz_chip_accent, R.color.bz_warn)
            DoseAlarmLevel.NORMAL -> renderDoseAlarm("NORMAL", R.string.dose_status_normal, R.drawable.bg_bz_chip_accent, R.color.bz_accent)
        }
    }

    private fun renderDoseAlarm(pillText: String, titleResource: Int, backgroundResource: Int, colorResource: Int) {
        val context = context ?: return
        statusPillView?.apply {
            text = pillText
            setBackgroundResource(backgroundResource)
            setTextColor(ContextCompat.getColor(context, colorResource))
        }
        statusTitleView?.setText(titleResource)
    }
}
