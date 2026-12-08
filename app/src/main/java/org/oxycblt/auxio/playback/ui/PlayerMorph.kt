/*
 * Copyright (c) 2026 Auxio Project
 * PlayerMorph.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.ui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.Ghost
import org.oxycblt.auxio.ui.coverGhost
import org.oxycblt.auxio.ui.spotOf
import org.oxycblt.auxio.ui.textGhost

/** Carries the cover and titles between the mini player and the full one as the sheet moves. */
class PlayerMorph(private val sheet: ViewGroup, private val bar: View, private val panel: View) {
    private val __ghosts = mutableListOf<Ghost>()
    private val __hidden = mutableListOf<View>()

    fun update(ratio: Float) {
        if (ratio <= 0.001f || ratio >= 0.999f) {
            stop()
            return
        }
        if (__ghosts.isEmpty()) start()
        __hidden.forEach { it.alpha = 0f }
        __ghosts.forEach { it.place(ratio) }
    }

    fun stop() {
        if (__ghosts.isEmpty()) return
        __ghosts.forEach { sheet.overlay.remove(it.view) }
        __hidden.forEach { it.alpha = 1f }
        __ghosts.clear()
        __hidden.clear()
    }

    private fun start() {
        val pager: ViewPager2 = panel.findViewById(R.id.playback_pager) ?: return
        val page: RecyclerView.ViewHolder? =
            (pager.getChildAt(0) as? RecyclerView)?.findViewHolderForAdapterPosition(
                pager.currentItem,
            )
        val fullCover: View = page?.itemView?.findViewById(R.id.cover) ?: return
        val miniCover: View = bar.findViewById(R.id.playback_cover) ?: return
        if (fullCover.width == 0 || miniCover.width == 0) return

        val cover: ImageView? = coverGhost(fullCover) ?: coverGhost(miniCover)
        if (cover != null) {
            __ghosts.add(Ghost(cover, sheet.spotOf(miniCover), sheet.spotOf(fullCover)))
            __hidden.add(miniCover)
            __hidden.add(pager)
            panel.findViewById<View>(R.id.playback_fade_top)?.let(__hidden::add)
            panel.findViewById<View>(R.id.playback_fade_bottom)?.let(__hidden::add)
            panel.findViewById<View>(R.id.playback_normalized)?.let(__hidden::add)
        }
        carry(R.id.playback_song, R.id.playback_song)
        carry(R.id.playback_info, R.id.playback_artist)
        __ghosts.forEach { sheet.overlay.add(it.view) }
    }

    private fun carry(miniId: Int, fullId: Int) {
        val mini: TextView = bar.findViewById(miniId) ?: return
        val full: TextView = panel.findViewById(fullId) ?: return
        if (mini.width == 0 || full.width == 0) return
        __ghosts.add(Ghost(textGhost(full), sheet.spotOf(mini), sheet.spotOf(full)))
        __hidden.add(mini)
        __hidden.add(full)
    }
}
