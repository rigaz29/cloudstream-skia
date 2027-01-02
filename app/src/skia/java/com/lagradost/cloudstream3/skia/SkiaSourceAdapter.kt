package com.lagradost.cloudstream3.skia

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.DisplayLink
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities

/**
 * Source list for the player's "sources and subtitles" dialog: a quality badge, the link
 * name and a line with the stream type and where the link comes from.
 *
 * Upstream shows plain "name quality" strings; GeneratorPlayer swaps its adapter for this
 * one through a one-line hook. Rows keep the same order and positions as upstream's list,
 * so its click, long-click and selection handling work unchanged.
 */
class SkiaSourceAdapter(
    context: Context,
    private val links: List<DisplayLink>,
) : BaseAdapter() {
    companion object {
        /** Stream type and, where the name does not already say it, where the link comes from. */
        fun meta(context: Context, link: ExtractorLink?, name: String): String {
            val type = when (link?.type) {
                null -> context.getString(R.string.skia_source_type_file)
                ExtractorLinkType.M3U8 -> "HLS"
                ExtractorLinkType.DASH -> "DASH"
                ExtractorLinkType.VIDEO -> context.getString(R.string.skia_source_type_video)
                ExtractorLinkType.TORRENT -> "Torrent"
                ExtractorLinkType.MAGNET -> "Magnet"
            }
            val origin = link?.source
                ?.takeIf { it.isNotBlank() && !name.startsWith(it, ignoreCase = true) }
            return listOfNotNull(type, origin).joinToString(" · ")
        }
    }

    private val inflater = LayoutInflater.from(context)

    override fun getCount(): Int = links.size

    override fun getItem(position: Int): DisplayLink = links[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView
            ?: inflater.inflate(R.layout.skia_source_item, parent, false).also(::followTitleColor)
        val (link, uri) = links[position].link
        val name = link?.name ?: uri?.name ?: "NULL"

        val quality = Qualities.getStringByInt(link?.quality)
        view.findViewById<TextView>(R.id.skia_source_quality).apply {
            text = quality
            visibility = if (quality.isBlank()) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.skia_source_name).text = name

        view.findViewById<TextView>(R.id.skia_source_meta).text = meta(view.context, link, name)
        return view
    }

    /** The chosen row in the title's color, like the seek bar behind the panel. */
    private fun followTitleColor(row: View) {
        val context = row.context
        val accent = SkiaTitleColor.onPage(context) ?: return
        val density = row.resources.displayMetrics.density
        val card = GradientDrawable().apply {
            setColor((accent and 0x00FFFFFF) or 0x33000000)
            setStroke(density.toInt().coerceAtLeast(1), accent)
            cornerRadius = 14 * density
        }
        val gap = (4 * density).toInt()
        val plain = row.background
        // Set the padding again: a background with insets replaces it.
        val padding = Rect(row.paddingLeft, row.paddingTop, row.paddingRight, row.paddingBottom)
        row.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated), InsetDrawable(card, 0, gap, 0, gap))
            addState(intArrayOf(), plain)
        }
        row.setPadding(padding.left, padding.top, padding.right, padding.bottom)

        val states = arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf())
        row.findViewById<TextView>(R.id.skia_source_quality).apply {
            val rest = TypedValue().also {
                context.theme.resolveAttribute(R.attr.iconGrayBackground, it, true)
            }.data
            backgroundTintList = ColorStateList(states, intArrayOf(accent, rest))
            setTextColor(
                ColorStateList(
                    states, intArrayOf(SkiaTitleColor.textOn(accent), textColors.defaultColor)
                )
            )
        }
        row.findViewById<ImageView>(R.id.skia_source_check).imageTintList =
            ColorStateList.valueOf(accent)
    }
}
