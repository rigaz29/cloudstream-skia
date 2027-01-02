package com.lagradost.cloudstream3.skia

import android.content.res.ColorStateList
import android.view.View
import android.widget.ProgressBar
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.R

/** Colors the watched line of the rows in an episode list, whose adapter is upstream's. */
object SkiaEpisodeProgress {
    /** Returns the setter for the color; until it is called the rows keep the accent. */
    fun attach(list: RecyclerView): (Int) -> Unit {
        var color: ColorStateList? = null

        fun tint(row: View) {
            val wanted = color ?: return
            row.findViewById<ProgressBar>(R.id.episode_progress)?.progressTintList = wanted
        }

        list.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = tint(view)
                override fun onChildViewDetachedFromWindow(view: View) = Unit
            }
        )
        return {
            color = ColorStateList.valueOf(it)
            list.children.forEach(::tint)
        }
    }
}
