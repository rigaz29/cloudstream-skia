package com.lagradost.cloudstream3.skia

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.children
import androidx.core.view.doOnAttach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.DefaultTimeBar
import com.google.android.material.button.MaterialButton
import com.lagradost.cloudstream3.databinding.PlayerCustomLayoutBinding
import kotlinx.coroutines.launch

/**
 * Player controls on glass: dark translucent circles for back, seek and play, and the bottom
 * buttons grouped by purpose in pills. Works on upstream's own views at runtime, because the
 * layout is shared with TV. Called from [SkiaUi.stylePlayerTop], phones only.
 */
object SkiaPlayerControls {
    private const val GLASS = 0xA60B0A0A.toInt()
    private const val HAIRLINE = 0x24FFFFFF
    private const val RIPPLE = 0x33FFFFFF

    /** Height of a pill; the row keeps upstream's 60dp, which the subtitle position relies on. */
    private const val PILL_DP = 44

    fun style(binding: PlayerCustomLayoutBinding) {
        styleScrim(binding)
        styleBack(binding)
        styleCenter(binding)
        styleEpisodesTab(binding)
        groupBottomButtons(binding)
        followTitleColor(binding)
    }

    /**
     * Seek bar, spinner, boost levels and watched episodes in the color of the title.
     */
    private fun followTitleColor(binding: PlayerCustomLayoutBinding) {
        val root = binding.root
        val bar = root.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)
        val tintEpisodes = SkiaEpisodeProgress.attach(binding.playerEpisodeList)

        fun show(color: Int) {
            val list = ColorStateList.valueOf(color)
            bar?.setPlayedColor(color)
            bar?.setScrubberColor(color)
            bar?.setBufferedColor((color and 0x00FFFFFF) or 0x59000000)
            binding.playerBuffering.indeterminateTintList = list
            binding.playerProgressbarLeftLevel2.progressTintList = list
            binding.playerProgressbarRightLevel2.progressTintList = list
            tintEpisodes(color)
        }

