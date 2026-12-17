/*
 * Copyright (c) 2023 Auxio Project
 * FlexibleListAdapter.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.adapter

import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import androidx.recyclerview.widget.AdapterListUpdateCallback
import androidx.recyclerview.widget.AsyncDifferConfig
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executor
import kotlin.math.min
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicTheme
import org.oxycblt.auxio.ui.morph
import timber.log.Timber as L

/**
 * A variant of ListDiffer with more flexible updates.
 *
 * @param diffCallback A [DiffUtil.ItemCallback] to compare list updates with.
 * @author Alexander Capehart (OxygenCobalt)
 */
abstract class FlexibleListAdapter<T, VH : RecyclerView.ViewHolder>(
    diffCallback: DiffUtil.ItemCallback<T>,
) : RecyclerView.Adapter<VH>(), AcrylicTheme.Follower {
    @Suppress("LeakingThis") private val differ = FlexibleListDiffer(this, diffCallback)

    private var __recycler: RecyclerView? = null
    private var __held = false
    private var __pending: AcrylicPalette? = null

    final override fun getItemCount() = differ.currentList.size

    override val rebuilds: Boolean
        get() = true

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        __recycler = recyclerView
        if (AcrylicTheme.following) AcrylicTheme.add(this)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        __recycler = null
        AcrylicTheme.remove(this)
    }

    /**
     * The rows were inflated with the old song's accent, so they're built again with the new one.
     */
    override fun follow(palette: AcrylicPalette) {
        // Rebuilding the rows under a finger would drop the drag
        if (__held) {
            __pending = palette
            return
        }
        val recycler: RecyclerView = __recycler ?: return
        val state: Parcelable? = recycler.layoutManager?.onSaveInstanceState()
        // The recycler may hold this inside a ConcatAdapter
        recycler.swapAdapter(recycler.adapter, true)
        // Or the old rows come straight back out of the pool
        recycler.recycledViewPool.clear()
        state?.let { recycler.layoutManager?.onRestoreInstanceState(it) }
    }

    /** Puts off [follow] while a row is being dragged, it runs once [hold] is false again. */
    fun holdFollow(hold: Boolean) {
        if (__held == hold) return
        __held = hold
        if (hold) return
        __pending?.let {
            __pending = null
            follow(it)
        }
    }

    /** The current list stored by the adapter's differ instance. */
    val currentList: List<T>
        get() = differ.currentList

    /** @see currentList */
    fun getItem(at: Int) = differ.currentList[at]

    /**
     * Takes the rows [matches] picks out of the list right away, before the data behind the list
     * has caught up. The real update that follows finds nothing left to change.
     */
    fun removeNow(matches: (Any?) -> Boolean) {
        val old: List<T> = differ.currentList
        val at: Int = old.indexOfFirst { matches(it) }
        if (at < 0) return
        val kept: List<T> = old.filterNot { matches(it) }
        val removed: Int = old.size - kept.size
        // One row slides out, several are just diffed away
        val instructions: UpdateInstructions =
            if (removed == 1) UpdateInstructions.Remove(at, 1) else UpdateInstructions.Diff
        update(kept, instructions)
    }

    /**
     * Update the adapter with new data.
     *
     * @param newList The new list of data to update with.
     * @param instructions The [UpdateInstructions] to visually update the list with.
     * @param callback Called when the update is completed. May be done asynchronously.
     */
    fun update(
        newList: List<T>,
        instructions: UpdateInstructions?,
        callback: (() -> Unit)? = null,
    ) {
        L.d("Updating list to ${newList.size} items with $instructions")
        val recycler: RecyclerView? = __recycler
        // A re-sort slides the rows to their new spots
        if (recycler != null && instructions is UpdateInstructions.Replace)
            recycler.morph { differ.update(newList, instructions, callback) }
        else differ.update(newList, instructions, callback)
    }
}

