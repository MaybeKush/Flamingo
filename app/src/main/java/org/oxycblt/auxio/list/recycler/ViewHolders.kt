/*
 * Copyright (c) 2022 Auxio Project
 * ViewHolders.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.recycler

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.divider.MaterialDivider
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemHeaderBinding
import org.oxycblt.auxio.databinding.ItemParentBinding
import org.oxycblt.auxio.databinding.ItemSongBinding
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.adapter.SimpleDiffCallback
import org.oxycblt.auxio.music.areNamesTheSame
import org.oxycblt.auxio.music.artistLine
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.formatDurationMs
import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.SortStats
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.inflater
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

/**
 * A [RecyclerView.ViewHolder] that displays a [Song]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class SongViewHolder private constructor(private val binding: ItemSongBinding) :
    SelectionIndicatorAdapter.ViewHolder(binding.root) {
    private val row = SongRow(binding)

    /**
     * Bind new data to this instance.
     *
     * @param song The new [Song] to bind.
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    fun bind(
        song: Song,
        listener: SelectableListListener<Song>,
        zoom: Int = ListZoom.DEFAULT,
        stats: SongStats? = null,
        showMenu: Boolean = false,
    ) {
        listener.bind(song, this, menuButton = binding.songMenu)
        row.bind(song, zoom, stats, showMenu)
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.root.isSelected = isActive
        binding.songAlbumCover.setPlaying(isPlaying)
    }

    override fun updateSelectionIndicator(isSelected: Boolean) {
        binding.root.isActivated = isSelected
        // Selection badge sits in the same corner
        binding.songCoverRating.alpha = if (isSelected) 0f else 1f
    }

    override fun updateSecondaryIndicator(isSecondary: Boolean) {
        // Only the title, the whole row activated means selected
        binding.songName.isActivated = isSecondary || binding.root.isActivated
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_SONG

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            SongViewHolder(ItemSongBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Song>() {
                override fun areContentsTheSame(oldItem: Song, newItem: Song) =
                    oldItem.name == newItem.name && oldItem.artists.areNamesTheSame(newItem.artists)
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [Album]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class AlbumViewHolder private constructor(private val binding: ItemParentBinding) :
    SelectionIndicatorAdapter.ViewHolder(binding.root) {
    private val layout = parentLayout(binding)

    /**
     * Bind new data to this instance.
     *
     * @param album The new [Album] to bind.
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    fun bind(
        album: Album,
        listener: SelectableListListener<Album>,
        zoom: Int = ListZoom.DEFAULT,
        showMenu: Boolean = false,
    ) {
        applyParentZoom(binding, layout, zoom, showMenu)
        listener.bind(album, this, menuButton = binding.parentMenu)
        binding.parentImage.bind(album)
        binding.parentName.text = album.name.resolve(binding.context)
        binding.parentInfo.text = album.artists.resolveNames(binding.context)
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.root.isSelected = isActive
        binding.parentImage.setPlaying(isPlaying)
    }

    override fun updateSelectionIndicator(isSelected: Boolean) {
        binding.root.isActivated = isSelected
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_ALBUM

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            AlbumViewHolder(ItemParentBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Album>() {
                override fun areContentsTheSame(oldItem: Album, newItem: Album) =
                    oldItem.name == newItem.name &&
                        oldItem.artists.areNamesTheSame(newItem.artists) &&
                        oldItem.releaseType == newItem.releaseType
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [Artist]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class ArtistViewHolder private constructor(private val binding: ItemParentBinding) :
    SelectionIndicatorAdapter.ViewHolder(binding.root) {
    private val layout = parentLayout(binding)

    /**
     * Bind new data to this instance.
     *
     * @param artist The new [Artist] to bind.
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    fun bind(
        artist: Artist,
        listener: SelectableListListener<Artist>,
        zoom: Int = ListZoom.DEFAULT,
        showMenu: Boolean = false,
    ) {
        applyParentZoom(binding, layout, zoom, showMenu)
        listener.bind(artist, this, menuButton = binding.parentMenu)
        binding.parentImage.bind(artist)
        binding.parentName.text = artist.name.resolve(binding.context)
        binding.parentInfo.text =
            binding.context.getString(
                R.string.fmt_two,
                if (artist.explicitAlbums.isNotEmpty()) {
                    binding.context.getPlural(R.plurals.fmt_album_count, artist.explicitAlbums.size)
                } else {
                    binding.context.getString(R.string.def_album_count)
                },
                if (artist.songs.isNotEmpty()) {
                    binding.context.getPlural(R.plurals.fmt_song_count, artist.songs.size)
                } else {
                    binding.context.getString(R.string.def_song_count)
                },
            )
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.root.isSelected = isActive
        binding.parentImage.setPlaying(isPlaying)
    }

    override fun updateSelectionIndicator(isSelected: Boolean) {
        binding.root.isActivated = isSelected
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_ARTIST

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            ArtistViewHolder(ItemParentBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Artist>() {
                override fun areContentsTheSame(oldItem: Artist, newItem: Artist) =
                    oldItem.name == newItem.name &&
                        oldItem.explicitAlbums.size == newItem.explicitAlbums.size &&
                        oldItem.songs.size == newItem.songs.size
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [Genre]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class GenreViewHolder private constructor(private val binding: ItemParentBinding) :
    SelectionIndicatorAdapter.ViewHolder(binding.root) {
    private val layout = parentLayout(binding)

    /**
     * Bind new data to this instance.
     *
     * @param genre The new [Genre] to bind.
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    fun bind(
        genre: Genre,
        listener: SelectableListListener<Genre>,
        zoom: Int = ListZoom.DEFAULT,
        showMenu: Boolean = false,
    ) {
        applyParentZoom(binding, layout, zoom, showMenu)
        listener.bind(genre, this, menuButton = binding.parentMenu)
        binding.parentImage.bind(genre)
        binding.parentName.text = genre.name.resolve(binding.context)
        binding.parentInfo.text =
            binding.context.getString(
                R.string.fmt_two,
                binding.context.getPlural(R.plurals.fmt_artist_count, genre.artists.size),
                binding.context.getPlural(R.plurals.fmt_song_count, genre.songs.size),
            )
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.root.isSelected = isActive
        binding.parentImage.setPlaying(isPlaying)
    }

    override fun updateSelectionIndicator(isSelected: Boolean) {
        binding.root.isActivated = isSelected
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_GENRE

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            GenreViewHolder(ItemParentBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Genre>() {
                override fun areContentsTheSame(oldItem: Genre, newItem: Genre) =
                    oldItem.name == newItem.name &&
                        oldItem.artists.size == newItem.artists.size &&
                        oldItem.songs.size == newItem.songs.size
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [Playlist]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class PlaylistViewHolder private constructor(private val binding: ItemParentBinding) :
    SelectionIndicatorAdapter.ViewHolder(binding.root) {
    private val layout = parentLayout(binding)

    /**
     * Bind new data to this instance.
     *
     * @param playlist The new [Playlist] to bind.
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    fun bind(
        playlist: Playlist,
        listener: SelectableListListener<Playlist>,
        zoom: Int = ListZoom.DEFAULT,
        showMenu: Boolean = false,
    ) {
        applyParentZoom(binding, layout, zoom, showMenu)
        listener.bind(playlist, this, menuButton = binding.parentMenu)
        binding.parentImage.bind(playlist)
        binding.parentName.text = playlist.name.resolve(binding.context)
        binding.parentInfo.text =
            if (playlist.songs.isNotEmpty()) {
                binding.context.getPlural(R.plurals.fmt_song_count, playlist.songs.size)
            } else {
                binding.context.getString(R.string.def_song_count)
            }
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.root.isSelected = isActive
        binding.parentImage.setPlaying(isPlaying)
    }

    override fun updateSelectionIndicator(isSelected: Boolean) {
        binding.root.isActivated = isSelected
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_PLAYLIST

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            PlaylistViewHolder(ItemParentBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Playlist>() {
                override fun areContentsTheSame(oldItem: Playlist, newItem: Playlist) =
                    oldItem.name == newItem.name && oldItem.songs.size == newItem.songs.size
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [BasicHeader]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class BasicHeaderViewHolder private constructor(private val binding: ItemHeaderBinding) :
    RecyclerView.ViewHolder(binding.root) {
    /**
     * Bind new data to this instance.
     *
     * @param basicHeader The new [BasicHeader] to bind.
     */
    fun bind(basicHeader: BasicHeader) {
        binding.title.text = binding.context.getString(basicHeader.titleRes)
    }

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_BASIC_HEADER

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            BasicHeaderViewHolder(ItemHeaderBinding.inflate(parent.context.inflater, parent, false))

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<BasicHeader>() {
                override fun areContentsTheSame(oldItem: BasicHeader, newItem: BasicHeader) =
                    oldItem.titleRes == newItem.titleRes
            }
    }
}