        root.doOnAttach { view ->
            view.findViewTreeLifecycleOwner()?.lifecycleScope?.launch {
                SkiaTitleColor.current.collect { title ->
                    SkiaTitleColor.onVideo(view.context, title)?.let(::show)
                }
            }
        }
    }

    /** Darker at the edges, where the controls are, and lighter over the picture. */
    private fun styleScrim(binding: PlayerCustomLayoutBinding) {
        binding.shadowOverlay.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x8C000000.toInt(), 0x4D000000, 0x4D000000, 0xBF000000.toInt())
        )
    }

    /** The circle is smaller than the 70dp touch area and lines up with the title. */
    private fun styleBack(binding: PlayerCustomLayoutBinding) {
        val dp = binding.dp()
        binding.playerGoBackHolder.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = dp(12)
        }
        binding.playerGoBack.apply {
            background = InsetDrawable(glassCircle(dp(1)), dp(12))
            setPadding(dp(23), dp(23), dp(23), dp(23))
        }
    }

    private fun styleCenter(binding: PlayerCustomLayoutBinding) {
        val dp = binding.dp()
        binding.playerPausePlay.apply {
            background = glassCircle(dp(1))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        fun seek(button: ImageButton) {
            button.background = glassCircle(dp(1))
            button.setPadding(dp(9), dp(9), dp(9), dp(9))
            button.updateLayoutParams {
                width = dp(60)
                height = dp(60)
            }
        }
        seek(binding.playerRew)
        seek(binding.playerFfwd)
        listOf(binding.exoRewText, binding.exoFfwdText).forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            it.bringToFront() // upstream draws it under the button, which was see-through
        }
        // Closer to the play button, so the three read as one group.
        binding.playerRewHolder.updateLayoutParams<ConstraintLayout.LayoutParams> {
            matchConstraintPercentWidth = 0.38f
            matchConstraintMaxWidth = dp(260)
            horizontalChainStyle = ConstraintLayout.LayoutParams.CHAIN_PACKED
        }
        binding.playerFfwdHolder.updateLayoutParams<ConstraintLayout.LayoutParams> {
            matchConstraintPercentWidth = 0.38f
            matchConstraintMaxWidth = dp(260)
        }
    }

    /** The handle of the episode list: a tab on the right edge. */
    private fun styleEpisodesTab(binding: PlayerCustomLayoutBinding) {
        val radius = binding.dp()(22).toFloat()
        binding.playerEpisodesButton.background = RippleDrawable(
            ColorStateList.valueOf(RIPPLE),
            glass(binding.dp()(1)).apply {
                cornerRadii = floatArrayOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius)
            },
            null
        )
    }

    /**
     * Lock stays on its own, as upstream leaves only that one on screen while locked. The row
     * starts at the title's edge, so Lock does not move when the others go away.
     */
    private fun groupBottomButtons(binding: PlayerCustomLayoutBinding) {
        val dp = binding.dp()
        val context = binding.root.context

        binding.playerControlsScroll.updateLayoutParams<LinearLayout.LayoutParams> {
            gravity = Gravity.START
        }
        (binding.playerLock.parent as? ViewGroup)?.apply {
            val space = (dp(60) - dp(PILL_DP)) / 2
            setPadding(paddingLeft, space, paddingRight, space)
        }

        binding.playerLock.apply {
            fitInPill(dp)
            updateLayoutParams<LinearLayout.LayoutParams> { marginStart = dp(24) }
            backgroundTintList = ColorStateList.valueOf(GLASS)
            strokeColor = ColorStateList.valueOf(HAIRLINE)
            strokeWidth = dp(1)
        }

        val holder = binding.playerLockHolder
        val row = SkiaPillRow(context)
        listOf(
            listOf(binding.playerSourcesBtt, binding.playerTracksBtt, binding.playerSubtitleOffsetBtt),
            listOf(
                binding.playerResizeBtt, binding.playerRotateBtt, binding.playerSpeedBtt,
                binding.playerCompressorBtt
            ),
            listOf(binding.playerSkipOp, binding.playerSkipEpisode),
        ).forEach { buttons ->
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                background = glass(dp(1)).apply { cornerRadius = dp(PILL_DP).toFloat() / 2 }
            }
            buttons.forEach {
                holder.removeView(it)
                pill.addView(it)
                it.fitInPill(dp)
            }
            row.addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { marginStart = dp(8) }
            )
        }
        // A button upstream adds later stays usable in the old place, after the pills.
        holder.addView(
            row, 0,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { marginEnd = dp(24) }
        )
    }

    private fun MaterialButton.fitInPill(dp: (Int) -> Int) {
        updateLayoutParams<LinearLayout.LayoutParams> {
            height = ViewGroup.LayoutParams.MATCH_PARENT
            marginStart = 0
            marginEnd = 0
        }
        insetTop = 0
        insetBottom = 0
        minWidth = dp(48)
        minimumWidth = dp(48)
        cornerRadius = dp(PILL_DP) / 2
        iconSize = dp(20)
        setPaddingRelative(dp(14), 0, dp(16), 0)
    }

    private fun glass(hairline: Int) = GradientDrawable().apply {
        setColor(GLASS)
        setStroke(hairline, HAIRLINE)
    }

    private fun glassCircle(hairline: Int): Drawable = RippleDrawable(
        ColorStateList.valueOf(RIPPLE),
        glass(hairline).apply { shape = GradientDrawable.OVAL },
        null
    )

    private fun PlayerCustomLayoutBinding.dp(): (Int) -> Int {
        val density = root.resources.displayMetrics.density
        return { (it * density).toInt() }
    }
}

/** A row of pills; one whose buttons are all hidden takes no room. */
@SuppressLint("ViewConstructor")
private class SkiaPillRow(context: Context) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        children.forEach { pill ->
            val used = (pill as? ViewGroup)?.children?.any { it.isVisible } == true
            if (pill.isVisible != used) pill.isVisible = used
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