/**
 * Arbitrary instructions that can be given to a [FlexibleListAdapter] to direct how it updates
 * data.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
sealed interface UpdateInstructions {
    /** Use an asynchronous diff. Useful for unpredictable updates, but looks chaotic and janky. */
    data object Diff : UpdateInstructions

    /**
     * Visually replace all items from a given point. More visually coherent than [Diff].
     *
     * @param from The index at which to start replacing items (inclusive)
     */
    data class Replace(val from: Int) : UpdateInstructions

    /**
     * Add a new set of items.
     *
     * @param at The position at which to add.
     * @param size The amount of items to add.
     */
    data class Add(val at: Int, val size: Int) : UpdateInstructions

    /**
     * Move one item to another location.
     *
     * @param from The index of the item to move.
     * @param to The index to move the item to.
     */
    data class Move(val from: Int, val to: Int) : UpdateInstructions

    /**
     * Remove an item.
     *
     * @param at The location that the item should be removed from.
     * @param size The amount of items to add.
     */
    data class Remove(val at: Int, val size: Int) : UpdateInstructions
}

/** Both as one. Neither describes the change anymore if they pile up before the list catches up. */
fun UpdateInstructions?.then(next: UpdateInstructions): UpdateInstructions =
    when {
        this == null -> next
        this is UpdateInstructions.Replace || next is UpdateInstructions.Replace ->
            UpdateInstructions.Replace(0)
        else -> UpdateInstructions.Diff
    }

