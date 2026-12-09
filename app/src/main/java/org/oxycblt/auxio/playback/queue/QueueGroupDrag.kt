/*
 * Copyright (c) 2026 Auxio Project
 * QueueGroupDrag.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.queue

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.ui.MORPH_MS
import org.oxycblt.auxio.ui.morphInterpolator
import org.oxycblt.musikr.Song

/**
 * Dragging a song only moves the rows, the queue changes once when it's dropped. Dragging a picked
 * song takes the rest with it, they fold into the held row and come back out where it lands.
 */
class QueueGroupDrag(
    private val recycler: RecyclerView,
    private val adapter: QueueAdapter,
    private val holder: RecyclerView.ViewHolder,
    val positions: Set<Int>,
    private val queue: List<Song>,
    private val index: Int,
    private val added: List<Boolean>,
    private var __gap: Int,
    private val onShow: (Set<Int>, Int, Int) -> Unit,
) {
    // Queue positions, in the order the rows are in right now
    private val order: MutableList<Int> = queue.indices.toMutableList()
    private val held: Int = holder.bindingAdapterPosition
    private val others: Set<Int> = positions - held
    private var __animator: ValueAnimator? = null
    private var __folded = false
    private var __done = false

    var started = false
        private set

    fun merge() {
        if (started || __done) return
        started = true
        if (others.isEmpty()) {
            __folded = true
            show()
            return
        }
        val rows: List<View> =
            recycler.children
                .filter {
                    val at: Int = recycler.getChildAdapterPosition(it)
                    at >= 0 && order[at] in others
                }
                .toList()
        show()
        val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = MORPH_MS
        animator.interpolator = morphInterpolator()
        animator.addUpdateListener { running ->
            val fraction: Float = running.animatedValue as Float
            // Wherever the finger has the held row by now
            val target: Float = holder.itemView.top + holder.itemView.translationY
            for (row in rows) {
                row.translationY = (target - row.top) * fraction
                row.alpha = ((1f - fraction) / FADE_PART).coerceAtMost(1f)
            }
        }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    fold()
                }
            },
        )
        __animator = animator
        animator.start()
    }

    fun move(from: Int, to: Int) {
        if (__gap >= 0) {
            if (from < __gap) __gap--
            if (to < __gap) __gap++
        }
        order.add(to, order.removeAt(from))
        adapter.update(songs(), UpdateInstructions.Move(from, to))
        show()
    }

    /** @return How many of the other songs end up above the group. */
    fun finish(): Int {
        __done = true
        __animator?.end()
        fold()
        return order.indexOf(held)
    }

    // The caller has to put the full list back
    fun cancel() {
        __done = true
        __animator?.removeAllListeners()
        __animator?.cancel()
        recycler.children.forEach {
            it.translationY = 0f
            it.alpha = 1f
        }
    }

    private fun fold() {
        if (__folded) return
        __folded = true
        val top: Int = holder.itemView.top
        for (at in order.indices.reversed()) {
            if (order[at] !in others) continue
            order.removeAt(at)
            if (at < __gap) __gap--
            adapter.update(songs(), UpdateInstructions.Remove(at, 1))
        }
        show()
        // Rows leaving from above would pull the held one's spot away from the finger
        recycler.doOnPreDraw { if (!__done) recycler.scrollBy(0, holder.itemView.top - top) }
    }

    private fun songs(): List<Song> = order.map { queue[it] }

    private fun show() {
        // A lone song shouldn't look picked
        val marked: Set<Int> = if (others.isEmpty()) setOf() else setOf(order.indexOf(held))
        adapter.preview(
            order.indexOf(index),
            marked,
            order.map { added.getOrElse(it) { false } },
        )
        onShow(marked, order.size, __gap)
    }

    private companion object {
        // Rows stay solid until this close to the held one
        const val FADE_PART = 0.3f
    }
}
