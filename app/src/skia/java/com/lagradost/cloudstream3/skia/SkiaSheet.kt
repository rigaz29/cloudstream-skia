package com.lagradost.cloudstream3.skia

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.isLayout

/**
 * One look for the sheets that rise over Home ("See all", the source picker, the long press
 * menu): round top corners, a handle, a large title and a hint of the artwork's color.
 * Other layouts than the phone keep what upstream passes in.
 */
object SkiaSheet {
    private val topCorners = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    @Composable
    fun shape(upstream: Shape): Shape = if (isLayout(PHONE)) topCorners else upstream

    @Composable
    fun color(upstream: Color): Color = if (isLayout(PHONE)) SkiaAmbient.sheet() else upstream

    /** Dark in every theme: a light scrim makes the page behind look washed out. */
    @Composable
    fun scrim(upstream: Color): Color =
        if (isLayout(PHONE)) Color.Black.copy(alpha = 0.6f) else upstream

    /** Light status bar icons on the dark scrim; upstream follows the theme. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun properties(): ModalBottomSheetProperties =
        if (isLayout(PHONE)) {
            ModalBottomSheetProperties(
                isAppearanceLightStatusBars = false,
                isAppearanceLightNavigationBars =
                    MaterialTheme.colorScheme.background.luminance() > 0.5f
            )
        } else {
            ModalBottomSheetProperties()
        }

    @Composable
    fun Handle() {
        if (!isLayout(PHONE)) return
        Box(
            Modifier
                .padding(top = 12.dp, bottom = 4.dp)
                .size(width = 36.dp, height = 4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.24f))
        )
    }

    /** Draws the phone header and returns true; other layouts keep the upstream one. */
    @Composable
    fun header(title: String, onClose: () -> Unit): Boolean {
        if (!isLayout(PHONE)) return false
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val source = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = source,
                        indication = null,
                        role = Role.Button,
                        onClick = onClose
                    )
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))
                ) {
                    Icon(
                        painter = painterResource(R.drawable.keyboard_arrow_down),
                        contentDescription = stringResource(R.string.sort_close),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        return true
    }
}
