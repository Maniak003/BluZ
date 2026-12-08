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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled

/**
 * Created by ed on 02,ноябрь,2026
 */
class SpectrogrammaFragment : Fragment() {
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
        val renderer = drawSGramm(appViewModel.spectrogram)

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
        fun initRenderer() {
            val hSize = sGramView.width
            val vSize = sGramView.height

            if (hSize == 0 || vSize == 0) {
                Log.e("BluZ-BT", "Spectrogramm HSize: $hSize, VSize: $vSize")
                // Размеров ещё нет: повторяем на следующем layout, иначе рендерер так и не инициализируется
                sGramView.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View, left: Int, top: Int, right: Int, bottom: Int,
                        oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                    ) {
                        v.removeOnLayoutChangeListener(this)
                        initRenderer()
                    }
                })
                return
            }

            renderer.init(hSize, vSize, sGramView)
            // Первая отрисовка после layout; при последующих открытиях её делает коллектор ниже
            if (isResumed) renderer.redraw(fullRedraw = true)
        }
        // doOnLayout выполнится, когда у sGramView появятся реальные размеры
        sGramView.doOnLayout { initRenderer() }

        /* Пока вкладка видна, каждая новая строка рисуется сразу; на открытии — одна полная отрисовка */
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                // isLaidOut не проверяем: после отсоединения от окна он false до следующего layout, а перерисовка нужна сразу
                if (renderer.isInitialized) renderer.redraw(fullRedraw = true)
                appViewModel.spectrogram.updates.collect { renderer.redraw() }
            }
        }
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