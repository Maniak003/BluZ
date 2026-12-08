package ru.starline.bluz

import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.starline.bluz.utils.setControlsEnabled

internal fun Fragment.bindBleAvailability(controls: List<View>) {
    val bluetooth = (requireActivity().application as App).bluetoothInterface
    var lastAvailability: Boolean? = null

    fun updateAvailability() {
        val available = bluetooth.deviceReady
        if (available == lastAvailability) return
        lastAvailability = available
        setControlsEnabled(controls, available)
    }

    updateAvailability()
    viewLifecycleOwner.lifecycleScope.launch {
        bluetooth.status.collectLatest { status ->
            updateAvailability()
            if (status is BleStatus.Connected && !bluetooth.deviceReady) {
                bluetooth.deviceFrameUpdates.first()
                updateAvailability()
            }
        }
    }
}