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

import android.content.Context
import android.graphics.Typeface
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors

/** Scrolling lyrics that sit over the cover. Current line is highlighted, tap a line to seek. */
class LyricsView(context: Context, private val onSeek: (Long) -> Unit) : FrameLayout(context) {
    private val dp = resources.displayMetrics.density
    private val list = RecyclerView(context)
    private val message = TextView(context)
    private val adapter = LineAdapter()
    private var lyrics: Lyrics? = null
    private var current = -1

    init {
        setBackgroundColor(
            MaterialColors.getColor(this, MR.attr.colorSurface).let {
                (it and 0x00FFFFFF) or 0xEE000000.toInt()
            },
        )
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        addView(list, LayoutParams(-1, -1))
        message.gravity = Gravity.CENTER
        message.textSize = 16f
        message.setPadding((24 * dp).toInt(), 0, (24 * dp).toInt(), 0)
        addView(message, LayoutParams(-1, -1))
        // Swallow taps so they don't reach the cover (play/pause) underneath
        isClickable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        list.setPadding(0, h / 3, 0, h / 2)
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
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
    }

    fun setPosition(positionMs: Long) {
        val lyrics = lyrics ?: return
        val index = lyrics.indexAt(positionMs)
        if (index == current) return
        val old = current
        current = index
        if (old >= 0) adapter.notifyItemChanged(old)
        if (index >= 0) {
            adapter.notifyItemChanged(index)
            val scroller =
                object : LinearSmoothScroller(context) {
                    override fun calculateDtToFit(vs: Int, ve: Int, bs: Int, be: Int, pref: Int) =
                        (bs + be) / 2 - (vs + ve) / 2 - height / 12

                    override fun calculateSpeedPerPixel(m: DisplayMetrics) = 80f / m.densityDpi
                }
            scroller.targetPosition = index
            list.layoutManager?.startSmoothScroll(scroller)
        }
    }

    private inner class LineAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = lyrics?.lines?.size ?: 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view =
                TextView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(-1, -2)
                    textSize = 22f
                    gravity = Gravity.CENTER
                    setPadding(
                        (24 * dp).toInt(),
                        (10 * dp).toInt(),
                        (24 * dp).toInt(),
                        (10 * dp).toInt(),
                    )
                    setTextColor(MaterialColors.getColor(this, MR.attr.colorOnSurface))
                }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val line = lyrics?.lines?.get(position) ?: return
            val view = holder.itemView as TextView
            view.text = line.text.ifEmpty { "♪" }
            val synced = lyrics?.synced == true
            val active = position == current
            view.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            view.alpha = if (!synced || active) 1f else 0.45f
            view.setOnClickListener { if (synced) onSeek(line.timeMs) }
        }
    }
}
