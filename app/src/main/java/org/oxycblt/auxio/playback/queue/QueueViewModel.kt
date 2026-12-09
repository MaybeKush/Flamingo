/*
 * Copyright (c) 2022 Auxio Project
 * QueueViewModel.kt is part of Auxio.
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

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.QueueEnd
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.QueueChange
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.util.Event
import org.oxycblt.auxio.util.MutableEvent
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewModel] that manages the current queue state and allows navigation through the queue.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class QueueViewModel
@Inject
constructor(
    private val playbackManager: PlaybackStateManager,
    private val playbackSettings: PlaybackSettings,
) : ViewModel(), PlaybackStateManager.Listener {

    private val _queue = MutableStateFlow(listOf<Song>())
    /** The current queue. */
    val queue: StateFlow<List<Song>> = _queue
    private val _queueInstructions = MutableEvent<UpdateInstructions>()
    /** Instructions for how to update [queue] in the UI. */
    val queueInstructions: Event<UpdateInstructions> = _queueInstructions

    /** Controls whether the queue should be force-scrolled to a particular location. */
    val scrollTo: Event<Int>
        field = MutableEvent<Int>()

    /** What happens when the queue runs out. */
    val queueEnd: StateFlow<QueueEnd>
        field = MutableStateFlow(playbackSettings.queueEnd)

    fun setQueueEnd(end: QueueEnd) {
        playbackSettings.queueEnd = end
        queueEnd.value = end
    }

    /** For each queue position, whether it was added by hand. */
    val added: StateFlow<List<Boolean>>
        field = MutableStateFlow(playbackManager.addedMarks)

    /** Gap where playback stops, -1 for none. */
    val stopMarker: StateFlow<Int>
        field = MutableStateFlow(playbackManager.stopMarker)

    /** The index of the currently playing song in the queue. */
    val index: StateFlow<Int>
        field = MutableStateFlow(playbackManager.index)

    init {
        playbackManager.addListener(this)
    }

    override fun onIndexMoved(index: Int) {
        L.d("Index moved, synchronizing and scrolling to new position")
        scrollTo.put(index)
        this.index.value = index
    }

    override fun onStopMarkerChanged(gap: Int) {
        stopMarker.value = gap
    }

    override fun onQueueChanged(queue: List<Song>, index: Int, change: QueueChange) {
        added.value = playbackManager.addedMarks
        // Queue changed trivially due to item mo -> Diff queue, stay at current index.
        L.d("Updating queue display")
        instruct(change.instructions)
        _queue.value = queue
        if (change.type != QueueChange.Type.MAPPING) {
            // Index changed, make sure it remains updated without actually scrolling to it.
            L.d("Index changed with queue, synchronizing new position")
            this.index.value = index
        }
    }

    override fun onQueueReordered(queue: List<Song>, index: Int, isShuffled: Boolean) {
        // Queue changed completely -> Replace queue, update index
        L.d("Queue changed completely, replacing queue and position")
        added.value = playbackManager.addedMarks
        instruct(UpdateInstructions.Replace(0))
        scrollTo.put(index)
        _queue.value = queue
        this.index.value = index
    }

    override fun onNewPlayback(
        parent: MusicParent?,
        queue: List<Song>,
        index: Int,
        isShuffled: Boolean,
    ) {
        // Entirely new queue -> Replace queue, update index
        L.d("New playback, replacing queue and position")
        added.value = playbackManager.addedMarks
        instruct(UpdateInstructions.Replace(0))
        scrollTo.put(index)
        _queue.value = queue
        this.index.value = index
    }

    // Edits can pile up before the list catches up, then neither one describes the change
    private fun instruct(next: UpdateInstructions) {
        val waiting: UpdateInstructions? = _queueInstructions.flow.value
        _queueInstructions.put(
            when {
                waiting == null -> next
                waiting is UpdateInstructions.Replace || next is UpdateInstructions.Replace ->
                    UpdateInstructions.Replace(0)
                else -> UpdateInstructions.Diff
            },
        )
    }

    override fun onCleared() {
        playbackManager.removeListener(this)
    }

    /**
     * Start playing the the queue item at the given index.
     *
     * @param adapterIndex The index of the queue item to play. Does nothing if the index is out of
     *   range.
     */
    fun goto(adapterIndex: Int) {
        if (adapterIndex !in queue.value.indices) {
            return
        }
        L.d("Going to position $adapterIndex in queue")
        playbackManager.goto(adapterIndex)
    }

    fun setStopMarker(gap: Int) {
        // 1 and 1+ would put it straight back, so removing it turns them off
        if (gap < 0 && playbackManager.repeatMode.stops) playbackManager.repeatMode(RepeatMode.NONE)
        playbackManager.setStopMarker(gap)
    }

    /**
     * Remove the queue items at the given positions.
     *
     * @return What [restore] needs to undo it, null if it can't be.
     */
    fun removeItems(positions: Set<Int>): PlaybackStateManager.Removal? {
        L.d("Removing ${positions.size} queue items")
        return playbackManager.removeQueueItems(positions)
    }

    fun restore(removal: PlaybackStateManager.Removal) = playbackManager.restoreQueueItems(removal)

    /** Move one queue item, after it was dragged there. */
    fun moveItem(from: Int, to: Int) {
        if (from !in queue.value.indices || to !in queue.value.indices || from == to) return
        playbackManager.moveQueueItem(from, to)
    }

    /**
     * Put the queue items at the given positions together, keeping their order.
     *
     * @param positions The adapter positions to gather.
     * @param above How many of the other items go above them.
     */
    fun gatherItems(positions: Set<Int>, above: Int) {
        L.d("Gathering ${positions.size} queue items")
        playbackManager.gatherQueueItems(positions, above)
    }

    /**
     * Shuffle the queue items at the given positions among themselves.
     *
     * @param positions The adapter positions to shuffle.
     */
    fun shuffleItems(positions: Set<Int>) {
        L.d("Shuffling ${positions.size} queue items")
        playbackManager.shuffleQueueItems(positions)
    }
}
