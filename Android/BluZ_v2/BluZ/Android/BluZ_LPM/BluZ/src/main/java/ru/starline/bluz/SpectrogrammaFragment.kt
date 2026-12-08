package ru.starline.bluz

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout // <-- Не забудьте этот импорт
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled

/**
 * Created by ed on 02,ноябрь,2026
 */
class SpectrogrammaFragment : Fragment() {
    private val app: App
        get() = requireActivity().application as App
    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.sgram_layout, container, false)

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val btnStartSGram: ImageButton = view.findViewById(R.id.btnStartSpectrogram)
        val sGramView: ImageView = view.findViewById(R.id.sGrammaView)
        val renderer = app.spectrogramRenderer

        viewLifecycleOwner.lifecycleScope.launch {
            appViewModel.state
                .map { state -> state.spectrogramActive to state.connection.deviceReady }
                .distinctUntilChanged()
                .collect { (running, available) ->
                    renderSpectrogramButton(
                        button = btnStartSGram,
                        running = running,
                        available = available,
                    )
                }
        }
        btnStartSGram.setOnClickListener {
            val nextRunning = !appViewModel.state.value.spectrogramActive
            appViewModel.setSpectrogramActive(nextRunning)
            renderSpectrogramButton(
                button = btnStartSGram,
                running = nextRunning,
                available = appViewModel.state.value.connection.deviceReady,
            )
        }
        // doOnLayout выполнится, когда у sGramView появятся реальные размеры
        sGramView.doOnLayout {
            val hSize = sGramView.width
            val vSize = sGramView.height

            if (hSize == 0 || vSize == 0) {
                Log.e("BluZ-BT", "Spectrogramm HSize: $hSize, VSize: $vSize")
                return@doOnLayout
            }

            renderer.attachView(sGramView)
            if (!renderer.isInitialized || renderer.hSize != hSize || renderer.vSize != vSize) {
                renderer.init(hSize, vSize, sGramView)
            }
            // Первая отрисовка после layout; при последующих открытиях её делает onResume
            if (isResumed) renderer.redraw(fullRedraw = true)
        }
    }

    /** Пока вкладка видна, каждая новая строка рисуется сразу; на открытии — одна полная отрисовка. */
    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onResume() {
        super.onResume()
        val renderer = app.spectrogramRenderer
        app.spectrumRenderer.onSpectrogramUpdated = { renderer.redraw() }
        // Если layout ещё не прошёл, отрисовку сделает doOnLayout
        val laidOut = view?.findViewById<ImageView>(R.id.sGrammaView)?.isLaidOut == true
        if (laidOut && renderer.isInitialized) renderer.redraw(fullRedraw = true)
    }

    override fun onPause() {
        app.spectrumRenderer.onSpectrogramUpdated = null
        super.onPause()
    }

    private fun renderSpectrogramButton(button: ImageButton, running: Boolean, available: Boolean) {
        button.setImageResource(if (running) R.drawable.ic_bz_stop else R.drawable.ic_bz_play)
        button.background = ContextCompat.getDrawable(
            button.context,
            if (running) R.drawable.bg_bz_circle_danger else R.drawable.bg_bz_circle_accent
        )
        setControlsEnabled(listOf(button), available)
    }
}