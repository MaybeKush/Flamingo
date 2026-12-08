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

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import org.oxycblt.auxio.detail.CoverSearch
import org.oxycblt.auxio.detail.TagEditDialog
import org.oxycblt.auxio.detail.coverSearchTerm
import org.oxycblt.auxio.detail.saveSongCover
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.EditClickListListener
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PinchZoomListener
import org.oxycblt.auxio.list.recycler.ZoomController
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.ui.rateOnHold
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.shuffleOnSwipeUp
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.confirmRemove
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.replaceSystemBarInsetsCompat
import org.oxycblt.auxio.util.requestDelete
import org.oxycblt.auxio.util.share
import org.oxycblt.auxio.util.showToast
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
    private val listModel: ListViewModel by activityViewModels()
    private val deleteLauncher: ActivityResultLauncher<IntentSenderRequest> =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            setSelection(setOf())
            musicModel.refresh()
        }
    private val queueAdapter = QueueAdapter(this, ::longSelect)
    private var __selected: Set<Int> = setOf()
    private var __anchor = RecyclerView.NO_POSITION
    private var __placed = false
    private var touchHelper: ItemTouchHelper? = null
    private var overlay: QueueOverlay? = null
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
            addOnItemTouchListener(PinchZoomListener(context) { queueZoom.step(it) })
            touchHelper =
                ItemTouchHelper(QueueDragCallback(queueModel)).also {
                    it.attachToRecyclerView(this)
                }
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
                    stopPrefs().getFloat(KEY_STOP_KNOB, -1f),
                    ::dragStopMarker,
                ) {
                    stopPrefs().edit().putFloat(KEY_STOP_KNOB, it).apply()
                }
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
        binding.queueSelectionClose.setOnClickListener { setSelection(setOf()) }
        binding.queueSelectionDelete.setOnClickListener {
            val songs: List<Song> = selectedSongs()
            if (songs.isEmpty()) return@setOnClickListener
            requireContext()
                .confirmRemove(
                    R.string.lng_remove_from_queue,
                    songs.size,
                    onRemove = ::removeSelected,
                    onDeleteFiles = { deleteLauncher.requestDelete(requireContext(), songs) },
                )
        }
        binding.queueSelectionRate.setOnClickListener {
            val songs: List<Song> = selectedSongs()
            val labels: Array<String> =
                arrayOf(getString(R.string.lbl_rating_none)) + (1..5).map { "★ $it" }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.lbl_rate_selection)
                .setItems(labels) { _, rating ->
                    homeModel.rateAll(songs, rating)
                    setSelection(setOf())
                }
                .show()
        }
        binding.queueSelectionRate.rateOnHold(
            requireActivity().onBackPressedDispatcher,
            { homeModel.commonRating(selectedSongs()) },
        ) { rating ->
            homeModel.rateAll(selectedSongs(), rating)
            setSelection(setOf())
        }
        binding.queueSelectionMore.setOnClickListener {
            val songs: List<Song> = selectedSongs()
            val song: Song? = songs.singleOrNull()
            if (song != null) listModel.openMenu(R.menu.song, song, PlaySong.ByItself)
            else listModel.openMenu(R.menu.selection, songs)
            setSelection(setOf())
        }
        binding.queueSelectionRemove.setOnClickListener { removeSelected() }
        binding.queueSelectionShare.setOnClickListener {
            requireContext().share(selectedSongs())
            setSelection(setOf())
        }
        binding.queueSelectionTags.setOnClickListener {
            val song: Song = selectedSongs().singleOrNull() ?: return@setOnClickListener
            TagEditDialog.newInstance(song)
                .show(requireActivity().supportFragmentManager, "tag_edit")
            setSelection(setOf())
        }
        binding.queueSelectionArt.setOnClickListener {
            val song: Song = selectedSongs().singleOrNull() ?: return@setOnClickListener
            val activity = requireActivity()
            CoverSearch(activity).show(coverSearchTerm(activity, song)) { bytes ->
                saveSongCover(activity.applicationContext, song, bytes)
            }
            setSelection(setOf())
        }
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
        binding.queueSelectionMix.setOnClickListener {
            playbackModel.mixIntoQueue(selectedSongs())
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
        collectImmediately(homeModel.stats) { queueAdapter.refreshStats() }
        collectImmediately(queueModel.stopMarker, ::updateStopMarker)
    }

    private fun arrangeSelectionButtons(binding: FragmentQueueBinding) {
        val top = binding.queueSelectionPlaylist.parent as ViewGroup
        val bottom = binding.queueSelectionArt.parent as ViewGroup
        LayoutArea.QUEUE_SELECTION.arrange(
            requireContext(),
            mapOf(
                "playlist" to binding.queueSelectionPlaylist,
                "queue" to binding.queueSelectionQueue,
                "next" to binding.queueSelectionNext,
                "mix" to binding.queueSelectionMix,
                "remove" to binding.queueSelectionRemove,
                "delete" to binding.queueSelectionDelete,
                "shuffle" to binding.queueSelectionShuffle,
                "art" to binding.queueSelectionArt,
                "tags" to binding.queueSelectionTags,
                "rate" to binding.queueSelectionRate,
                "share" to binding.queueSelectionShare,
                "more" to binding.queueSelectionMore,
            ),
            top,
            bottom,
        )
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

    private fun removeSelected() {
        __selected.sortedDescending().forEach { queueModel.removeQueueDataItem(it) }
        setSelection(setOf())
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
        val total: Int = queueModel.queue.value.size
        binding.queueSelectionCount.text =
            getString(R.string.fmt_selected_of, positions.size, total)
        binding.queueSelectionAll.isChecked = total > 0 && positions.size == total
        // Tags and art work on one song at a time
        val single: Boolean = positions.size == 1
        binding.queueSelectionTags.isEnabled = single
        binding.queueSelectionTags.alpha = if (single) 1f else 0.38f
        binding.queueSelectionArt.isEnabled = single
        binding.queueSelectionArt.alpha = if (single) 1f else 0.38f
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

    private fun updateQueue(queue: List<Song>, index: Int, isPlaying: Boolean) {
        val instructions = queueModel.queueInstructions.consume()
        // Positions shift when the queue is edited
        if (instructions != null && __selected.isNotEmpty()) setSelection(setOf())
        queueAdapter.update(queue, instructions)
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
        const val KEY_STOP_GAP = "stop_marker_gap"
        const val KEY_STOP_KNOB = "stop_marker_knob"
    }
}
