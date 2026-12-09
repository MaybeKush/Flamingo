/*
 * Copyright (c) 2021 Auxio Project
 * QueueAdapter.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.shape.MaterialShapeDrawable
import org.oxycblt.auxio.databinding.ItemEditableSongBinding
import org.oxycblt.auxio.list.EditClickListListener
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.list.adapter.PlayingIndicatorAdapter
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.MaterialDragCallback
import org.oxycblt.auxio.list.recycler.SongRow
import org.oxycblt.auxio.list.recycler.SongViewHolder
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.inflater
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [RecyclerView.Adapter] that shows an editable list of queue items.
 *
 * @param listener A [EditClickListListener] to bind interactions to.
 * @author Alexander Capehart (OxygenCobalt)
 */
class QueueAdapter(
    private val listener: EditClickListListener<Song>,
    private val onLongClick: (Int) -> Unit,
) : FlexibleListAdapter<Song, QueueSongViewHolder>(QueueSongViewHolder.DIFF_CALLBACK) {
    // Since PlayingIndicator adapter relies on an item value, we cannot use it for this
    // adapter, as one item can appear at several points in the UI. Use a similar implementation
    // with an index value instead.
    private var currentIndex = 0
    private var isPlaying = false
    private var selection: Set<Int> = setOf()
    private var added: List<Boolean> = listOf()

    var zoom: Int = ListZoom.QUEUE_DEFAULT
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (field == value) return
            field = value
            // Same holders keep their rows, a full reset reshuffles them and every cover reloads
            notifyItemRangeChanged(0, itemCount)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        QueueSongViewHolder.from(parent)

    override fun onBindViewHolder(holder: QueueSongViewHolder, position: Int) =
        throw IllegalStateException()

    override fun onBindViewHolder(
        viewHolder: QueueSongViewHolder,
        position: Int,
        payload: List<Any>,
    ) {
        if (payload.isEmpty()) {
            viewHolder.bind(getItem(position), listener, onLongClick, zoom)
        }

        viewHolder.setSelected(position in selection, added.getOrElse(position) { false })

        viewHolder.isFuture = position > currentIndex
        viewHolder.updatePlayingIndicator(position == currentIndex, isPlaying)
    }

    /**
     * Set the position of the currently playing item in the queue. This will mark the item as
     * playing and any previous items as played.
     *
     * @param index The position of the currently playing item in the queue.
     * @param isPlaying Whether playback is ongoing or paused.
     */
    fun setPosition(index: Int, isPlaying: Boolean, incremental: Boolean) {
        L.d("Updating index")
        val lastIndex = currentIndex
        currentIndex = index

        // Have to update not only the currently playing item, but also all items marked
        // as playing.
        if (currentIndex < lastIndex) {
            L.d("Moved backwards, must update items above last index")
            val since = if (incremental) currentIndex else 0
            notifyItemRangeChanged(
                since,
                lastIndex - since + 1,
                PAYLOAD_UPDATE_POSITION,
            )
        } else if (currentIndex > lastIndex) {
            L.d("Moved forwards, update items after index")
            val since = if (incremental) lastIndex else 0
            notifyItemRangeChanged(
                since,
                currentIndex - since + 1,
                PAYLOAD_UPDATE_POSITION,
            )
        } else if (!incremental) {
            notifyItemRangeChanged(
                0,
                currentIndex + 1,
                PAYLOAD_UPDATE_POSITION,
            )
        }

        val lastIsPlaying = this.isPlaying
        this.isPlaying = isPlaying
        if (this.isPlaying != lastIsPlaying) {
            L.d("Changed play state")
            notifyItemChanged(currentIndex, PAYLOAD_UPDATE_POSITION)
        }
    }

    // While songs are folded away the rows don't line up with queue positions
    fun preview(index: Int, selection: Set<Int>, added: List<Boolean>) {
        currentIndex = index
        this.selection = selection
        this.added = added
        rebind()
    }

    fun rebind() {
        notifyItemRangeChanged(0, itemCount, PAYLOAD_UPDATE_POSITION)
    }

    override fun onViewRecycled(holder: QueueSongViewHolder) {
        // Folded rows leave shifted and faded
        holder.itemView.translationY = 0f
        holder.itemView.alpha = 1f
    }

    // Every row size but grid shows play counts
    @SuppressLint("NotifyDataSetChanged")
    fun refreshStats() {
        if (!ListZoom.isGrid(zoom)) notifyDataSetChanged()
    }

    fun setAdded(marks: List<Boolean>) {
        added = marks
        notifyItemRangeChanged(0, itemCount, PAYLOAD_UPDATE_POSITION)
    }

    fun setSelection(positions: Set<Int>) {
        selection = positions
        notifyItemRangeChanged(0, itemCount, PAYLOAD_UPDATE_POSITION)
    }

    private companion object {
        val PAYLOAD_UPDATE_POSITION = Any()
    }
}