/**
 * Vendor of AsyncListDiffer with more flexible update functionality.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
private class FlexibleListDiffer<T>(
    adapter: RecyclerView.Adapter<*>,
    diffCallback: DiffUtil.ItemCallback<T>,
) {
    private val updateCallback = AdapterListUpdateCallback(adapter)
    private val config = AsyncDifferConfig.Builder(diffCallback).build()
    private val mainThreadExecutor = sMainThreadExecutor

    private class MainThreadExecutor : Executor {
        val mHandler = Handler(Looper.getMainLooper())

        override fun execute(command: Runnable) {
            mHandler.post(command)
        }
    }

    var currentList = emptyList<T>()
        private set

    private var maxScheduledGeneration = 0
    private var __diffing = false

    fun update(newList: List<T>, instructions: UpdateInstructions?, callback: (() -> Unit)?) {
        // incrementing generation means any currently-running diffs are discarded when they finish
        val runGeneration = ++maxScheduledGeneration
        // Telling the adapter about the wrong rows leaves them showing the wrong things
        val behind: Boolean = __diffing
        __diffing = false
        val fits: Boolean =
            when (instructions) {
                is UpdateInstructions.Add ->
                    !behind && newList.size == currentList.size + instructions.size
                is UpdateInstructions.Remove ->
                    !behind && newList.size == currentList.size - instructions.size
                is UpdateInstructions.Move -> !behind && newList.size == currentList.size
                else -> true
            }
        when (val used = if (fits) instructions else null) {
            is UpdateInstructions.Replace -> {
                updateCallback.onRemoved(used.from, currentList.size - used.from)
                currentList = newList
                if (newList.lastIndex >= used.from) {
                    // Need to re-insert the new data.
                    updateCallback.onInserted(used.from, newList.size - used.from)
                }
                callback?.invoke()
            }
            is UpdateInstructions.Add -> {
                currentList = newList
                updateCallback.onInserted(used.at, used.size)
                callback?.invoke()
            }
            is UpdateInstructions.Move -> {
                currentList = newList
                updateCallback.onMoved(used.from, used.to)
                callback?.invoke()
            }
            is UpdateInstructions.Remove -> {
                currentList = newList
                updateCallback.onRemoved(used.at, used.size)
                callback?.invoke()
            }
            is UpdateInstructions.Diff,
            null -> diffList(currentList, newList, runGeneration, callback)
        }
    }

    private fun diffList(
        oldList: List<T>,
        newList: List<T>,
        runGeneration: Int,
        callback: (() -> Unit)?,
    ) {
        if (oldList === newList) {
            callback?.invoke()
            return
        }

        // fast simple remove all
        if (newList.isEmpty()) {
            L.d("Short-circuiting diff to remove all")
            val countRemoved = oldList.size
            currentList = emptyList()
            // notify last, after list is updated
            updateCallback.onRemoved(0, countRemoved)
            callback?.invoke()
            return
        }

        // fast simple first insert
        if (oldList.isEmpty()) {
            L.d("Short-circuiting diff to insert all")
            currentList = newList
            // notify last, after list is updated
            updateCallback.onInserted(0, newList.size)
            callback?.invoke()
            return
        }

        __diffing = true
        config.backgroundThreadExecutor.execute {
            // Skip rows that didn't change at either end, most updates only touch a few rows
            var start = 0
            val minSize: Int = min(oldList.size, newList.size)
            while (start < minSize && isSame(oldList[start], newList[start])) start++
            var oldEnd: Int = oldList.size
            var newEnd: Int = newList.size
            while (
                oldEnd > start && newEnd > start && isSame(oldList[oldEnd - 1], newList[newEnd - 1])
            ) {
                oldEnd--
                newEnd--
            }
            if (oldEnd - start > MAX_DIFF_SPAN || newEnd - start > MAX_DIFF_SPAN) {
                // Myers diff gets quadratic on big reorders, just rebind the changed span instead
                mainThreadExecutor.execute {
                    if (maxScheduledGeneration != runGeneration) return@execute
                    __diffing = false
                    currentList = newList
                    dispatchSpan(start, oldEnd - start, newEnd - start)
                    callback?.invoke()
                }
                return@execute
            }
            val oldSub: List<T> = oldList.subList(start, oldEnd)
            val newSub: List<T> = newList.subList(start, newEnd)
            val result =
                DiffUtil.calculateDiff(
                    object : DiffUtil.Callback() {
                        override fun getOldListSize(): Int {
                            return oldSub.size
                        }

                        override fun getNewListSize(): Int {
                            return newSub.size
                        }

                        override fun areItemsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean {
                            val oldItem: T? = oldSub[oldItemPosition]
                            val newItem: T? = newSub[newItemPosition]
                            return if (oldItem != null && newItem != null) {
                                config.diffCallback.areItemsTheSame(oldItem, newItem)
                            } else oldItem == null && newItem == null
                            // If both items are null we consider them the same.
                        }

                        override fun areContentsTheSame(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Boolean {
                            val oldItem: T? = oldSub[oldItemPosition]
                            val newItem: T? = newSub[newItemPosition]
                            if (oldItem != null && newItem != null) {
                                return config.diffCallback.areContentsTheSame(oldItem, newItem)
                            }
                            if (oldItem == null && newItem == null) {
                                return true
                            }
                            throw AssertionError()
                        }

                        override fun getChangePayload(
                            oldItemPosition: Int,
                            newItemPosition: Int,
                        ): Any? {
                            val oldItem: T? = oldSub[oldItemPosition]
                            val newItem: T? = newSub[newItemPosition]
                            if (oldItem != null && newItem != null) {
                                return config.diffCallback.getChangePayload(oldItem, newItem)
                            }
                            throw AssertionError()
                        }
                    },
                )

            mainThreadExecutor.execute {
                if (maxScheduledGeneration == runGeneration) {
                    __diffing = false
                    L.d("Applying calculated diff")
                    currentList = newList
                    result.dispatchUpdatesTo(OffsetUpdateCallback(updateCallback, start))
                    callback?.invoke()
                }
            }
        }
    }

    private fun isSame(oldItem: T?, newItem: T?): Boolean {
        if (oldItem === newItem) return true
        if (oldItem == null || newItem == null) return false
        return config.diffCallback.areItemsTheSame(oldItem, newItem) &&
            config.diffCallback.areContentsTheSame(oldItem, newItem)
    }

    private fun dispatchSpan(start: Int, oldSpan: Int, newSpan: Int) {
        val common: Int = min(oldSpan, newSpan)
        if (common > 0) updateCallback.onChanged(start, common, null)
        if (oldSpan > common) updateCallback.onRemoved(start + common, oldSpan - common)
        if (newSpan > common) updateCallback.onInserted(start + common, newSpan - common)
    }

    companion object {
        private val sMainThreadExecutor: Executor = MainThreadExecutor()
        private const val MAX_DIFF_SPAN = 2000
    }
}

private class OffsetUpdateCallback(private val inner: ListUpdateCallback, private val offset: Int) :
    ListUpdateCallback {
    override fun onInserted(position: Int, count: Int) = inner.onInserted(position + offset, count)

    override fun onRemoved(position: Int, count: Int) = inner.onRemoved(position + offset, count)

    override fun onMoved(fromPosition: Int, toPosition: Int) =
        inner.onMoved(fromPosition + offset, toPosition + offset)

    override fun onChanged(position: Int, count: Int, payload: Any?) =
        inner.onChanged(position + offset, count, payload)
}