/**
 * A [RecyclerView.ViewHolder] that displays a [PlainDivider]. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class DividerViewHolder private constructor(divider: MaterialDivider) :
    RecyclerView.ViewHolder(divider) {

    companion object {
        /** Unique ID for this ViewHolder type. */
        const val VIEW_TYPE = IntegerTable.VIEW_TYPE_DIVIDER

        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            DividerViewHolder(
                MaterialDivider(parent.context).apply {
                    layoutParams =
                        RecyclerView.LayoutParams(
                            RecyclerView.LayoutParams.MATCH_PARENT,
                            RecyclerView.LayoutParams.WRAP_CONTENT,
                        )
                },
            )

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<PlainDivider>() {
                @SuppressLint("DiffUtilEquals")
                override fun areContentsTheSame(oldItem: PlainDivider, newItem: PlainDivider) =
                    oldItem.anchor == newItem.anchor
            }
    }
}

private fun parentLayout(binding: ItemParentBinding) =
    ItemLayoutSwitcher(
        binding.root,
        R.id.parent_image,
        R.id.parent_name,
        R.id.parent_info,
        0,
        R.id.parent_menu,
    )

private fun applyParentZoom(
    binding: ItemParentBinding,
    layout: ItemLayoutSwitcher,
    zoom: Int,
    showMenu: Boolean,
) {
    layout.fit(zoom)
    if (!ListZoom.isGrid(zoom)) {
        val coverPx: Int =
            (ListZoom.coverDp(zoom) * binding.context.resources.displayMetrics.density).toInt()
        binding.parentImage.layoutParams =
            binding.parentImage.layoutParams.apply {
                width = coverPx
                height = coverPx
            }
    }
    binding.parentMenu.isVisible = showMenu && !ListZoom.isGrid(zoom)
    binding.parentInfo.isVisible = ListZoom.showInfo(zoom)
    binding.parentName.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.titleSp(zoom))
    binding.parentInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.infoSp(zoom))
}

