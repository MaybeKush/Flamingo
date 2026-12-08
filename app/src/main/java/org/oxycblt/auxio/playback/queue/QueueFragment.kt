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

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentQueueBinding
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.EditClickListListener
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PinchZoomListener
import org.oxycblt.auxio.list.recycler.ZoomController
import org.oxycblt.auxio.list.recycler.dragSelect
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.shuffleOnSwipeUp
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.replaceSystemBarInsetsCompat
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.Song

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
    private var __placed = false
    private var __group: QueueGroupDrag? = null
    private var touchHelper: ItemTouchHelper? = null
    private var overlay: QueueOverlay? = null
    private val __hideUndo = Runnable { binding?.queueUndoBar?.isVisible = false }
    private val homeModel: HomeViewModel by activityViewModels()
    private val queueZoom by lazy {
        ZoomController(
            requireContext(),
            "list_zoom_queue",
            ListZoom.GRID_FROM - 1,
            ListZoom.QUEUE_DEFAULT,
        ) {
            queueAdapter.zoom = it
        }
    }

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentQueueBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentQueueBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        // --- UI SETUP ---
        arrangeSelectionButtons(binding)
        binding.queueRecycler.apply {
            adapter = queueAdapter
            queueAdapter.zoom = queueZoom.level
            // Has to be ahead of the swipe to remove
            dragSelect()
            addOnItemTouchListener(PinchZoomListener(context) { queueZoom.step(it) })
            touchHelper =
                ItemTouchHelper(
                        QueueDragCallback(queueModel, { __group }, ::dropGroup) {
                            remove(setOf(it))
                        },
                    )
                    .also { it.attachToRecyclerView(this) }
        }

        // Bottom of the sheet is off screen or under the nav bar, pad the whole thing so the
        // selection panel stays above it
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.systemBarInsetsCompat
            view.updatePadding(bottom = bars.bottom)
            insets.replaceSystemBarInsetsCompat(bars.left, bars.top, bars.right, 0)
        }

        overlay =
            QueueOverlay(
                    requireContext(),
                    binding.queueRecycler,
                    queueModel::setStopMarker,
                )
                .also {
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

        binding.queueOpenQueues.setOnClickListener {
            QueuesDialog().show(childFragmentManager, "queues")
        }
        binding.queueStopToggle.setOnClickListener {
            if (queueModel.stopMarker.value >= 0) queueModel.setStopMarker(-1)
            // Right below the playing song
            else
                queueModel.setStopMarker(
                    min(queueModel.index.value + 1, queueModel.queue.value.size),
                )
        }
        binding.queueSelectionRemove.setOnClickListener { removeSelected() }
        binding.queueSelectionNext.setOnClickListener {
            playbackModel.playNext(selectedSongs())
            setSelection(setOf())
        }
        binding.queueSelectionNext.shuffleOnSwipeUp {
            playbackModel.playNext(selectedSongs().shuffled())
            setSelection(setOf())
        }
        binding.queueSelectionShuffle.setOnClickListener {
            queueModel.shuffleItems(__selected)
            setSelection(setOf())
        }
        binding.queueSelectionPlaylist.setOnClickListener {
            musicModel.addToPlaylist(selectedSongs())
            setSelection(setOf())
        }
        binding.queueSelectionQueue.setOnClickListener { pickQueue() }

        // --- VIEWMODEL SETUP ----
        collectImmediately(queueModel.queue, queueModel.index, playbackModel.isPlaying) { _, _, _ ->
            updateQueue()
        }
        collectImmediately(queueModel.added, queueAdapter::setAdded)
        collectImmediately(homeModel.stats) { queueAdapter.refreshStats() }
        collectImmediately(queueModel.stopMarker, ::updateStopMarker)
    }

    private fun arrangeSelectionButtons(binding: FragmentQueueBinding) {
        LayoutArea.QUEUE_SELECTION.arrange(
            requireContext(),
            mapOf(
                "playlist" to binding.queueSelectionPlaylist,
                "queue" to binding.queueSelectionQueue,
                "next" to binding.queueSelectionNext,
                "remove" to binding.queueSelectionRemove,
                "shuffle" to binding.queueSelectionShuffle,
            ),
            binding.queueSelectionBar,
        )
    }

    val hasSelection: Boolean
        get() = __selected.isNotEmpty()

    fun dropSelection() {
        if (binding != null) setSelection(setOf())
    }

    /** Scrolls the playing song to second place, with just the one before it above. */
    fun showPlaying() {
        val recycler: RecyclerView = binding?.queueRecycler ?: return
        // Don't pull the list away while picking songs
        if (__selected.isNotEmpty()) return
        val manager = recycler.layoutManager as LinearLayoutManager
        val top: Int = max(0, queueModel.index.value - 1)
        manager.scrollToPositionWithOffset(top, 0)
        // The last songs need room under them to get that high
        recycler.doOnPreDraw {
            val row: Int = recycler.getChildAt(0)?.height ?: return@doOnPreDraw
            val below: Int = queueModel.queue.value.size - top
            val padding: Int = max(0, recycler.height - below * row)
            if (padding == recycler.paddingBottom) return@doOnPreDraw
            recycler.updatePadding(bottom = padding)
            manager.scrollToPositionWithOffset(top, 0)
        }
    }

    override fun onDestroyBinding(binding: FragmentQueueBinding) {
        __placed = false
        __group?.cancel()
        __group = null
        binding.queueUndoBar.removeCallbacks(__hideUndo)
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
        if (__group?.started != true) __group = groupFor(viewHolder)
        requireNotNull(touchHelper) { "ItemTouchHelper was not available" }.startDrag(viewHolder)
    }

    // Grabbing one of several picked songs drags the lot
    private fun groupFor(viewHolder: RecyclerView.ViewHolder): QueueGroupDrag? {
        if (__selected.size < 2 || viewHolder.bindingAdapterPosition !in __selected) return null
        return QueueGroupDrag(
            requireBinding().queueRecycler,
            queueAdapter,
            viewHolder,
            __selected,
            queueModel.queue.value,
            queueModel.index.value,
            queueModel.added.value,
            queueModel.stopMarker.value,
        ) { held, size, gap ->
            overlay?.update(setOf(held), size, gap)
        }
    }

    private fun dropGroup() {
        val group: QueueGroupDrag = __group ?: return
        __group = null
        if (!group.started || binding == null) return
        val positions: Set<Int> = __selected
        queueModel.gatherItems(positions, group.finish())
        queueAdapter.preview(queueModel.index.value, setOf(), queueModel.added.value)
        setSelection(setOf())
        // Might have landed where it already was, so unfold either way
        queueAdapter.update(queueModel.queue.value, UpdateInstructions.Diff, queueAdapter::rebind)
    }

    private fun cancelGroup() {
        val group: QueueGroupDrag = __group ?: return
        __group = null
        if (!group.started) return
        group.cancel()
        restoreRows()
        queueAdapter.update(queueModel.queue.value, UpdateInstructions.Replace(0))
    }

    private fun restoreRows() {
        queueAdapter.preview(queueModel.index.value, __selected, queueModel.added.value)
    }

    // Holding another song while selecting grabs everything between it and the last pick
    private fun longSelect(position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        if (__selected.isEmpty() || __anchor == RecyclerView.NO_POSITION) {
            toggleSelect(position)
        } else {
            val range: IntRange = minOf(__anchor, position)..maxOf(__anchor, position)
            val next: Set<Int> =
                if (position in __selected) __selected - range.toSet() else __selected + range
            __anchor = position
            setSelection(next)
        }
        dragSelectFrom(position)
    }

    private fun dragSelectFrom(held: Int) {
        val binding = requireBinding()
        val recycler: RecyclerView = binding.queueRecycler
        val base: Set<Int> = __selected
        val adding: Boolean = held in base
        val size: Int = queueModel.queue.value.size
        recycler.dragSelect().start(binding.queueSelectionBar) { row ->
            val over: Int = recycler.getChildAdapterPosition(row)
            // Edited mid drag, the positions don't mean the same songs anymore
            if (over == RecyclerView.NO_POSITION || queueModel.queue.value.size != size) {
                return@start
            }
            val range: IntRange = minOf(held, over)..maxOf(held, over)
            val next: Set<Int> =
                when {
                    over == held -> base
                    adding -> base + range
                    else -> base - range.toSet()
                }
            __anchor = over
            if (next != __selected) setSelection(next)
        }
    }

    private fun toggleSelect(position: Int) {
        if (position == RecyclerView.NO_POSITION) return
        __anchor = position
        setSelection(if (position in __selected) __selected - position else __selected + position)
    }

    private fun removeSelected() {
        val picked: Set<Int> = __selected
        setSelection(setOf())
        remove(picked)
    }

    private fun remove(positions: Set<Int>) {
        val removal = queueModel.removeItems(positions) ?: return
        val binding = requireBinding()
        val bar = binding.queueUndoBar
        binding.queueUndoText.text =
            binding.context.getPlural(R.plurals.fmt_queue_removed, removal.songs.size)
        binding.queueUndoButton.setOnClickListener {
            bar.isVisible = false
            queueModel.restore(removal)
        }
        bar.isVisible = true
        bar.removeCallbacks(__hideUndo)
        bar.postDelayed(__hideUndo, UNDO_MS)
    }

    private fun selectedSongs(): List<Song> {
        val queue = queueModel.queue.value
        return __selected.sorted().mapNotNull { queue.getOrNull(it) }
    }

    private fun pickQueue() {
        val songs: List<Song> = selectedSongs()
        // So the playing one is listed too
        slots.refresh()
        val infos = slots.infos.value
        val names: List<String> = infos.map {
            if (it.isActive) "${it.name} (${getString(R.string.lbl_queue_playing)})" else it.name
        }
        val rows: Array<String> = (listOf(getString(R.string.lbl_new_queue)) + names).toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lbl_queues)
            .setItems(rows) { _, which ->
                if (which == 0) {
                    createQueue(songs)
                    return@setItems
                }
                val info = infos[which - 1]
                slots.addToQueueSlot(info.id, songs)
                addedToQueue(info.name)
            }
            .show()
    }

    private fun createQueue(songs: List<Song>) {
        val input = EditText(requireContext())
        input.isSingleLine = true
        input.setHint(R.string.lbl_queue_selection)
        val frame = FrameLayout(requireContext())
        val side: Int = resources.getDimensionPixelSize(R.dimen.spacing_large)
        frame.setPadding(side, 0, side, 0)
        frame.addView(input)
        val dialog =
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.lbl_new_queue)
                .setView(frame)
                .setNegativeButton(R.string.lbl_cancel, null)
                .setPositiveButton(R.string.lbl_ok) { _, _ ->
                    val name: String =
                        input.text.toString().trim().ifEmpty {
                            getString(R.string.lbl_queue_selection)
                        }
                    slots.addNewQueue(songs, name)
                    addedToQueue(name)
                }
                .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun addedToQueue(name: String) {
        Toast.makeText(
                requireContext(),
                getString(R.string.lng_queue_added_to, name),
                Toast.LENGTH_SHORT,
            )
            .show()
        setSelection(setOf())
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
        cancelGroup()
        __selected = positions
        queueAdapter.setSelection(positions)
        val binding = requireBinding()
        binding.queueSelectionBar.isVisible = positions.isNotEmpty()
        // The playing song stays put, so shuffling needs two others
        binding.queueSelectionShuffle.isVisible = (positions - queueModel.index.value).size >= 2
        overlay?.update(positions, queueModel.queue.value.size, queueModel.stopMarker.value)
    }

    private fun updateDivider() {
        val binding = requireBinding()
        binding.queueDivider.isInvisible =
            (binding.queueRecycler.layoutManager as LinearLayoutManager)
                .findFirstCompletelyVisibleItemPosition() < 1
    }

    private fun updateQueue() {
        // The flows can arrive one at a time, read them together so they match the instructions
        val queue: List<Song> = queueModel.queue.value
        val index: Int = queueModel.index.value
        val isPlaying: Boolean = playbackModel.isPlaying.value
        var instructions = queueModel.queueInstructions.consume()
        val group: QueueGroupDrag? = __group
        if (group?.started == true) {
            // The song changing shouldn't unfold the drag
            if (instructions == null) return
            // But an edited queue calls it off
            group.cancel()
            __group = null
            restoreRows()
            instructions = UpdateInstructions.Replace(0)
        }
        // Positions shift when the queue is edited
        if (instructions != null && __selected.isNotEmpty()) setSelection(setOf())
        // Shifted rows keep the tint of their old spot, redo it once they've landed
        queueAdapter.update(queue, instructions, queueAdapter::rebind)
        overlay?.update(__selected, queue.size, queueModel.stopMarker.value)
        queueAdapter.setPosition(index, isPlaying, instructions == null)

        // Jump when the index moves, and once when the view is new
        val moved: Boolean = queueModel.scrollTo.consume() != null
        if (queue.isNotEmpty() && (moved || !__placed)) {
            __placed = true
            showPlaying()
        }
    }

    private companion object {
        const val UNDO_MS = 1000L
    }
}
