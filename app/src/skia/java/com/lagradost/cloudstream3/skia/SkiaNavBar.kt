package com.lagradost.cloudstream3.skia

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.TooltipCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute

/**
 * The phone's bottom navigation: a slim pill where only the open tab shows its name.
 *
 * Material's bar limits how wide the open tab may get, which cuts the name off, so the bar
 * draws its own row. The BottomNavigationView stays the owner of the menu, the selection and
 * the listeners; MainActivity keeps talking to it and this row only mirrors its menu.
 */
class SkiaNavBar private constructor(private val nav: BottomNavigationView) {
    private class Tab(val item: MenuItem, val cell: LinearLayout, val icon: ImageView, val label: TextView) {
        var source: Drawable? = null
    }

    private val context = nav.context
    private val accent = context.colorFromAttribute(R.attr.colorPrimary)
    private val muted = context.colorFromAttribute(R.attr.grayTextColor)
    private val row = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
    }
    private val tabs = (0 until nav.menu.size()).map { createTab(nav.menu.getItem(it)) }
    private val fade = createFade()
    private var open: Tab? = null

    private fun dp(value: Int) = (value * nav.resources.displayMetrics.density).toInt()

    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(TAB_HEIGHT) / 2f
    }

    private fun createTab(item: MenuItem): Tab {
        val icon = ImageView(context)
        val label = TextView(context).apply {
            text = item.title
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(accent)
            setTypeface(ResourcesCompat.getFont(context, R.font.google_sans), Typeface.BOLD)
        }
        val cell = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            contentDescription = item.title
            foreground = RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 0x33)),
                null,
                pill(Color.WHITE)
            )
            addView(icon, LinearLayout.LayoutParams(dp(ICON), dp(ICON)))
            addView(
                label,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(LABEL_GAP) }
            )
            setOnClickListener { nav.selectedItemId = item.itemId }
            // A long press scrolls the open page to the top, or else names the tab.
            TooltipCompat.setTooltipText(this, item.title)
            if (item.itemId in LONG_PRESS_TABS) {
                setOnLongClickListener { forwardLongPress(item.itemId) }
            }
        }
        row.addView(cell)
        return Tab(item, cell, icon, label)
    }

    /** MainActivity sets its long press listeners on Material's own (hidden) items. */
    private fun forwardLongPress(itemId: Int): Boolean {
        val target = nav.findViewById<View>(itemId) ?: return false
        // Otherwise the hidden item shows its own tooltip, in the corner of the bar.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) target.tooltipText = null
        return target.performLongClick()
    }

    /** Lets the page run out softly above the bar instead of ending in a straight cut. */
    private fun createFade(): View {
        val page = context.colorFromAttribute(R.attr.primaryBlackBackground)
        return View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    ColorUtils.setAlphaComponent(page, 0),
                    ColorUtils.setAlphaComponent(page, 0xB0),
                    page
                )
            )
        }
    }

    private fun attach() {
        nav.children.forEach { it.isVisible = false }
        nav.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        (nav.parent as? ConstraintLayout)?.addView(
            fade,
            ConstraintLayout.LayoutParams(0, dp(FADE_HEIGHT)).apply {
                startToStart = R.id.nav_host_fragment
                endToEnd = R.id.nav_host_fragment
                bottomToBottom = R.id.nav_host_fragment
            }
        )
        row.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) row.post { limitLabels() }
        }
        // MainActivity also checks items and swaps the Library icon directly on the menu,
        // which has no listener.
        nav.viewTreeObserver.addOnPreDrawListener {
            sync()
            true
        }
        sync()
    }

    /** A long name or a large font must not push the other tabs out of the bar. */
    private fun limitLabels() {
        val others = (tabs.size - 1) * dp(MIN_TAB_WIDTH)
        val room = row.width - row.paddingLeft - row.paddingRight - others -
                dp(ICON + LABEL_GAP + PADDING_START + PADDING_END)
        if (room > 0) tabs.forEach { it.label.maxWidth = room }
    }

    private fun sync() {
        // The queue handle of Downloads sits right on the bar and would be dimmed.
        val fading = nav.isVisible && open?.item?.itemId != R.id.navigation_downloads
        if (fade.isVisible != fading) fade.isVisible = fading
        for (tab in tabs) {
            val source = tab.item.icon
            if (source === tab.source) continue
            tab.source = source
            tab.icon.setImageDrawable(source?.constantState?.newDrawable(nav.resources)?.mutate() ?: source)
        }
        val checked = tabs.firstOrNull { it.item.isChecked } ?: return
        if (checked === open) return
        if (open != null && row.isLaidOut) {
            TransitionManager.beginDelayedTransition(
                row,
                AutoTransition().setOrdering(TransitionSet.ORDERING_TOGETHER).setDuration(200)
            )
        }
        open = checked
        tabs.forEach { show(it, it === checked) }
    }

    private fun show(tab: Tab, on: Boolean) {
        tab.icon.setColorFilter(if (on) accent else muted)
        val state = android.R.attr.state_checked
        tab.icon.setImageState(intArrayOf(if (on) state else -state), false)
        tab.label.isVisible = on
        tab.cell.apply {
            isSelected = on
            background = if (on) pill(ColorUtils.setAlphaComponent(accent, 0x2E)) else null
            setPaddingRelative(if (on) dp(PADDING_START) else 0, 0, if (on) dp(PADDING_END) else 0, 0)
            layoutParams = if (on) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(TAB_HEIGHT))
            } else {
                LinearLayout.LayoutParams(0, dp(TAB_HEIGHT), 1f)
            }
        }
    }

    companion object {
        /** The tabs MainActivity scrolls to the top on a long press. */
        private val LONG_PRESS_TABS = setOf(
            R.id.navigation_home,
            R.id.navigation_search,
            R.id.navigation_library,
            R.id.navigation_downloads
        )

        private const val TAB_HEIGHT = 44
        private const val MIN_TAB_WIDTH = 48
        private const val ICON = 24
        private const val LABEL_GAP = 8
        private const val PADDING_START = 16
        private const val PADDING_END = 18

        /** Short enough to stay below the titles on Home and the button in Library. */
        private const val FADE_HEIGHT = 20

        /**
         * Upstream pads the bar with the system bar insets and grows it by the same amount,
         * which would put the gesture area inside the pill. Here the insets become margins
         * instead, so the pill keeps its height and floats above the system navigation.
         * Replaces the insets listener set by UIHelper.fixSystemBarsPadding.
         */
        fun attach(nav: BottomNavigationView) {
            SkiaNavBar(nav).attach()
            // Below Android 11 upstream does not draw edge to edge; the XML margins are enough.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return

            val res = nav.resources
            val side = res.getDimensionPixelSize(R.dimen.skia_nav_margin_side)
            val bottom = res.getDimensionPixelSize(R.dimen.skia_nav_margin_bottom)
            val height = res.getDimensionPixelSize(R.dimen.nav_view_height)

            ViewCompat.setOnApplyWindowInsetsListener(nav) { view, windowInsets ->
                val insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                view.updatePadding(left = 0, top = 0, right = 0, bottom = 0)
                view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    this.height = height
                    leftMargin = side + insets.left
                    rightMargin = side + insets.right
                    bottomMargin = bottom + insets.bottom
                }
                WindowInsetsCompat.CONSUMED
            }
            ViewCompat.requestApplyInsets(nav)
        }
    }
}
