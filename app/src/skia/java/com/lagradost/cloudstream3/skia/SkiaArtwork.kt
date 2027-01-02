package com.lagradost.cloudstream3.skia

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette

/**
 * Button color from artwork: its strongest hue, with the lightness fixed by the theme so the
 * label always stays readable. Shared by the Home hero and the details page.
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
        if (hsl == null || hsl[1] < 0.12f) return null
        return ColorUtils.HSLToColor(
            floatArrayOf(hsl[0], hsl[1].coerceAtMost(0.6f), if (lightPage) 0.32f else 0.84f)
        )
    }
}
