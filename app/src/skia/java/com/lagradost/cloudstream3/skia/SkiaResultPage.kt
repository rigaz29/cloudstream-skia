package com.lagradost.cloudstream3.skia

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AnimationUtils
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.databinding.FragmentResultBinding
import com.lagradost.cloudstream3.databinding.FragmentResultSwipeBinding
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.ui.result.ResultViewModel2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Skia additions to the phone details page, attached from ResultFragmentPhone with a
 * one-line hook once upstream has set up its own observers.
 */
object SkiaResultPage {
    fun attach(
        fragment: Fragment,
        viewModel: ResultViewModel2,
        swipe: FragmentResultSwipeBinding?,
        result: FragmentResultBinding?,
    ) {
        val tintSeasons = SkiaSeasonPills.attach(fragment, viewModel, result)
        if (swipe == null || result == null) return
        extendUnderStatusBar(swipe)
        fadeInTopBar(fragment, swipe, result)
        revealContent(result)
        overlapTitle(result)
        actionRow(fragment, viewModel, swipe, result)
        tintFromArtwork(fragment, viewModel, result, tintSeasons)
    }

    private fun color(view: View, attr: Int): Int {
        val value = TypedValue()
        view.context.theme.resolveAttribute(attr, value, true)
        return value.data
    }

