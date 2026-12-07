/*
 * Copyright (c) 2021 Auxio Project
 * QueueFragment.kt is part of Auxio.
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

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.min
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentQueueBinding
import org.oxycblt.auxio.list.EditClickListListener
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.share
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingFragment] that displays an editable queue.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class QueueFragment : ViewBindingFragment<FragmentQueueBinding>(), EditClickListListener<Song> {
    @Inject lateinit var slots: QueueSlotsManager
    private val queueModel: QueueViewModel by viewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    private val queueAdapter = QueueAdapter(this, ::longSelect)
    private var __selected: Set<Int> = setOf()
    private var __anchor = RecyclerView.NO_POSITION
    private var touchHelper: ItemTouchHelper? = null
    private var overlay: QueueOverlay? = null

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentQueueBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentQueueBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        // --- UI SETUP ---
        binding.queueRecycler.apply {
            adapter = queueAdapter
            touchHelper =
                ItemTouchHelper(QueueDragCallback(queueModel)).also {
                    it.attachToRecyclerView(this)
                }
        }

        overlay =
            QueueOverlay(requireContext(), binding.queueRecycler, ::dragStopMarker).also {
                binding.queueRecycler.addItemDecoration(it)
                binding.queueRecycler.addOnItemTouchListener(it)
            }

        // Sometimes the scroll can change without the listener being updated, so we also
        // check for relayout events.
        binding.queueRecycler.apply {
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateDivider() }
            addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        updateDivider()
                    }
                },
            )
        }

        binding.queueSelectionAll.setOnClickListener {
            val all = queueModel.queue.value.indices.toSet()
            setSelection(if (__selected.size == all.size) setOf() else all)
        }
        binding.queueOpenQueues.setOnClickListener {
            QueuesDialog().show(childFragmentManager, "queues")
        }
        binding.queueStopToggle.setOnClickListener {
            val size = queueModel.queue.value.size
            if (queueModel.stopMarker.value >= 0) queueModel.setStopMarker(-1)
            else {
                // Comes back where it was last left, but never behind the playing song
                val remembered: Int = stopPrefs().getInt(KEY_STOP_GAP, -1)
                val first: Int = min(queueModel.index.value + 1, size)
                queueModel.setStopMarker(
                    if (remembered < 0) first else remembered.coerceIn(first, size),
                )
            }
        }
        binding.queueSelectionRemove.setOnClickListener {
            __selected.sortedDescending().forEach { queueModel.removeQueueDataItem(it) }
            setSelection(setOf())
        }
        binding.queueSelectionShare.setOnClickListener {
            requireContext().share(selectedSongs())
            setSelection(setOf())
        }
        binding.queueSelectionNext.setOnClickListener {
            playbackModel.playNext(selectedSongs())
            setSelection(setOf())
        }
        binding.queueSelectionPlaylist.setOnClickListener { view ->
            PopupMenu(requireContext(), view).apply {
                menu.add(0, 1, 0, R.string.lbl_new_playlist)
                menu.add(0, 2, 1, R.string.lbl_existing_playlist)
                setOnMenuItemClickListener {
                    val songs = selectedSongs()
                    if (it.itemId == 1) musicModel.createPlaylist(songs = songs)
                    else musicModel.addToPlaylist(songs)
                    setSelection(setOf())
                    true
                }
                show()
            }
        }
        binding.queueSelectionQueue.setOnClickListener { view ->
            PopupMenu(requireContext(), view).apply {
                menu.add(0, 1, 0, R.string.lbl_new_queue)
                menu.add(0, 2, 1, R.string.lbl_existing_queue)
                setOnMenuItemClickListener {
                    if (it.itemId == 1) {
                        slots.addNewQueue(selectedSongs())
                        requireContext().showToast(R.string.lng_queue_new_made)
                        setSelection(setOf())
                    } else pickQueue()
                    true
                }
                show()
            }
        }

        // --- VIEWMODEL SETUP ----
        collectImmediately(
            queueModel.queue,
            queueModel.index,
            playbackModel.isPlaying,
            ::updateQueue,
        )
        collectImmediately(queueModel.added, queueAdapter::setAdded)
        collectImmediately(queueModel.stopMarker, ::updateStopMarker)
    }

    override fun onDestroyBinding(binding: FragmentQueueBinding) {
        super.onDestroyBinding(binding)
        touchHelper = null
        overlay = null
        binding.queueRecycler.adapter = null
        // Avoid possible race conditions that could cause a bad instruction to be consumed
        // during list initialization and crash the app. Could happen if the user is fast enough.
        queueModel.queueInstructions.consume()
    }

    override fun onClick(item: Song, viewHolder: RecyclerView.ViewHolder) {
        if (__selected.isNotEmpty()) {
            toggleSelect(viewHolder.bindingAdapterPosition)
            return
        }
        queueModel.goto(viewHolder.bindingAdapterPosition)
    }

    override fun onPickUp(viewHolder: RecyclerView.ViewHolder) {
        requireNotNull(touchHelper) { "ItemTouchHelper was not available" }.startDrag(viewHolder)
    }

    // Holding another song while selecting grabs everything between it and the last pick
    private fun longSelect(position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        if (__selected.isEmpty() || __anchor == RecyclerView.NO_POSITION) {
            toggleSelect(position)
            return
        }
        val range: IntRange = minOf(__anchor, position)..maxOf(__anchor, position)
        val next: Set<Int> =
            if (position in __selected) __selected - range.toSet() else __selected + range
        __anchor = position
        setSelection(next)
    }

    private fun toggleSelect(position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        __anchor = position
        setSelection(if (position in __selected) __selected - position else __selected + position)
    }

    private fun selectedSongs(): List<Song> {
        val queue = queueModel.queue.value
        return __selected.sorted().mapNotNull { queue.getOrNull(it) }
    }

    private fun pickQueue() {
        val infos = slots.infos.value
        if (infos.isEmpty()) {
            // Nothing stored yet, the playing queue is the only one
            slots.refresh()
            playbackModel.addToQueue(selectedSongs())
            setSelection(setOf())
            return
        }
        val names: Array<String> =
            infos
                .map {
                    if (it.isActive) "${it.name} (${getString(R.string.lbl_queue_playing)})"
                    else it.name
                }
                .toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lbl_existing_queue)
            .setItems(names) { _, which ->
                val info = infos[which]
                slots.addToQueueSlot(info.id, selectedSongs())
                Toast.makeText(
                        requireContext(),
                        getString(R.string.lng_queue_added_to, info.name),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
                setSelection(setOf())
            }
            .show()
    }

    private fun stopPrefs() =
        requireContext().getSharedPreferences("flamingo_queue", Context.MODE_PRIVATE)

    private fun dragStopMarker(gap: Int) {
        stopPrefs().edit().putInt(KEY_STOP_GAP, gap).apply()
        queueModel.setStopMarker(gap)
    }

    private fun updateStopMarker(gap: Int) {
        val binding = requireBinding()
        val on: Boolean = gap >= 0
        val color: Int =
            binding.context
                .getAttrColorCompat(
                    if (on) androidx.appcompat.R.attr.colorPrimary
                    else MR.attr.colorOnSurfaceVariant,
                )
                .defaultColor
        binding.queueStopToggle.setTextColor(color)
        binding.queueStopToggle.iconTint = ColorStateList.valueOf(color)
        overlay?.update(__selected, queueModel.queue.value.size, gap)
    }

    private fun setSelection(positions: Set<Int>) {
        __selected = positions
        queueAdapter.setSelection(positions)
        val binding = requireBinding()
        binding.queueSelectionBar.isVisible = positions.isNotEmpty()
        binding.queueSelectionCount.text = getString(R.string.fmt_selected, positions.size)
        overlay?.update(positions, queueModel.queue.value.size, queueModel.stopMarker.value)
    }

    private fun updateDivider() {
        val binding = requireBinding()
        binding.queueDivider.isInvisible =
            (binding.queueRecycler.layoutManager as LinearLayoutManager)
                .findFirstCompletelyVisibleItemPosition() < 1
    }

    private fun updateQueue(queue: List<Song>, index: Int, isPlaying: Boolean) {
        val binding = requireBinding()

        val instructions = queueModel.queueInstructions.consume()
        // Positions shift when the queue is edited
        if (instructions != null && __selected.isNotEmpty()) setSelection(setOf())
        queueAdapter.update(queue, instructions)
        overlay?.update(__selected, queue.size, queueModel.stopMarker.value)
        queueAdapter.setPosition(index, isPlaying, instructions == null)

        // If requested, scroll to a new item (occurs when the index moves)
        val scrollTo = queueModel.scrollTo.consume()
        if (scrollTo != null) {
            val lmm = binding.queueRecycler.layoutManager as LinearLayoutManager
            val start = lmm.findFirstCompletelyVisibleItemPosition()
            val end = lmm.findLastCompletelyVisibleItemPosition()
            val notInitialized =
                start == RecyclerView.NO_POSITION || end == RecyclerView.NO_POSITION
            // When we scroll, we want to scroll to the almost-top so the user can see
            // future songs instead of past songs. The way we have to do this however is
            // dependent on where we have to scroll to get to the currently playing song.
            if (notInitialized || scrollTo < start) {
                // We need to scroll upwards, or initialize the scroll, no need to offset
                L.d("Not scrolling downwards, no offset needed")
                binding.queueRecycler.scrollToPosition(scrollTo)
            } else if (scrollTo > end) {
                // We need to scroll downwards, we need to offset by a screen of songs.
                // This does have some error due to how many completely visible items on-screen
                // can vary. This is considered okay.
                val offset = scrollTo + (end - start)
                L.d("Scrolling downwards, offsetting by $offset")
                binding.queueRecycler.scrollToPosition(min(queue.lastIndex, offset))
            }
        }
    }

    private companion object {
        const val KEY_STOP_GAP = "stop_marker_gap"
    }
}
