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
import android.icu.text.Transliterator
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import org.oxycblt.auxio.ui.retro.pixelSteps

/**
 * Scrolling lyrics. The current line is big and accented, lines fade out the further they are from
 * it, tapping a line seeks there. Touching the list pauses the auto scroll for a bit.
 */
class LyricsView(context: Context, private val onSeek: (Long) -> Unit) : FrameLayout(context) {
    private val dp = resources.displayMetrics.density
    private val list = RecyclerView(context)
    private val message = TextView(context)
    private val adapter = LineAdapter()
    var accent: Int = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val plain: Int = MaterialColors.getColor(this, MR.attr.colorOnSurface)
    private val colors = ArgbEvaluator()
    private var lyrics: Lyrics? = null
    private val romanizer: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull()
    }
    private val romanCache = HashMap<String, String>()
    private var __japanese = false
    private var __loadingReader = false
    /** Show the lines written in latin letters. */
    var romanized = false
        set(value) {
            if (field == value) return
            field = value
            adapter.notifyDataSetChanged()
        }

    /** Shifts timed lyrics, positive shows them later. */
    var offsetMs = 0L
        set(value) {
            field = value
            setPosition(__positionMs)
        }

    private var current = -1
    private var __positionMs = 0L
    private var __query = ""
    private var __matches = emptyList<Int>()
    private var __match = -1
    /** Which match is shown out of how many, empty when not searching. */
    val matchLabel: String
        get() = if (__query.isEmpty()) "" else "${__match + 1}/${__matches.size}"

    private var __userScrolling = false
    private var __glide: ValueAnimator? = null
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
                        __glide?.cancel()
                        removeCallbacks(__resumeAutoScroll)
                    } else if (newState == RecyclerView.SCROLL_STATE_IDLE && __userScrolling) {
                        // Give them a moment to read before pulling back to the current line
                        removeCallbacks(__resumeAutoScroll)
                        postDelayed(__resumeAutoScroll, 3500)
                    }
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
        __glide?.cancel()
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
        romanCache.clear()
        __query = ""
        __matches = emptyList()
        __match = -1
        __japanese = JapaneseReader.isJapanese(lyrics?.lines?.map { it.text }.orEmpty())
        current = -1
        __userScrolling = false
        __glide?.cancel()
        removeCallbacks(__resumeAutoScroll)
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
    }

    /** Marks every line with [query] and jumps to the first, blank goes back to following along. */
    fun search(query: String) {
        val next: String = query.trim()
        if (next == __query) return
        __query = next
        __matches =
            if (next.isEmpty()) emptyList()
            else
                lyrics?.lines.orEmpty().indices.filter { i ->
                    val text: String = lyrics?.lines?.get(i)?.text.orEmpty()
                    // The written form counts too while romanized
                    text.contains(next, true) || shown(text).contains(next, true)
                }
        __match = if (__matches.isEmpty()) -1 else 0
        __userScrolling = false
        removeCallbacks(__resumeAutoScroll)
        adapter.notifyDataSetChanged()
        if (next.isEmpty()) scrollToCurrent(false) else showMatch()
    }

    fun moveMatch(step: Int) {
        if (__matches.isEmpty()) return
        __match = (__match + step).mod(__matches.size)
        adapter.notifyDataSetChanged()
        showMatch()
    }

    private fun showMatch() {
        val line: Int = __matches.getOrNull(__match) ?: return
        __glide?.cancel()
        (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(line, 0)
    }

    private fun marked(text: String, position: Int): CharSequence {
        if (__query.isEmpty() || position !in __matches) return text
        val strength: Int = if (position == __matches.getOrNull(__match)) 200 else 80
        val marked = SpannableString(text)
        var at: Int = text.indexOf(__query, 0, true)
        // Only matched in the written form, mark the whole line
        val whole: Boolean = at < 0
        if (whole) at = 0
        while (at >= 0 && at < text.length) {
            val end: Int = if (whole) text.length else at + __query.length
            val span = BackgroundColorSpan(ColorUtils.setAlphaComponent(accent, strength))
            marked.setSpan(span, at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            at = text.indexOf(__query, end, true)
        }
        return marked
    }

    /** Whether the list is scrolled away from its top. */
    fun canScrollUp(): Boolean = list.canScrollVertically(-1)

    /** Jump straight to the current line, no animation. For when the panel is opened. */
    fun snapToCurrent() {
        if (current < 0) return
        list.post {
            __glide?.cancel()
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(current, 0)
            list.post { list.scrollBy(0, distanceToCurrent()) }
        }
    }

    fun setPosition(positionMs: Long) {
        __positionMs = positionMs
        val lyrics = lyrics ?: return
        val index = lyrics.indexAt(positionMs - offsetMs)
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
        // Search results stay put
        if (current < 0 || __query.isNotEmpty()) return
        __glide?.cancel()
        val manager = list.layoutManager as LinearLayoutManager
        if (!smooth) {
            manager.scrollToPositionWithOffset(current, 0)
            list.post { list.scrollBy(0, distanceToCurrent()) }
            return
        }
        if (manager.findViewByPosition(current) != null) {
            glide()
            return
        }
        // Bring a far off line close first, so there's only a short way to glide
        val below: Boolean = current > manager.findLastVisibleItemPosition()
        manager.scrollToPositionWithOffset(
            current,
            if (below) list.height / 3 else -list.height / 4,
        )
        list.post { glide() }
    }

    // The current line sits a third of the way down
    private fun distanceToCurrent(): Int {
        val line: View = list.layoutManager?.findViewByPosition(current) ?: return 0
        return (line.top + line.bottom) / 2 - list.height / 3
    }

    // Lerps there, quick at first and easing in, done within half a second
    private fun glide() {
        val distance: Int = distanceToCurrent()
        var moved = 0
        __glide?.cancel()
        __glide =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 450
                interpolator = DecelerateInterpolator(2f)
                pixelSteps(context)
                addUpdateListener {
                    val next: Int = (distance * (it.animatedValue as Float)).toInt()
                    list.scrollBy(0, next - moved)
                    moved = next
                }
                start()
            }
    }

    private fun style(view: TextView, position: Int, animate: Boolean) {
        val synced = lyrics?.synced == true
        val searching: Boolean = __query.isNotEmpty()
        val distance: Int = if (current < 0) 3 else abs(position - current)
        val active: Boolean = synced && !searching && position == current
        val alpha: Float =
            when {
                searching -> if (position in __matches) 1f else 0.28f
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
            .pixelSteps(context)
            .start()
        val from: Int = view.currentTextColor
        if (from != color) {
            val anim = ValueAnimator.ofFloat(0f, 1f)
            anim.duration = 260
            anim.pixelSteps(context)
            anim.addUpdateListener {
                view.setTextColor(colors.evaluate(it.animatedFraction, from, color) as Int)
            }
            view.tag = anim
            anim.start()
        }
    }

    private fun shown(text: String): String {
        if (!romanized) return text
        val converter: Transliterator = romanizer ?: return text
        // Shows as written until the dictionary is in
        if (__japanese && !JapaneseReader.isReady) {
            loadReader()
            return text
        }
        return romanCache.getOrPut(text) {
            converter.transliterate(if (__japanese) JapaneseReader.toKana(text) else text)
        }
    }

    private fun loadReader() {
        if (__loadingReader) return
        __loadingReader = true
        JapaneseReader.load {
            __loadingReader = false
            adapter.notifyDataSetChanged()
        }
    }

    private inner class LineAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = lyrics?.lines?.size ?: 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view =
                TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, -2)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                    typeface =
                        android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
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
            view.text = marked(shown(line.text).ifEmpty { "\u266A" }, position)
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
                        .pixelSteps(context)
                        .withEndAction {
                            view
                                .animate()
                                .scaleX(if (position == current) 1.12f else 1f)
                                .scaleY(if (position == current) 1.12f else 1f)
                                .setDuration(220)
                                .setInterpolator(OvershootInterpolator(2f))
                                .pixelSteps(context)
                                .start()
                        }
                        .start()
                    __userScrolling = false
                    removeCallbacks(__resumeAutoScroll)
                    onSeek((line.timeMs + offsetMs).coerceAtLeast(0))
                }
                view.isClickable = true
            } else {
                view.setOnClickListener(null)
                view.isClickable = false
            }
        }
    }
}