/**
 * The one song row every list uses. [editable] rows (queue, playlist) keep the menu's spot for the
 * drag handle and never go grid.
 */
class SongRow(private val binding: ItemSongBinding, private val editable: Boolean = false) {
    private val layout =
        ItemLayoutSwitcher(
            binding.root,
            R.id.song_album_cover,
            R.id.song_name,
            R.id.song_info,
            R.id.song_extra,
            R.id.song_menu,
        )
    private var __styledZoom = Int.MIN_VALUE
    private var __styledMenu: Boolean? = null

    init {
        // The swipe-to-remove body under it already paints the surface
        if (editable) {
            binding.root.setBackgroundResource(R.drawable.ui_selection_bg)
            binding.songInfo.setTextColor(
                ContextCompat.getColorStateList(
                    binding.context,
                    R.color.sel_row_text_secondary,
                ),
            )
        }
    }

    fun bind(song: Song, zoom: Int, stats: SongStats? = null, showMenu: Boolean = false) {
        val level: Int = if (editable) zoom.coerceAtMost(ListZoom.GRID_FROM - 1) else zoom
        binding.songAlbumCover.bind(song)
        binding.songName.text = song.name.resolve(binding.context)
        applyZoom(song, level, stats, showMenu)
    }

    private fun applyZoom(song: Song, zoom: Int, stats: SongStats?, showMenu: Boolean) {
        val context = binding.context
        val grid = ListZoom.isGrid(zoom)
        val detailed = ListZoom.isDetailed(zoom)
        val showStats = ListZoom.showStats(zoom)
        // Everything here only depends on zoom, skip the view churn when rebinding at the same one
        if (zoom != __styledZoom || showMenu != __styledMenu) {
            val handleShown: Boolean = binding.songDragHandle.isVisible
            layout.fit(zoom)
            if (!grid) {
                val coverPx =
                    (ListZoom.coverDp(zoom) * context.resources.displayMetrics.density).toInt()
                val params = binding.songAlbumCover.layoutParams
                if (params.width != coverPx || params.height != coverPx) {
                    params.width = coverPx
                    params.height = coverPx
                    binding.songAlbumCover.layoutParams = params
                }
            }
            // The spot is only kept while there's a handle in it, so the text never runs under it
            if (editable)
                binding.songMenu.visibility = if (handleShown) View.INVISIBLE else View.GONE
            else binding.songMenu.isVisible = showMenu && !grid
            binding.songDragHandle.isVisible = handleShown
            binding.songInfo.isVisible = ListZoom.showInfo(zoom)
            binding.songName.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.titleSp(zoom))
            // A null family falls back to the system font, so build on the current one
            binding.songName.typeface =
                Typeface.create(
                    binding.songName.typeface,
                    if (detailed) Typeface.BOLD else Typeface.NORMAL,
                )
            binding.songInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.infoSp(zoom))
            binding.songExtra.isVisible = showStats
            binding.songSide.isVisible = !grid && !showStats
            binding.songSide.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.infoSp(zoom))
            // Smaller than the title lines so both fit on a 4 column cover
            val coverSp: Float = ListZoom.infoSp(zoom) - 2
            binding.songCoverPlays.setTextSize(TypedValue.COMPLEX_UNIT_SP, coverSp)
            binding.songCoverRating.setTextSize(TypedValue.COMPLEX_UNIT_SP, coverSp)
            __styledZoom = zoom
            __styledMenu = showMenu
        }
        binding.songInfo.text =
            if (detailed) song.artistLine(context) else song.artists.resolveNames(context)
        // Key building allocates a path string, skip it while there's no stats at all
        val songStats: SongStats? =
            stats ?: SortStats.snapshot.takeIf { it.isNotEmpty() }?.get(song.statsKey())
        val plays: Int = songStats?.playCount ?: 0
        val rating: Int = songStats?.rating ?: 0
        val stars: String = "★".repeat(rating)
        binding.songCoverPlays.isVisible = grid && plays > 0
        binding.songCoverRating.isVisible = grid && rating > 0
        if (grid) {
            binding.songPlays.isVisible = false
            binding.songRating.isVisible = false
            binding.songCoverPlays.text = "▶$plays"
            binding.songCoverRating.text = stars
            return
        }
        val duration: String = song.durationMs.formatDurationMs(false)
        if (!showStats) {
            // Stacked if the row has two lines, else side by side
            val stacked: Boolean = ListZoom.showInfo(zoom)
            val dim: Int = ColorUtils.setAlphaComponent(binding.songSide.currentTextColor, 153)
            binding.songSide.text = buildSpannedString {
                if (stacked) color(dim) { append(duration) }
                if (stacked && (plays > 0 || rating > 0)) append("\n")
                if (plays > 0) color(dim) { append("▶$plays") }
                if (plays > 0 && rating > 0) append(" ")
                if (rating > 0) color(binding.songRating.currentTextColor) { append(stars) }
                if (stacked) return@buildSpannedString
                if (plays > 0 || rating > 0) append("  ")
                color(dim) { append(duration) }
            }
            binding.songPlays.isVisible = false
            binding.songRating.isVisible = false
            return
        }
        binding.songExtra.text = duration
        binding.songPlays.isVisible = plays > 0
        binding.songPlays.text = "▶$plays"
        binding.songRating.isVisible = rating > 0
        binding.songRating.text = stars
    }
}

