/*
 * Copyright (c) 2026 Auxio Project
 * LyricsView.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.playback.lyrics

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import kotlin.math.abs

/**
 * Scrolling lyrics. The current line is big and accented, lines fade out the further they are from
 * it, tapping a line seeks there. Touching the list pauses the auto scroll for a bit.
 */
class LyricsView(context: Context, private val onSeek: (Long) -> Unit) : FrameLayout(context) {
    private val dp = resources.displayMetrics.density
    private val list = RecyclerView(context)
    private val message = TextView(context)
    private val adapter = LineAdapter()
    private val accent: Int = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val plain: Int = MaterialColors.getColor(this, MR.attr.colorOnSurface)
    private val colors = ArgbEvaluator()
    var onPullDown: () -> Unit = {}
    private var lyrics: Lyrics? = null
    private var current = -1
    private var __userScrolling = false
    private val __resumeAutoScroll = Runnable {
        __userScrolling = false
        scrollToCurrent(true)
    }

    init {
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        list.overScrollMode = OVER_SCROLL_NEVER
        list.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                        __userScrolling = true
                        removeCallbacks(__resumeAutoScroll)
                    } else if (newState == RecyclerView.SCROLL_STATE_IDLE && __userScrolling) {
                        // Give them a moment to read before pulling back to the current line
                        removeCallbacks(__resumeAutoScroll)
                        postDelayed(__resumeAutoScroll, 3500)
                    }
                }
            },
        )
        list.addOnItemTouchListener(
            object : RecyclerView.SimpleOnItemTouchListener() {
                private var downY = 0f
                private var fired = false

                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            downY = e.y
                            fired = false
                        }
                        MotionEvent.ACTION_MOVE ->
                            if (!fired && !rv.canScrollVertically(-1) && e.y - downY > 90 * dp) {
                                fired = true
                                onPullDown()
                            }
                    }
                    return false
                }
            },
        )
        addView(list, LayoutParams(-1, -1))
        message.gravity = Gravity.CENTER
        message.textSize = 16f
        message.setTextColor(plain)
        message.setPadding((24 * dp).toInt(), 0, (24 * dp).toInt(), 0)
        addView(message, LayoutParams(-1, -1))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        list.setPadding(0, h / 3, 0, h / 2)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(__resumeAutoScroll)
    }

    fun showMessage(text: String?, onClick: (() -> Unit)? = null) {
        message.text = text
        message.visibility = if (text == null) GONE else VISIBLE
        list.visibility = if (text == null) VISIBLE else GONE
        message.setOnClickListener { onClick?.invoke() }
        message.isClickable = onClick != null
    }

    fun setLyrics(lyrics: Lyrics?) {
        this.lyrics = lyrics
        current = -1
        __userScrolling = false
        removeCallbacks(__resumeAutoScroll)
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
    }

    /** Jump straight to the current line, no animation. For when the panel is opened. */
    fun snapToCurrent() {
        if (current < 0) return
        list.post {
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(
                current,
                list.height / 3 - (list.height / 12),
            )
        }
    }

    fun setPosition(positionMs: Long) {
        val lyrics = lyrics ?: return
        val index = lyrics.indexAt(positionMs)
        if (index == current) return
        current = index
        // Restyle what's on screen right now, new rows get styled when they bind
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(child)
            if (pos != RecyclerView.NO_POSITION) style(child as TextView, pos, true)
        }
        if (index >= 0 && !__userScrolling) scrollToCurrent(true)
    }

    private fun scrollToCurrent(smooth: Boolean) {
        if (current < 0) return
        val manager = list.layoutManager as LinearLayoutManager
        if (!smooth) {
            manager.scrollToPositionWithOffset(current, list.height / 3 - (list.height / 12))
            return
        }
        val scroller =
            object : LinearSmoothScroller(context) {
                override fun calculateDtToFit(vs: Int, ve: Int, bs: Int, be: Int, pref: Int) =
                    (bs + be) / 2 - (vs + ve) / 2 - height / 12

                override fun calculateSpeedPerPixel(m: DisplayMetrics) = 60f / m.densityDpi

                override fun calculateTimeForDeceleration(dx: Int) =
                    super.calculateTimeForDeceleration(dx).coerceAtLeast(220)
            }
        scroller.targetPosition = current
        manager.startSmoothScroll(scroller)
    }

    private fun style(view: TextView, position: Int, animate: Boolean) {
        val synced = lyrics?.synced == true
        val distance: Int = if (current < 0) 3 else abs(position - current)
        val active: Boolean = synced && position == current
        val alpha: Float =
            when {
                !synced -> 1f
                distance == 0 -> 1f
                distance == 1 -> 0.6f
                distance == 2 -> 0.42f
                else -> 0.28f
            }
        val scale: Float = if (active) 1.12f else 1f
        val color: Int = if (active) accent else plain
        view.animate().cancel()
        (view.tag as? ValueAnimator)?.cancel()
        if (!animate) {
            view.alpha = alpha
            view.scaleX = scale
            view.scaleY = scale
            view.setTextColor(color)
            return
        }
        view
            .animate()
            .alpha(alpha)
            .scaleX(scale)
            .scaleY(scale)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator())
            .start()
        val from: Int = view.currentTextColor
        if (from != color) {
            val anim = ValueAnimator.ofFloat(0f, 1f)
            anim.duration = 260
            anim.addUpdateListener {
                view.setTextColor(colors.evaluate(it.animatedFraction, from, color) as Int)
            }
            view.tag = anim
            anim.start()
        }
    }

    private inner class LineAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = lyrics?.lines?.size ?: 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view =
                TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, -2)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(
                        (28 * dp).toInt(),
                        (12 * dp).toInt(),
                        (28 * dp).toInt(),
                        (12 * dp).toInt(),
                    )
                    setTextColor(plain)
                }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val line = lyrics?.lines?.get(position) ?: return
            val view = holder.itemView as TextView
            view.text = line.text.ifEmpty { "\u266A" }
            style(view, position, false)
            val synced = lyrics?.synced == true
            if (synced) {
                view.setOnClickListener {
                    // Quick press feedback, then jump to the line
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    view
                        .animate()
                        .scaleX(1.2f)
                        .scaleY(1.2f)
                        .setDuration(90)
                        .withEndAction {
                            view
                                .animate()
                                .scaleX(if (position == current) 1.12f else 1f)
                                .scaleY(if (position == current) 1.12f else 1f)
                                .setDuration(220)
                                .setInterpolator(OvershootInterpolator(2f))
                                .start()
                        }
                        .start()
                    __userScrolling = false
                    removeCallbacks(__resumeAutoScroll)
                    onSeek(line.timeMs)
                }
                view.isClickable = true
            } else {
                view.setOnClickListener(null)
                view.isClickable = false
            }
        }
    }
}
