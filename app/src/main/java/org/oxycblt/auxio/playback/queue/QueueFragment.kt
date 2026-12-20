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
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MR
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
import org.oxycblt.auxio.playback.QueueEnd
import org.oxycblt.auxio.playback.showQueueEnds
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.acrylic.AcrylicViewModel
import org.oxycblt.auxio.ui.acrylic.PaletteAnimator
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.isLiveGlass
import org.oxycblt.auxio.ui.glass.liveGlass
import org.oxycblt.auxio.ui.orShuffled
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelKey
import org.oxycblt.auxio.ui.setShuffleListener
import org.oxycblt.auxio.ui.tintKeys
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
    private var __paletteAnimator: PaletteAnimator? = null
    private val __hideUndo = Runnable { binding?.queueUndoBar?.isVisible = false }
    private val __refresh = Runnable { if (binding != null) updateQueue() }
    private val homeModel: HomeViewModel by activityViewModels()
    private val acrylicModel: AcrylicViewModel by activityViewModels()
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
                        QueueDragCallback({ __group }, ::dropGroup) {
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
                    requireContext().isRetro,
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

        if (requireContext().isRetro) {
            // Before pixelKey, it only adds the pink when on for checkable buttons
            binding.queueStopToggle.isCheckable = true
            binding.queueStopToggle.isToggleCheckedStateOnClick = false
            binding.queueStopToggle.pixelKey()
            binding.queueEndButton.pixelKey()
            binding.queueOpenQueues.pixelKey()
        }
        skinSelectionBar(binding)
        glassTopRow(binding)
        // Acrylic's button row fades from the floor under the next song pill into the songs' dark
        if (requireContext().isAcrylic)
            (binding.queueStopToggle.parent as View).background =
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, requireContext().queueRowColor),
                )
        binding.queueOpenQueues.setOnClickListener {
            QueuesDialog().show(childFragmentManager, "queues")
        }
        binding.queueEndButton.setOnClickListener {
            val ends: List<QueueEnd> = QueueEnd.entries
            queueModel.setQueueEnd(ends[(queueModel.queueEnd.value.ordinal + 1) % ends.size])
        }
        binding.queueEndButton.setOnLongClickListener {
            binding.context.showQueueEnds(queueModel.queueEnd.value, queueModel::setQueueEnd)
            true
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
        binding.queueSelectionAdd.setShuffleListener { shuffled ->
            playbackModel.addToQueue(selectedSongs().orShuffled(shuffled))
            setSelection(setOf())
        }
        binding.queueSelectionNext.setShuffleListener { shuffled ->
            playbackModel.playNext(selectedSongs().orShuffled(shuffled))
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
        binding.queueSelectionQueue.setOnClickListener {
            pickQueue(slots, selectedSongs()) { setSelection(setOf()) }
        }

        // --- VIEWMODEL SETUP ----
        updateQueue()
        collectImmediately(queueModel.queue, queueModel.index, playbackModel.isPlaying) { _, _, _ ->
            // This runs in the middle of an edit, with only half of it set
            binding.queueRecycler.removeCallbacks(__refresh)
            binding.queueRecycler.post(__refresh)
        }
        collectImmediately(queueModel.added, queueAdapter::setAdded)
        collectImmediately(homeModel.stats) { queueAdapter.refreshStats() }
        collectImmediately(queueModel.stopMarker, ::updateStopMarker)
        collectImmediately(queueModel.queueEnd) {
            requireBinding().queueEndButton.setIconResource(it.icon)
        }
    }

    private fun arrangeSelectionButtons(binding: FragmentQueueBinding) {
        LayoutArea.QUEUE_SELECTION.arrange(
            requireContext(),
            mapOf(
                "playlist" to binding.queueSelectionPlaylist,
                "queue" to binding.queueSelectionQueue,
                "add" to binding.queueSelectionAdd,
                "next" to binding.queueSelectionNext,
                "remove" to binding.queueSelectionRemove,
                "shuffle" to binding.queueSelectionShuffle,
            ),
            binding.queueSelectionRow,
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

    // Selection bar and its keys match the queue sheet they sit on
    private fun skinSelectionBar(binding: FragmentQueueBinding) {
        val bar: View = binding.queueSelectionBar
        // Live glass shows the sheet's slab through it instead
        if (requireContext().isGlass)
            bar.background =
                if (requireContext().isLiveGlass) null
                else GlassDrawable(GlassTint.PANE, rim = true)
        if (!requireContext().isAcrylic) return
        val animator =
            PaletteAnimator({ bar.isShown }) {
                bar.setBackgroundColor(it.floor)
                bar.tintKeys(it.primary)
            }
        __paletteAnimator = animator
        collectImmediately(acrylicModel.palette, animator::show)
    }

    // The list scrolls up under the buttons, they sit on a piece of the same glass as the sheet
    private fun glassTopRow(binding: FragmentQueueBinding) {
        if (!requireContext().isLiveGlass) return
        val row = binding.queueStopToggle.parent as View
        val frame = binding.queueRecycler.parent as View
        // Drawn over the list, no shadow
        row.translationZ = 1f
        row.outlineProvider = null
        row.doOnLayout {
            frame.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = -row.height }
            binding.queueRecycler.updatePadding(top = row.height)
        }
        val player: View? = parentFragment?.view?.findViewById(R.id.playback_panel_fragment)
        row.liveGlass(player, binding.queueRecycler, tint = GlassTint.BAR, header = true)
    }

    override fun onDestroyBinding(binding: FragmentQueueBinding) {
        __placed = false
        __group?.cancel()
        __group = null
        binding.queueUndoBar.removeCallbacks(__hideUndo)
        __paletteAnimator?.cancel()
        __paletteAnimator = null
        binding.queueRecycler.removeCallbacks(__refresh)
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
        showEdits()
        // The last drop may still be settling
        __group?.let { dropGroup(it.holder) }
        if (queueAdapter.itemCount != queueModel.queue.value.size) return
        __group = groupFor(viewHolder)
        requireNotNull(touchHelper) { "ItemTouchHelper was not available" }.startDrag(viewHolder)
    }

    // Grabbing one of several picked songs drags the lot
    private fun groupFor(viewHolder: RecyclerView.ViewHolder): QueueGroupDrag? {
        val at: Int = viewHolder.bindingAdapterPosition
        if (at == RecyclerView.NO_POSITION) return null
        return QueueGroupDrag(
            requireBinding().queueRecycler,
            queueAdapter,
            viewHolder,
            if (at in __selected) __selected else setOf(at),
            queueModel.queue.value,
            queueModel.index.value,
            queueModel.added.value,
            queueModel.stopMarker.value,
        ) { marked, size, gap ->
            overlay?.update(marked, size, gap)
        }
    }

    private fun dropGroup(holder: RecyclerView.ViewHolder) {
        showEdits()
        val group: QueueGroupDrag = __group ?: return
        // An older row settling shouldn't end the drag of a newer one
        if (group.holder !== holder) return
        __group = null
        if (!group.started || binding == null) return
        val landed: Int = group.finish()
        // One move is much cheaper than trading a lone song all the way there
        if (group.positions.size == 1) queueModel.moveItem(group.positions.single(), landed)
        else queueModel.gatherItems(group.positions, landed)
        // The rows are already there
        queueModel.queueInstructions.consume()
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
        showEdits()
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

    private fun updateStopMarker(gap: Int) {
        val binding = requireBinding()
        val on: Boolean = gap >= 0
        if (binding.context.isRetro) binding.queueStopToggle.isChecked = on
        else {
            val color: Int =
                binding.context
                    .getAttrColorCompat(
                        if (on) androidx.appcompat.R.attr.colorPrimary
                        else MR.attr.colorOnSurfaceVariant,
                    )
                    .defaultColor
            binding.queueStopToggle.setTextColor(color)
            binding.queueStopToggle.iconTint = ColorStateList.valueOf(color)
        }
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
        // Live glass is one slab top to bottom, a line would cut it
        binding.queueDivider.isInvisible =
            binding.context.isLiveGlass ||
                (binding.queueRecycler.layoutManager as LinearLayoutManager)
                    .findFirstCompletelyVisibleItemPosition() < 1
    }

    // Row positions are off until a waiting edit is shown
    private fun showEdits() {
        if (binding != null && queueModel.queueInstructions.flow.value != null) updateQueue()
    }

    private fun updateQueue() {
        // The flows can arrive one at a time, read them together so they match the instructions
        val queue: List<Song> = queueModel.queue.value
        val index: Int = queueModel.index.value
        val isPlaying: Boolean = playbackModel.isPlaying.value
        var instructions = queueModel.queueInstructions.consume()
        val group: QueueGroupDrag? = __group
        if (group?.started == true) {
            // The song changing shouldn't unfold the drag, or jump the list after it
            if (instructions == null) {
                queueModel.scrollTo.consume()
                return
            }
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
