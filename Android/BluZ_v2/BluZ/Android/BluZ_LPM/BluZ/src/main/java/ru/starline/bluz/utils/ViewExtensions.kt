package ru.starline.bluz.utils

import android.view.View

internal fun setControlsEnabled(controls: List<View>, enabled: Boolean) {
    controls.forEach { control ->
        control.isEnabled = enabled
        control.alpha = if (enabled) 1f else 0.3f
    }
}