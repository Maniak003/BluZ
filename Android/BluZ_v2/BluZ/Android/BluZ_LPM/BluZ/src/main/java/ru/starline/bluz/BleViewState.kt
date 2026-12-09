package ru.starline.bluz

import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled

/** Элементы доступны, пока прибор готов и не ждёт ответа на предыдущую команду. */
internal fun Fragment.bindBleAvailability(appViewModel: AppViewModel, controls: List<View>) {
    val bluetooth = (requireActivity().application as App).bluetoothInterface
    var lastAvailability: Boolean? = null

    fun updateAvailability() {
        val available = bluetooth.deviceReady && !appViewModel.state.value.connection.commandBusy
        if (available == lastAvailability) return
        lastAvailability = available
        setControlsEnabled(controls, available)
    }

    updateAvailability()
    viewLifecycleOwner.lifecycleScope.launch {
        bluetooth.status.collect { updateAvailability() }
    }
    viewLifecycleOwner.lifecycleScope.launch {
        bluetooth.deviceFrameUpdates.collect { updateAvailability() }
    }
    viewLifecycleOwner.lifecycleScope.launch {
        appViewModel.state.collect { updateAvailability() }
    }
}
