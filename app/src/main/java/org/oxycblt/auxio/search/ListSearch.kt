/*
 * Copyright (c) 2026 Auxio Project
 * ListSearch.kt is part of Auxio.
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
 
package org.oxycblt.auxio.search

import android.content.Context
import android.graphics.drawable.InsetDrawable
import android.view.inputmethod.InputMethodManager
import androidx.annotation.StringRes
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import org.oxycblt.auxio.databinding.ViewListSearchBinding
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.ui.retro.PixelField
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

/** The bar that filters the list under it without leaving the page. */
class ListSearch(
    private val binding: ViewListSearchBinding,
    @StringRes hintRes: Int,
    onQuery: (String?) -> Unit,
) {
    private val __imm = binding.root.context.getSystemServiceCompat(InputMethodManager::class)
    private var __open = false

    init {
        binding.listSearchText.setHint(hintRes)
        binding.listSearchText.doAfterTextChanged { if (__open) onQuery(it?.toString().orEmpty()) }
        binding.root.setNavigationOnClickListener { onQuery(null) }
        if (binding.root.context.isRetro) pixelateField()
    }

    // Same box as the library search, the bare text had nothing to show where the bar is
    private fun pixelateField() {
        val dp: Float = binding.root.resources.displayMetrics.density
        binding.listSearchText.apply {
            // Match parent only wraps the text line here, the box needs its own height
            updateLayoutParams { height = (44 * dp).toInt() }
            background = InsetDrawable(PixelField(context), 0, 0, (8 * dp).toInt(), 0)
            setPaddingRelative((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
        }
    }

    fun show(query: String?) {
        if (query == null) {
            if (!__open) return
            __open = false
            binding.listSearchText.text = null
            hideKeyboard()
            return
        }
        if (__open) return
        binding.listSearchText.setText(query)
        __open = true
        // Can't be focused until the bar has finished fading in
        binding.listSearchText.postDelayed(::focus, 250)
    }

    fun hideKeyboard() {
        __imm.hideSoftInputFromWindow(binding.listSearchText.windowToken, 0)
        binding.listSearchText.clearFocus()
    }

    private fun focus() {
        if (!__open || !binding.listSearchText.requestFocus()) return
        __imm.showSoftInput(binding.listSearchText, InputMethodManager.SHOW_IMPLICIT)
    }
}

fun List<Song>.songsMatching(context: Context, query: String): List<Song> = filter { song ->
    val artists: String = song.artists.joinToString(" ") { it.name.resolve(context) }
    "${song.name.resolve(context)} $artists ${song.album.name.resolve(context)}".hasWords(query)
}

fun List<Playlist>.playlistsMatching(context: Context, query: String?): List<Playlist> =
    if (query == null) this else filter { it.name.resolve(context).hasWords(query) }

// Every word has to be in there somewhere
private fun String.hasWords(query: String): Boolean =
    query.split(' ').all { contains(it, ignoreCase = true) }