// See-through in acrylic and glass, so the song's colors show behind the list
private val Context.queueRowColor: Int
    get() =
        when {
            isAcrylic -> 0x66000000
            isGlass -> GlassTint.MILK
            else -> getAttrColorCompat(MR.attr.colorSurfaceContainerHigh).defaultColor
        }

/**
 * A [PlayingIndicatorAdapter.ViewHolder] that displays an queue [Song] which can be re-ordered and
 * removed. Use [from] to create an instance.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class QueueSongViewHolder private constructor(private val binding: ItemEditableSongBinding) :
    PlayingIndicatorAdapter.ViewHolder(binding.root), MaterialDragCallback.ViewHolder {
    override val enabled = true
    override val root = binding.root
    override val body = binding.body
    override val delete = binding.background
    override val liftableBackground =
        MaterialShapeDrawable.createWithElevationOverlay(binding.root.context).apply {
            fillColor = binding.context.getAttrColorCompat(MR.attr.colorSurfaceContainerHighest)
            alpha = 0
        }

    override val roundableBackground: MaterialShapeDrawable =
        MaterialShapeDrawable.createWithElevationOverlay(binding.context).apply {
            fillColor = ColorStateList.valueOf(binding.context.queueRowColor)
        }

    /**
     * Whether this ViewHolder should be full-opacity to represent a future item, or greyed out to
     * represent a past item. True if former, false if latter.
     */
    var isFuture: Boolean
        get() = binding.interactBody.songAlbumCover.isEnabled
        set(value) {
            binding.interactBody.songAlbumCover.isEnabled = value
            binding.interactBody.songName.isEnabled = value
            binding.interactBody.songInfo.isEnabled = value
        }

    private val row = SongRow(binding.interactBody, editable = true)

    init {
        binding.body.background = LayerDrawable(arrayOf(roundableBackground, liftableBackground))
        binding.interactBody.songDragHandle.isVisible = true
    }

    /**
     * Bind new data to this instance.
     *
     * @param song The new [Song] to bind.
     * @param listener A [EditClickListListener] to bind interactions to.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun bind(
        song: Song,
        listener: EditClickListListener<Song>,
        onLongClick: (Int) -> Unit,
        zoom: Int,
    ) {
        listener.bind(song, this, body, binding.interactBody.songDragHandle)
        body.setOnLongClickListener {
            onLongClick(bindingAdapterPosition)
            true
        }
        row.bind(song, zoom)
        // Not swiping this ViewHolder if it's being re-bound, ensure that the background is
        // not visible. See QueueDragCallback for why this is done.
        binding.background.isInvisible = true
    }

    fun setSelected(selected: Boolean, added: Boolean) {
        val normal: Int = binding.context.queueRowColor
        val color: Int =
            when {
                // Glass rows are already milky, selected ones need to be a lot more
                selected && binding.context.isGlass -> 0x66FFFFFF
                selected ->
                    binding.context.getAttrColorCompat(MR.attr.colorSecondaryContainer).defaultColor
                // Songs added by hand get a little pink
                added ->
                    ColorUtils.blendARGB(
                        normal,
                        binding.context
                            .getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary)
                            .defaultColor,
                        0.22f,
                    )
                else -> normal
            }
        roundableBackground.fillColor = ColorStateList.valueOf(color)
    }

    override fun updatePlayingIndicator(isActive: Boolean, isPlaying: Boolean) {
        binding.interactBody.root.isSelected = isActive
        binding.interactBody.songAlbumCover.setPlaying(isPlaying)
    }

    companion object {
        /**
         * Create a new instance.
         *
         * @param parent The parent to inflate this instance from.
         * @return A new instance.
         */
        fun from(parent: ViewGroup) =
            QueueSongViewHolder(
                ItemEditableSongBinding.inflate(parent.context.inflater, parent, false),
            )

        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK = SongViewHolder.DIFF_CALLBACK
    }
}
