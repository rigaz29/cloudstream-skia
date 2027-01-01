package com.lagradost.cloudstream3.skia

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.isLayout

/** A rounded card for bars that upstream draws as a full-width band (Extensions statistics). */
object SkiaPanel {
    @Composable
    fun modifier(): Modifier {
        val fill = MaterialTheme.colorScheme.surfaceVariant
        if (!isLayout(PHONE)) return Modifier.background(fill)
        val shape = RoundedCornerShape(16.dp)
        return Modifier
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f), shape)
            .padding(6.dp)
    }
}
