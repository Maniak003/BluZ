package ru.starline.bluz

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled

class HistoryFragment : Fragment() {

    private val app: App
        get() = requireActivity().application as App

    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }

    private var currentScaleX = 1f
    private var historySpecterType = 0
    private var historyDurationView: TextView? = null
    private var historyIntegralView: TextView? = null
    private var historyAverageView: TextView? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.history_layout, container, false)

    override fun onResume() {
        super.onResume()
            val renderer = app.historyRenderer
            appViewModel.state.value.measurements.historySpectrum?.let { historySpecterType = historyType(it) }
            if (appViewModel.state.value.measurements.historySpectrum == null) renderer.clearSpectrum()
            renderer.init()
            if (renderer.HSize > 0 && renderer.VSize > 0) {
                renderer.clearHistory()
                renderer.redrawSpecter(historySpecterType)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val renderer = app.historyRenderer
        val cursorRenderer = app.historyCursorRenderer
        val dnlCheck: CheckBox = view.findViewById(R.id.cbHistoryDNL)
        val smaCheck: CheckBox = view.findViewById(R.id.cbHistorySMA)
        historyDurationView = view.findViewById(R.id.bzHistDuration)
        historyIntegralView = view.findViewById(R.id.bzHistIntegralValue)
        historyAverageView = view.findViewById(R.id.bzHistAvgCpsValue)
        renderer.imgView = view.findViewById(R.id.historyView)
        cursorRenderer.cursorView = view.findViewById(R.id.historyCursorView)
        cursorRenderer.historyIsotopView = view.findViewById(R.id.textHistoryIsotop)
        renderer.cbDnl = dnlCheck
        historyDurationView?.setOnClickListener {
            appViewModel.toggleStatusClockSeconds()
        }
        val historyImageView = renderer.imgView
        historyImageView.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    historyImageView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    renderer.init(forceRecreate = true)
                    renderer.clearHistory()
                    renderer.redrawSpecter(historySpecterType)
                }
            }
        )

        val btnHistoryLoad: Button = view.findViewById(R.id.buttonLoadHistory)
        val btnHistoryClear: ImageButton = view.findViewById(R.id.buttonClearHistory)
        btnHistoryLoad.setOnClickListener {
            if (appViewModel.sendDeviceCommand(5u)) {
                Toast.makeText(requireContext(), R.string.historyRequest, Toast.LENGTH_LONG).show()
            }
        }

        val btnHistorySave: Button = view.findViewById(R.id.buttonHistorySave)
        btnHistorySave.setOnClickListener {
            val saveBqMon = SaveBqMon()
            saveBqMon.saveSpecter(requireContext(), appViewModel.state.value)
            Toast.makeText(requireContext(), R.string.saveComplete, Toast.LENGTH_LONG).show()
        }

        btnHistoryClear.setOnClickListener {
            AlertDialog.Builder(view.context)
                .setTitle(R.string.history_dlg_title)
                .setMessage(R.string.history_dlg_message)
                .setPositiveButton(R.string.action_clear) { _, _ ->
                    if (appViewModel.sendDeviceCommand(8u)) {
                        appViewModel.clearHistorySpectrum()
                    }
                }
                .setNegativeButton(R.string.action_cancel, null) // null автоматически закрывает диалог
                .setCancelable(true)               // позволяет закрыть по нажатию вне окна или кнопке Back
                .show()
        }

        /* Курсор для гистограммы истории */
        cursorRenderer.cursorView.apply {
            isClickable = true
            isFocusable = true
        }

        renderer.imgView.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    renderer.imgView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    renderer.init(forceRecreate = true)
                    renderer.clearHistory()
                    renderer.redrawSpecter(historySpecterType)
                }
            }
        )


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

        var syncingControls = false
        var lastHistoryRevision: Long? = null
        var lastHistoryDisplay: HistoryDisplayState? = null
        var lastGraphSettings: GraphSettings? = null
        viewLifecycleOwner.lifecycleScope.launch {
            appViewModel.state.collect { state ->
                renderHistoryReadouts(state)
                cursorRenderer.historyDisplayState = state.historyDisplay
                cursorRenderer.historyTimeSeconds = state.measurements.historySpectrum?.acquisitionTimeSeconds ?: 0u
                cursorRenderer.channels = state.measurements.historySpectrum?.channels ?: 1024
                cursorRenderer.calibration = state.hardwareConfig.activeConfig?.values?.energyCalibration() ?: EnergyCalibration()
                setControlsEnabled(
                    listOf(btnHistoryLoad, btnHistoryClear),
                    state.connection.deviceReady,
                )

                var shouldRedraw = false
                var shouldSyncControls = false
                val snapshot = state.measurements.historySpectrum
                if (snapshot == null) {
                    if (lastHistoryRevision != null) {
                        renderer.clearSpectrum()
                        lastHistoryRevision = null
                        shouldRedraw = true
                    }
                } else if (snapshot.revision != lastHistoryRevision) {
                    renderer.updateHistorySpectrum(snapshot)
                    historySpecterType = historyType(snapshot)
                    lastHistoryRevision = snapshot.revision
                    shouldRedraw = true
                    shouldSyncControls = true
                }

                if (state.historyDisplay != lastHistoryDisplay || state.appSettings.graph != lastGraphSettings) {
                    renderer.applyDisplayState(state.historyDisplay, state.appSettings.graph)
                    lastHistoryDisplay = state.historyDisplay
                    lastGraphSettings = state.appSettings.graph
                    shouldRedraw = true
                    shouldSyncControls = true
                }

                if (shouldSyncControls) {
                    syncingControls = true
                    renderer.applyDnlEnabled()
                    dnlCheck.isChecked = state.historyDisplay.dnlEnabled && renderer.ResolutionHistory == 4096
                    smaCheck.isChecked = state.historyDisplay.smaEnabled
                    syncingControls = false
                }

                if (shouldRedraw && renderer.HSize > 0 && renderer.VSize > 0) {
                    renderer.clearHistory()
                    renderer.redrawSpecter(historySpecterType)
                }
            }
        }

        dnlCheck.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingControls) {
                val display = appViewModel.state.value.historyDisplay
                appViewModel.updateHistoryDisplay(display.copy(dnlEnabled = isChecked))
            }
        }
        smaCheck.setOnCheckedChangeListener { _, isChecked ->
            if (!syncingControls) {
                val display = appViewModel.state.value.historyDisplay
                appViewModel.updateHistoryDisplay(display.copy(smaEnabled = isChecked))
            }
        }


        var xPos = 0.0f
        var lastDist = 0.0f
        var resizeKf = 0.0f

        cursorRenderer.cursorView.setOnTouchListener { _, event ->
            when {
                event.pointerCount == 2 -> {
                    val x1 = event.getX(0)
                    val x2 = event.getX(1)
                    val dist = kotlin.math.hypot(x1 - x2, x2 - x1)
                    if (xPos > 0) {
                        val display = appViewModel.state.value.historyDisplay
                        val maxOffset = (renderer.ResolutionHistory * renderer.xSize - renderer.HSize)
                            .toFloat().coerceAtLeast(0f)
                        val offset = (display.horizontalOffset + (xPos - x1) * 0.5f)
                            .coerceIn(0f, maxOffset)
                        appViewModel.updateHistoryDisplay(display.copy(horizontalOffset = offset))
                    }
                    if (lastDist > 0) {
                        resizeKf = kotlin.math.abs(dist / lastDist)
                        val display = appViewModel.state.value.historyDisplay
                        val zoom = (display.zoom * resizeKf).coerceIn(1f, 5f)
                        appViewModel.updateHistoryDisplay(display.copy(zoom = zoom))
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
                        event.action == MotionEvent.ACTION_MOVE
                    ) {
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
    }


    override fun onDestroyView() {
        app.historyRenderer.cbDnl = null
        app.historyCursorRenderer.historyIsotopView = null
        historyDurationView = null
        historyIntegralView = null
        historyAverageView = null
        super.onDestroyView()
    }

    private fun renderHistoryReadouts(state: AppUiState) {
        val context = context ?: return
        historyDurationView?.text = state.measurements.totalTimeSeconds?.let { duration ->
            ClockDisplayFormatter.format(context, duration, state.statusClock.showSeconds)
        } ?: "—"
        val totalPulses = state.measurements.totalPulses?.toLong() ?: 0L
        historyIntegralView?.text = String.format("%,d", totalPulses).replace(',', ' ')
        historyAverageView?.text = "%.2f".format(state.measurements.totalAvgCps ?: 0f)
    }

    private fun historyType(snapshot: SpectrumSnapshot): Int = when (snapshot.channels) {
        1024 -> 0
        2048 -> 1
        else -> 2
    }
}
