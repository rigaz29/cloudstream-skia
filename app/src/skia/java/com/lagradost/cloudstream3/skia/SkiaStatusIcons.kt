package com.lagradost.cloudstream3.skia

import android.os.Build
import android.view.Window
import androidx.core.view.WindowCompat

/**
 * Status bar icon color for screens that draw artwork under the status bar. The theme's own
 * color (dark icons in light themes) is the default; a screen takes over while it is shown.
 * During a transition the old screen is destroyed after the new one is set up, so only the
 * current owner may hand the default back. Below Android 11 the status bar keeps its grey band.
 */
object SkiaStatusIcons {
    private var owner: Any? = null

    fun set(window: Window, owner: Any, dark: Boolean) {
        this.owner = owner
        apply(window, dark)
    }

    fun release(window: Window, owner: Any, lightPage: Boolean) {
        if (this.owner !== owner) return
        this.owner = null
        apply(window, lightPage)
    }

    private fun apply(window: Window, dark: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (controller.isAppearanceLightStatusBars != dark) {
            controller.isAppearanceLightStatusBars = dark
        }
    }
}
