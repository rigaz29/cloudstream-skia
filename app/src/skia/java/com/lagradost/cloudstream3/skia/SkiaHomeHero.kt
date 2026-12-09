package com.lagradost.cloudstream3.skia

import android.graphics.Rect
import android.transition.ChangeBounds
import android.transition.TransitionManager
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.lagradost.cloudstream3.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Home hero page dots and auto paging (Nuvio-like). Phone only: the dots row exists in the Skia
 * fragment_home_head override, so on TV [attach] finds nothing and returns.
 * Hooked from HomeParentItemAdapterPreview.
 */
object SkiaHomeHero {
    private const val ADVANCE_MS = 8_000L

    /** Auto paging cycles through the first pages only, so it never pages in more items. */
    private const val ADVANCE_LIMIT = 10
    private const val MAX_DOTS = 7

    fun attach(root: View, pager: ViewPager2) {
        val dots = root.findViewById<LinearLayout>(R.id.skia_hero_dots) ?: return
        root.findViewById<View>(R.id.home_padding)?.let(::alignTopRow)
        parallax(root, pager)
        themeScrims(pager)
        val visible = Rect()

        val advance = object : Runnable {
            override fun run() {
                val count = pager.adapter?.itemCount ?: 0
                val onScreen = pager.isShown &&
                        pager.windowVisibility == View.VISIBLE &&
                        pager.getGlobalVisibleRect(visible) &&
                        visible.height() > pager.height / 2
                if (count > 1 && onScreen && pager.scrollState == ViewPager2.SCROLL_STATE_IDLE) {
                    val limit = min(count, ADVANCE_LIMIT)
                    val next = if (pager.currentItem + 1 >= limit) 0 else pager.currentItem + 1
                    pager.setCurrentItem(next, true)
                }
                pager.removeCallbacks(this)
                pager.postDelayed(this, ADVANCE_MS)
            }
        }

        fun restartTimer() {
            pager.removeCallbacks(advance)
            if (pager.isAttachedToWindow) pager.postDelayed(advance, ADVANCE_MS)
        }

        fun updateDots(animate: Boolean) {
            val count = pager.adapter?.itemCount ?: 0
            dots.visibility = if (count > 1) View.VISIBLE else View.GONE
            if (count <= 1) return
            val shown = min(count, MAX_DOTS)
            val current = pager.currentItem.coerceIn(0, count - 1)
            val first = (current - shown / 2).coerceIn(0, count - shown)
            val density = dots.resources.displayMetrics.density
            if (animate && dots.childCount == shown) {
                TransitionManager.beginDelayedTransition(dots, ChangeBounds().setDuration(220))
            }
            while (dots.childCount < shown) {
                dots.addView(View(dots.context).apply {
                    setBackgroundResource(R.drawable.skia_hero_dot)
                })
            }
            while (dots.childCount > shown) dots.removeViewAt(dots.childCount - 1)
            for (i in 0 until shown) {
                val dot = dots.getChildAt(i)
                val active = first + i == current
                val params = (dot.layoutParams as? LinearLayout.LayoutParams)
                    ?: LinearLayout.LayoutParams(0, 0)
                params.width = ((if (active) 22 else 6) * density).roundToInt()
                params.height = (6 * density).roundToInt()
                params.marginStart = if (i == 0) 0 else (5 * density).roundToInt()
                dot.layoutParams = params
                dot.alpha = if (active) 0.92f else 0.35f
            }
        }

        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(animate = true)
                restartTimer()
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) restartTimer()
            }
        })

        pager.adapter?.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = updateDots(animate = false)
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                updateDots(animate = false)

            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) =
                updateDots(animate = false)
        })

        pager.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = restartTimer()
            override fun onViewDetachedFromWindow(v: View) {
                pager.removeCallbacks(advance)
            }
        })
        if (pager.isAttachedToWindow) restartTimer()
        updateDots(animate = false)
    }

    /**
     * Upstream places the search/profile row with the status bar height resource, which is
     * smaller than the real inset on many phones. Use the real inset so the row lines up with
     * the source pill (SkiaUi.placeHomeSourcePill): both are centered 26dp below the status bar.
     */
    private fun alignTopRow(row: View) {
        row.doOnAttach {
            val top = ViewCompat.getRootWindowInsets(row)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: return@doOnAttach
            val params = row.layoutParams as? ViewGroup.MarginLayoutParams ?: return@doOnAttach
            params.topMargin = top + row.resources.displayMetrics.density.roundToInt()
            row.layoutParams = params
        }
    }

    /**
     * While Home scrolls, the hero artwork moves at a third of the speed (clipped by the hero
     * frame) and the hero text and buttons fade out, as in Nuvio.
     */
    private fun parallax(root: View, pager: ViewPager2) {
        val overlays = listOfNotNull(
            root.findViewById<View>(R.id.home_preview_title_holder),
            root.findViewById<View>(R.id.skia_hero_dots),
        )

        fun apply() {
            val offset = (-root.top).coerceAtLeast(0).toFloat()
            val fade = 1f - (offset / (root.height * 0.45f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val pages = pager.getChildAt(0) as? ViewGroup ?: return
            for (i in 0 until pages.childCount) {
                val page = pages.getChildAt(i)
                page.findViewById<View>(R.id.home_scroll_preview)?.translationY = offset * 0.35f
                (page.findViewById<View>(R.id.home_scroll_preview_title)?.parent as? View)
                    ?.alpha = fade
            }
            overlays.forEach { it.alpha = fade }
        }

        val scrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = apply()
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(position: Int, offset: Float, offsetPixels: Int) = apply()
        })
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private var list: RecyclerView? = null
            override fun onViewAttachedToWindow(v: View) {
                list = generateSequence(v.parent) { it.parent }
                    .filterIsInstance<RecyclerView>().firstOrNull()
                list?.addOnScrollListener(scrollListener)
                apply()
            }

            override fun onViewDetachedFromWindow(v: View) {
                list?.removeOnScrollListener(scrollListener)
                list = null
            }
        })
    }

    /**
     * The hero scrims fade into the page color of the current theme (the XML drawables are the
     * dark default; in light themes a fixed dark fade would leave a grey band behind the
     * title). Applied to every hero page as it is attached.
     */
    private fun themeScrims(pager: ViewPager2) {
        val pages = pager.getChildAt(0) as? RecyclerView ?: return
        val value = android.util.TypedValue()
        pager.context.theme.resolveAttribute(R.attr.primaryBlackBackground, value, true)
        val rgb = value.data and 0x00FFFFFF
        fun alpha(a: Int) = (a shl 24) or rgb
        val top = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM

        pages.addOnChildAttachStateChangeListener(object :
            RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                view.findViewById<View>(R.id.title_shadow)?.background =
                    android.graphics.drawable.GradientDrawable(
                        top, intArrayOf(alpha(0), alpha(0xA6), alpha(0xFF))
                    )
                view.findViewById<View>(R.id.skia_hero_scrim)?.background =
                    android.graphics.drawable.GradientDrawable(
                        top, intArrayOf(alpha(0x05), alpha(0x2E), alpha(0xB3))
                    )
            }

            override fun onChildViewDetachedFromWindow(view: View) = Unit
        })
    }
}
