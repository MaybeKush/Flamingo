/*
 * Copyright (c) 2021 Auxio Project
 * SearchAdapter.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.adapter.SimpleDiffCallback
import org.oxycblt.auxio.list.recycler.AlbumViewHolder
import org.oxycblt.auxio.list.recycler.ArtistViewHolder
import org.oxycblt.auxio.list.recycler.BasicHeaderViewHolder
import org.oxycblt.auxio.list.recycler.DividerViewHolder
import org.oxycblt.auxio.list.recycler.GenreViewHolder
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PlaylistViewHolder
import org.oxycblt.auxio.list.recycler.SongViewHolder
import org.oxycblt.auxio.util.getColorCompat
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

/**
 * An adapter that displays search results.
 *
 * @param listener An [SelectableListListener] to bind interactions to.
 * @author Alexander Capehart (OxygenCobalt)
 */
class SearchAdapter(private val listener: SelectableListListener<Music>) :
    SelectionIndicatorAdapter<Item, RecyclerView.ViewHolder>(DIFF_CALLBACK) {
    var zoom = ListZoom.DEFAULT
        set(value) {
            field = value
            // Same holders keep their rows, a full reset reshuffles them and every cover reloads
            notifyItemRangeChanged(0, itemCount)
        }

    var matches: Map<Music, SearchEngine.Match> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_MATCH)
        }

    // Plays and stars only show from the stats zoom up
    @SuppressLint("NotifyDataSetChanged")
    fun refreshStats() {
        if (!ListZoom.isGrid(zoom)) notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) =
        when (getItem(position)) {
            is Song -> SongViewHolder.VIEW_TYPE
            is Album -> AlbumViewHolder.VIEW_TYPE
            is Artist -> ArtistViewHolder.VIEW_TYPE
            is Genre -> GenreViewHolder.VIEW_TYPE
            is Playlist -> PlaylistViewHolder.VIEW_TYPE
            is PlainDivider -> DividerViewHolder.VIEW_TYPE
            is BasicHeader -> BasicHeaderViewHolder.VIEW_TYPE
            else -> super.getItemViewType(position)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        when (viewType) {
            SongViewHolder.VIEW_TYPE -> SongViewHolder.from(parent)
            AlbumViewHolder.VIEW_TYPE -> AlbumViewHolder.from(parent)
            ArtistViewHolder.VIEW_TYPE -> ArtistViewHolder.from(parent)
            GenreViewHolder.VIEW_TYPE -> GenreViewHolder.from(parent)
            PlaylistViewHolder.VIEW_TYPE -> PlaylistViewHolder.from(parent)
            DividerViewHolder.VIEW_TYPE -> DividerViewHolder.from(parent)
            BasicHeaderViewHolder.VIEW_TYPE -> BasicHeaderViewHolder.from(parent)
            else -> error("Invalid item type $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is Song -> (holder as SongViewHolder).bind(item, listener, zoom, showMenu = false)
            is Album -> (holder as AlbumViewHolder).bind(item, listener, zoom, showMenu = false)
            is Artist -> (holder as ArtistViewHolder).bind(item, listener, zoom, showMenu = false)
            is Genre -> (holder as GenreViewHolder).bind(item, listener, zoom, showMenu = false)
            is Playlist ->
                (holder as PlaylistViewHolder).bind(item, listener, zoom, showMenu = false)
            is BasicHeader -> (holder as BasicHeaderViewHolder).bind(item)
        }
        showMatch(holder, position)
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: List<Any>,
    ) {
        super.onBindViewHolder(holder, position, payloads)
        if (PAYLOAD_MATCH in payloads) showMatch(holder, position)
    }

    private fun showMatch(holder: RecyclerView.ViewHolder, position: Int) {
        val item: Item = getItem(position)
        if (item !is Music) return
        val row: View = holder.itemView
        val isSong: Boolean = item is Song
        val name: TextView = row.findViewById(if (isSong) R.id.song_name else R.id.parent_name)
        val info: TextView = row.findViewById(if (isSong) R.id.song_info else R.id.parent_info)
        name.removeMatch()
        info.removeMatch()
        val match: SearchEngine.Match = matches[item] ?: return
        val inLyrics: Boolean = match.where == SearchEngine.Where.LYRICS
        val label: String =
            row.context.getString(
                if (inLyrics) R.string.fmt_match_lyrics else R.string.fmt_match,
                match.percent,
            )
        val colors: ColorStateList = row.context.getColorCompat(R.color.sel_row_rating)
        // The smallest rows only have the name
        val line: TextView = if (info.isVisible) info else name
        line.text = buildSpannedString {
            inSpans(MatchSpan(colors)) { append("$label  ") }
            append(line.text)
        }
    }

    private fun TextView.removeMatch() {
        val shown: Spanned = text as? Spanned ?: return
        val span: MatchSpan =
            shown.getSpans(0, shown.length, MatchSpan::class.java).firstOrNull() ?: return
        text = shown.subSequence(shown.getSpanEnd(span), shown.length).toString()
    }

    // Follows the row's state, the playing row is filled with the same pink
    private class MatchSpan(private val colors: ColorStateList) : CharacterStyle() {
        override fun updateDrawState(paint: TextPaint) {
            paint.color = colors.getColorForState(paint.drawableState, colors.defaultColor)
        }
    }

    private companion object {
        val PAYLOAD_MATCH = Any()

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Item>() {
                override fun areContentsTheSame(oldItem: Item, newItem: Item) =
                    when (oldItem) {
                        is Song if newItem is Song ->
                            SongViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Album if newItem is Album ->
                            AlbumViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Artist if newItem is Artist ->
                            ArtistViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Genre if newItem is Genre ->
                            GenreViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Playlist if newItem is Playlist ->
                            PlaylistViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is PlainDivider if newItem is PlainDivider ->
                            DividerViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is BasicHeader if newItem is BasicHeader ->
                            BasicHeaderViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        else -> false
                    }
            }
    }
}
