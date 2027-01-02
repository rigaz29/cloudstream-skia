package com.lagradost.cloudstream3.skia

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Centered, wrapping rows of chips (facts on the details page). Chips without text take no
 * room: upstream keeps some of them visible when a title has nothing to show in them.
 */
class SkiaChipFlow @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {
    private val gap = (8 * resources.displayMetrics.density).toInt()

    private fun rows(width: Int): List<List<View>> {
        val rows = mutableListOf<MutableList<View>>()
        var used = 0
        for (i in 0 until childCount) {
            val chip = getChildAt(i)
            if (chip.visibility == GONE || (chip as? TextView)?.text.isNullOrBlank()) continue
            if (rows.isEmpty() || used + gap + chip.measuredWidth > width) {
                rows.add(mutableListOf(chip))
                used = chip.measuredWidth
            } else {
                rows.last().add(chip)
                used += gap + chip.measuredWidth
            }
        }
        return rows
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = width - paddingLeft - paddingRight
        measureChildren(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST), heightMeasureSpec)
        val rows = rows(inner)
        val height = rows.sumOf { row -> row.maxOf { it.measuredHeight } } +
                gap * (rows.size - 1).coerceAtLeast(0)
        setMeasuredDimension(width, resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inner = r - l - paddingLeft - paddingRight
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, 0, 0)
        var y = paddingTop
        for (row in rows(inner)) {
            val height = row.maxOf { it.measuredHeight }
            var x = paddingLeft + (inner - row.sumOf { it.measuredWidth } - gap * (row.size - 1)) / 2
            for (chip in if (rtl) row.reversed() else row) {
                val top = y + (height - chip.measuredHeight) / 2
                chip.layout(x, top, x + chip.measuredWidth, top + chip.measuredHeight)
                x += chip.measuredWidth + gap
            }
            y += height + gap
        }
    }
}
