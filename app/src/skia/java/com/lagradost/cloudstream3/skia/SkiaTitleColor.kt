package com.lagradost.cloudstream3.skia

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.USER_AGENT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The color of the title that is open. The details page sets it and the player opened from
 * there picks it up, so both share one accent. The rest of the app keeps the app's accent.
 */
object SkiaTitleColor {
    /** @property hsl null until the artwork is read, or when there is none. */
    class Title(val key: String, val hsl: FloatArray?)

    /** Not tied to a page: the player may cover the details page before the artwork is read. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val open = MutableStateFlow<Title?>(null)
    val current: StateFlow<Title?> = open.asStateFlow()

    /** @param key the page url, as for [SkiaArtwork]. */
    fun open(context: Context, key: String, image: String?, headers: Map<String, String>?) {
        val known = SkiaArtwork.cached(key)
        if (open.value?.let { it.key == key && it.hsl === known } == true && known != null) return
        open.value = Title(key, known)
        if (known != null || image == null) return
        val app = context.applicationContext
        val request = ImageRequest.Builder(app)
            .data(image)
            .httpHeaders(NetworkHeaders.Builder().apply {
                this["User-Agent"] = USER_AGENT
                headers?.forEach { (name, value) -> this[name] = value }
            }.build())
            .size(128)
            .allowHardware(false)
            .build()
        scope.launch {
            val artwork = SingletonImageLoader.get(app).execute(request).image ?: return@launch
            val hsl = withContext(Dispatchers.Default) {
                SkiaArtwork.strongestHue(key, artwork.toBitmap())
            }
            if (open.value?.key == key) open.value = Title(key, hsl)
        }
    }

    /** The page is gone for good; another title may already be open. */
    fun close(key: String) {
        if (open.value?.key == key) open.value = null
    }

    /**
     * Accent on the page, or null to keep the theme's: the artwork has no real color, the user
     * picked a primary color of their own, or this is the separate player for downloaded files,
     * which has no title page.
     */
    fun onPage(context: Context, title: Title? = current.value): Int? =
        accent(context, title, attr(context, R.attr.primaryBlackBackground))

    /** Accent over the video, which has dark glass and scrims in every theme. */
    fun onVideo(context: Context, title: Title? = current.value): Int? =
        accent(context, title, Color.BLACK)

    private fun accent(context: Context, title: Title?, ground: Int): Int? {
        val hsl = title?.hsl ?: return null
        if (context.activity() !is MainActivity) return null
        val own = ContextCompat.getColor(context, R.color.skia_accent)
        if (attr(context, R.attr.colorPrimary) != own) return null
        return SkiaArtwork.accent(hsl, ground)
    }

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }

    private fun attr(context: Context, id: Int): Int {
        val value = TypedValue()
        context.theme.resolveAttribute(id, value, true)
        return value.data
    }

    /** Text on a fill of this color. */
    fun textOn(color: Int): Int =
        if (ColorUtils.calculateLuminance(color) > 0.3) 0xFF0B0A0A.toInt() else Color.WHITE
}
