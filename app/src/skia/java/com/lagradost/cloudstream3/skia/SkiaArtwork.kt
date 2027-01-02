package com.lagradost.cloudstream3.skia

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/**
 * Colors from artwork, built on its strongest hue: [tint] for buttons with a label on them and
 * [accent] for thin lines, icons and links. Shared by Home, the details page and the player.
 */
object SkiaArtwork {
    private val hues = LruCache<String, FloatArray>(64)

    /** The hue found earlier for this title (by page url), as HSL. */
    fun cached(key: String): FloatArray? = hues[key]

    /** Reads the artwork; slow enough to keep off the main thread. */
    fun strongestHue(key: String, artwork: Bitmap): FloatArray? = runCatching {
        val small = artwork.scale(64, 64)
        // Hardware bitmaps cannot be read pixel by pixel.
        val readable = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && small.config == Bitmap.Config.HARDWARE
        ) {
            small.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            small
        }
        val palette = Palette.from(readable).generate()
        (palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch
        ?: palette.dominantSwatch)?.hsl
    }.getOrNull()?.also { hues.put(key, it) }

    /** Null when the artwork has no real color; keep the plain text color then. */
    fun tint(hsl: FloatArray?, lightPage: Boolean): Int? {
        if (!hasColor(hsl)) return null
        return ColorUtils.HSLToColor(
            floatArrayOf(hsl[0], hsl[1].coerceAtMost(0.6f), if (lightPage) 0.32f else 0.84f)
        )
    }

    /**
     * Stronger than [tint], which looks white on a thin line. Hues differ a lot in brightness,
     * so the lightness moves away from the ground until the color reads as text on it.
     */
    fun accent(hsl: FloatArray?, ground: Int): Int? {
        if (!hasColor(hsl)) return null
        val lightGround = ColorUtils.calculateLuminance(ground) > 0.5
        val color = floatArrayOf(hsl[0], hsl[1].coerceIn(0.45f, 0.85f), if (lightGround) 0.45f else 0.6f)
        val opaque = ground or 0xFF000000.toInt()
        while (ColorUtils.calculateContrast(ColorUtils.HSLToColor(color), opaque) < 4.5) {
            color[2] += if (lightGround) -0.02f else 0.02f
            if (color[2] !in 0.05f..0.95f) break
        }
        return ColorUtils.HSLToColor(color)
    }

    @OptIn(ExperimentalContracts::class)
    private fun hasColor(hsl: FloatArray?): Boolean {
        contract { returns(true) implies (hsl != null) }
        return hsl != null && hsl[1] >= 0.12f
    }
}