    /**
     * Upstream pads the whole page by the status bar. Like Nuvio, let the artwork run under
     * the status bar instead: pull the content up by that padding and give it to the top bar,
     * whose background then also covers the status bar once it fades in. Re-applied on every
     * layout, since upstream sets the padding again on configuration changes.
     */
    private fun extendUnderStatusBar(swipe: FragmentResultSwipeBinding) {
        val root = swipe.root
        val bar = swipe.resultTopBar
        val barPadding = bar.paddingTop
        var applied = -1
        // The root would clip the pulled-up content to its padding.
        (root as? ViewGroup)?.clipToPadding = false

        fun apply() {
            val top = root.paddingTop
            if (top == applied) return
            applied = top
            swipe.resultMainHolder.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = -top
            }
            bar.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = -top }
            bar.updatePadding(top = barPadding + top)
            // Side panels (sync, recommendations) keep their content below the status bar.
            swipe.startPanel.updatePadding(top = top)
            swipe.endPanel.updatePadding(top = top)
        }

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (root.paddingTop != applied) root.post { apply() }
        }
        apply()
    }

    /**
     * The top bar floats over the artwork without a background. Once the artwork scrolls
     * away, fade in the page color behind it, and the page title with it.
     */
    private fun fadeInTopBar(
        fragment: Fragment,
        swipe: FragmentResultSwipeBinding,
        result: FragmentResultBinding,
    ) {
        val window = fragment.activity?.window
        val bar = swipe.resultTopBar
        val title = swipe.root.findViewById<TextView>(R.id.skia_top_title)
        val scroll = result.resultScroll
        val artwork = result.resultTopHolder
        val background = ColorDrawable(color(bar, R.attr.primaryBlackBackground)).apply {
            alpha = 0
        }
        bar.background = background
        val lightPage = ColorUtils.calculateLuminance(background.color) > 0.5

        fun update() {
            val barHeight = bar.height.takeIf { it > 0 } ?: return
            // The large title ends at the lower edge of the artwork: the bar is opaque by the
            // time that edge reaches it, and only then shows the small title.
            val covered = scroll.scrollY - (artwork.height - barHeight)
            val fraction = (1f + covered / (barHeight * 0.5f)).coerceIn(0f, 1f)
            background.alpha = (fraction * 255).toInt()
            if (window != null) {
                SkiaStatusIcons.set(window, bar, dark = lightPage && fraction > 0.5f)
            }
            // Parallax: the artwork picture scrolls at 60% speed, clipped by its holder; the
            // scrims over it stay, so its bottom keeps fading into the page.
            if (scroll.scrollY < artwork.height) {
                result.resultPosterBackground.translationY = scroll.scrollY * 0.4f
            }
            if (title != null) {
                val name = result.resultTitle.text
                if (title.text != name) title.text = name
                title.alpha = (covered / (barHeight * 0.3f)).coerceIn(0f, 1f)
            }
        }

        val listener = ViewTreeObserver.OnScrollChangedListener { update() }
        scroll.viewTreeObserver.addOnScrollChangedListener(listener)
        scroll.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                v.viewTreeObserver.removeOnScrollChangedListener(listener)
                v.removeOnAttachStateChangeListener(this)
                if (window != null) SkiaStatusIcons.release(window, bar, lightPage)
            }
        })
        bar.post { update() }
    }

    /**
     * Lifts the title (or logo) onto the lower edge of the artwork, where it fades into the
     * page. A trailer plays at the top of the same holder and shrinks it to its own height, so
     * the title only takes the room below the video.
     */
    private fun overlapTitle(result: FragmentResultBinding) {
        val title = result.skiaTitleBlock
        // The whole column moves: a title lifted out of it would be clipped.
        val column = title.parent as View
        val artwork = result.resultTopHolder
        val player = result.fragmentTrailer.playerBackground
        val limit = (130 * title.resources.displayMetrics.density).toInt()

        fun apply() {
            // Match-parent (negative) until a trailer has reported its size.
            val video = player.layoutParams.height.coerceAtLeast(0)
            val room = (artwork.height - video).coerceIn(0, limit)
            val margin = -title.height.coerceAtMost(room)
            val params = column.layoutParams as ViewGroup.MarginLayoutParams
            if (params.topMargin == margin) return
            column.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = margin }
        }

        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            title.post { apply() }
        }
        title.addOnLayoutChangeListener(listener)
        artwork.addOnLayoutChangeListener(listener)
    }

    private class Action(val root: View) {
        private val icon: ImageView = root.findViewById(R.id.skia_action_icon)
        private val label: TextView = root.findViewById(R.id.skia_action_label)

        /** Null tint: the plain text color. */
        fun set(image: Int, text: Int, tint: Int? = null) {
            icon.setImageResource(image)
            icon.imageTintList =
                ColorStateList.valueOf(tint ?: color(icon, R.attr.textColor))
            label.setText(text)
        }
    }

    /**
     * Save, favorite, subscribe, share and more, as icons with labels. They run upstream's own
     * buttons, which the Skia layout keeps hidden, and show their state.
     */
    private fun actionRow(
        fragment: Fragment,
        viewModel: ResultViewModel2,
        swipe: FragmentResultSwipeBinding,
        result: FragmentResultBinding,
    ) {
        val row = result.skiaActionRow
        val owner = fragment.viewLifecycleOwner
        val inflater = LayoutInflater.from(row.context)
        fun add(onClick: (View) -> Unit): Action {
            val view = inflater.inflate(R.layout.skia_result_action, row, false)
            view.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick(it)
            }
            row.addView(view)
            return Action(view)
        }

        val save = add { swipe.resultBookmarkFab.performClick() }
        val favorite = add { swipe.resultFavorite.performClick() }
        val subscribe = add { swipe.resultSubscribe.performClick() }
        add { swipe.resultShare.performClick() }
            .set(R.drawable.ic_outline_share_24, R.string.result_share)
        add { moreMenu(it, swipe) }
            .set(R.drawable.ic_baseline_more_vert_24, R.string.skia_more)

        val active = color(row, R.attr.colorPrimary)

        fun showSave() {
            val type = viewModel.watchStatus.value ?: WatchType.NONE
            if (type == WatchType.NONE) {
                save.set(R.drawable.ic_baseline_bookmark_border_24, R.string.skia_save)
            } else {
                save.set(R.drawable.ic_baseline_bookmark_24, R.string.skia_saved, active)
            }
            save.root.contentDescription = row.context.getString(
                if (type == WatchType.NONE) R.string.action_add_to_bookmarks else type.stringRes
            )
        }

        fun showFavorite() {
            val on = viewModel.favoriteStatus.value
            favorite.root.isVisible = on != null
            if (on == true) {
                favorite.set(R.drawable.ic_baseline_favorite_24, R.string.skia_favorite, active)
            } else {
                favorite.set(R.drawable.ic_baseline_favorite_border_24, R.string.skia_favorite)
            }
            favorite.root.contentDescription = row.context.getString(
                if (on == true) R.string.action_remove_from_favorites
                else R.string.action_add_to_favorites
            )
        }

        fun showSubscribe() {
            val on = viewModel.subscribeStatus.value
            subscribe.root.isVisible = on != null
            if (on == true) {
                subscribe.set(
                    R.drawable.ic_baseline_notifications_active_24,
                    R.string.action_unsubscribe, active
                )
            } else {
                subscribe.set(
                    R.drawable.baseline_notifications_none_24, R.string.action_subscribe
                )
            }
        }

        viewModel.watchStatus.observe(owner) { showSave() }
        viewModel.favoriteStatus.observe(owner) { showFavorite() }
        viewModel.subscribeStatus.observe(owner) { showSubscribe() }
    }

    /** The page actions that do not have a place of their own in the row. */
    private fun moreMenu(anchor: View, swipe: FragmentResultSwipeBinding) {
        fun item(button: ImageView, label: Int) =
            if (!button.isVisible) null else SkiaPopupMenu.Item(
                button.drawable?.constantState?.newDrawable()?.mutate(),
                anchor.context.getString(label)
            ) { button.performClick() }

        SkiaPopupMenu.show(anchor, listOfNotNull(
            item(swipe.resultOpenInBrowser, R.string.result_open_in_browser),
            item(swipe.resultSearch, R.string.result_search_tooltip),
            item(swipe.resultRecommendationsBtt, R.string.recommendations_tooltip),
        ))
    }

    /**
     * Colors the play and resume buttons and the current season with the strongest color of
     * the artwork, as on Home. Saved and favorite stay in the accent color: next to the white
     * icons a pale tint would not read as "on".
     */
    private fun tintFromArtwork(
        fragment: Fragment,
        viewModel: ResultViewModel2,
        result: FragmentResultBinding,
        tintSeasons: (Int?) -> Unit,
    ) {
        val root = result.root
        val buttons = listOf(
            result.resultPlayMovie, result.resultResumeSeriesButton, result.resultNextSeriesButton
        )
        val plain = color(root, R.attr.textColor)
        val lightPage =
            ColorUtils.calculateLuminance(color(root, R.attr.primaryBlackBackground)) > 0.5
        var current = plain
        var animator: ValueAnimator? = null

        fun apply(hsl: FloatArray?) {
            val tint = SkiaArtwork.tint(hsl, lightPage)
            val target = tint ?: plain
            if (target == current) return
            animator?.cancel()
            animator = ValueAnimator.ofArgb(current, target).apply {
                duration = 250
                addUpdateListener { step ->
                    current = step.animatedValue as Int
                    val list = ColorStateList.valueOf(current)
                    buttons.forEach { it.backgroundTintList = list }
                }
                start()
            }
            tintSeasons(tint)
        }

        viewModel.page.observe(fragment.viewLifecycleOwner) { page ->
            val data = (page as? Resource.Success)?.value ?: return@observe
            // Upstream hides these together with the episodes, which are now further down.
            result.skiaPrimaryActions.isGone = data.comingSoon
            val known = SkiaArtwork.cached(data.url)
            if (known != null) {
                apply(known)
                return@observe
            }
            val request = ImageRequest.Builder(root.context)
                .data(data.posterBackgroundImage ?: data.posterImage ?: return@observe)
                .httpHeaders(NetworkHeaders.Builder().apply {
                    this["User-Agent"] = USER_AGENT
                    data.posterHeaders?.forEach { (name, value) -> this[name] = value }
                }.build())
                .size(128)
                .allowHardware(false)
                .build()
            fragment.viewLifecycleOwner.lifecycleScope.launch {
                val artwork = SingletonImageLoader.get(root.context).execute(request).image
                    ?: return@launch
                apply(withContext(Dispatchers.Default) {
                    SkiaArtwork.strongestHue(data.url, artwork.toBitmap())
                })
            }
        }
    }

    /**
     * The page content fades in and settles when loading finishes, instead of appearing at
     * once (upstream only toggles result_finish_loading's visibility).
     */
    private fun revealContent(result: FragmentResultBinding) {
        val content = result.resultFinishLoading
        val shift = 16 * content.resources.displayMetrics.density
        val tree = result.root.viewTreeObserver
        val listener = object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (content.visibility != View.VISIBLE) return
                if (result.root.viewTreeObserver.isAlive) {
                    result.root.viewTreeObserver.removeOnGlobalLayoutListener(this)
                }
                content.alpha = 0f
                content.translationY = shift
                content.animate().alpha(1f).translationY(0f).setDuration(360)
                    .setInterpolator(
                        AnimationUtils.loadInterpolator(
                            content.context, R.interpolator.skia_emphasized
                        )
                    ).start()
            }
        }
        if (content.visibility != View.VISIBLE) tree.addOnGlobalLayoutListener(listener)
    }
}
