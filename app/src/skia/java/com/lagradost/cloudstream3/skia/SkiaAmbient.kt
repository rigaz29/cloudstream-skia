package com.lagradost.cloudstream3.skia

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.isLayout

/**
 * The hue of the hero on screen, spread thinly over the whole phone Home. The artwork fades into
 * it instead of into a flat page, and it runs out to the plain page color at the navigation bar.
 */
object SkiaAmbient {
    /** HSL of the hero that is showing; null without a hero or when its artwork has no color. */
    var hero by mutableStateOf<FloatArray?>(null)

    @Composable
    private fun glow(hsl: FloatArray? = hero): Color {
        val page = MaterialTheme.colorScheme.background
        val target = when {
            hsl == null || hsl[1] < 0.12f -> page
            // Someone who picked the pure black theme wants the pixels off.
            page == Color.Black -> page
            page.luminance() > 0.5f -> Color.hsl(hsl[0], hsl[1].coerceAtMost(0.6f), 0.88f)
            else -> Color.hsl(hsl[0], hsl[1].coerceAtMost(0.42f), 0.15f)
        }
        val color by animateColorAsState(target, tween(900), label = "ambient")
        return color
    }

    /** Behind the list, and fixed: the list scrolls over it. */
    @Composable
    fun page(): Modifier {
        if (!isLayout(PHONE)) return Modifier
        val page = MaterialTheme.colorScheme.background
        val glow = glow()
        return Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to glow,
                        0.5f to lerp(page, glow, 0.7f),
                        1f to page
                    )
                )
            }
    }

    /** Page color at the top of Home, for what fades in behind the status bar. */
    @Composable
    fun top(): Color = glow()

    /** @param hsl the hero on Home, or the title whose page the sheet rises over. */
    @Composable
    fun sheet(hsl: FloatArray? = hero): Color =
        lerp(MaterialTheme.colorScheme.background, glow(hsl), 0.35f)

    /** Lets the lower part of a picture run out into whatever is behind it. */
    fun Modifier.fadeOutBelow(): Modifier = this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0.4f to Color.Black,
                    0.61f to Color.Black.copy(alpha = 0.35f),
                    0.82f to Color.Black.copy(alpha = 0.08f),
                    1f to Color.Transparent
                ),
                blendMode = BlendMode.DstIn
            )
        }
}