/** Rearranges an item between a row (list) and a cover-on-top cell (grid) depending on zoom. */
private class ItemLayoutSwitcher(
    private val root: ConstraintLayout,
    coverId: Int,
    nameId: Int,
    infoId: Int,
    extraId: Int,
    menuId: Int,
) {
    private val density: Float = root.resources.displayMetrics.density
    private val listStart: Int = root.paddingStart
    private val listTop: Int = root.paddingTop
    private val listEnd: Int = root.paddingEnd
    private val listBottom: Int = root.paddingBottom
    private val listSet: ConstraintSet = ConstraintSet().also { it.clone(root) }
    private val gridSet: ConstraintSet =
        ConstraintSet().also {
            val parent: Int = ConstraintSet.PARENT_ID
            it.clone(root)
            it.clear(coverId, ConstraintSet.BOTTOM)
            it.connect(coverId, ConstraintSet.END, parent, ConstraintSet.END)
            it.constrainWidth(coverId, 0)
            it.constrainHeight(coverId, 0)
            it.setDimensionRatio(coverId, "1:1")

            it.clear(nameId, ConstraintSet.TOP)
            it.clear(nameId, ConstraintSet.START)
            it.clear(nameId, ConstraintSet.END)
            it.connect(
                nameId,
                ConstraintSet.TOP,
                coverId,
                ConstraintSet.BOTTOM,
                (4 * density).toInt(),
            )
            it.connect(nameId, ConstraintSet.START, parent, ConstraintSet.START)
            it.connect(nameId, ConstraintSet.END, parent, ConstraintSet.END)

            it.clear(infoId, ConstraintSet.START)
            it.clear(infoId, ConstraintSet.END)
            it.connect(infoId, ConstraintSet.START, parent, ConstraintSet.START)
            it.connect(infoId, ConstraintSet.END, parent, ConstraintSet.END)

            if (extraId != 0) it.setVisibility(extraId, ConstraintSet.GONE)
            it.setVisibility(menuId, ConstraintSet.GONE)
        }
    private var __grid: Boolean? = null

    fun fit(zoom: Int) {
        val grid: Boolean = ListZoom.isGrid(zoom)
        if (grid != __grid) {
            (if (grid) gridSet else listSet).applyTo(root)
            __grid = grid
        }
        val gap: Int = (6 * density).toInt()
        val tiny: Int = (2 * density).toInt()
        when {
            grid -> root.setPaddingRelative(gap, gap, gap, gap)
            zoom == ListZoom.MIN -> root.setPaddingRelative(listStart, tiny, listEnd, tiny)
            else -> root.setPaddingRelative(listStart, listTop, listEnd, listBottom)
        }
    }
}

/**
 * Zoom for rows that have no grid form (detail lists), grid levels fall back to the largest row.
 */
fun applyRowZoom(zoom: Int, cover: View?, name: TextView, info: TextView?) {
    val level: Int = zoom.coerceAtMost(ListZoom.GRID_FROM - 1)
    if (cover != null) {
        val coverPx: Int =
            (ListZoom.coverDp(level) * cover.resources.displayMetrics.density).toInt()
        val params = cover.layoutParams
        if (params.width != coverPx || params.height != coverPx) {
            params.width = coverPx
            params.height = coverPx
            cover.layoutParams = params
        }
    }
    name.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.titleSp(level))
    info ?: return
    info.isVisible = ListZoom.showInfo(level)
    info.setTextSize(TypedValue.COMPLEX_UNIT_SP, ListZoom.infoSp(level))
}
