/*
 * Copyright (c) 2022 Auxio Project
 * ListFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list

import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.recycler.dragSelect
import org.oxycblt.auxio.ui.heroFrom
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent

/**
 * A Fragment containing a selectable list.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
abstract class ListFragment<in T : Music, VB : ViewBinding> :
    SelectionFragment<VB>(), SelectableListListener<T> {
    /**
     * Called when [onClick] is called, but does not result in the item being selected. This more or
     * less corresponds to an [onClick] implementation in a non-[ListFragment].
     *
     * @param item The [T] data of the item that was clicked.
     */
    abstract fun onRealClick(item: T)

    final override fun onClick(item: T, viewHolder: RecyclerView.ViewHolder) {
        if (listModel.selected.value.isNotEmpty()) {
            // Map clicking an item to selecting an item when items are already selected.
            listModel.select(item)
        } else {
            // Delegate to the concrete implementation when we don't select the item.
            if (item is MusicParent) listModel.hero = heroFrom(item.uid, viewHolder.itemView)
            onRealClick(item)
        }
    }

    /** The items currently shown in this list, in order, for range selection. */
    protected open fun displayedItems(): List<Music> = emptyList()

    private val selectableProvider: () -> List<Music> = { displayedItems() }

    override fun onResume() {
        super.onResume()
        listModel.selectableItems = selectableProvider
    }

    override fun onPause() {
        super.onPause()
        if (listModel.selectableItems === selectableProvider) listModel.selectableItems = null
    }

    final override fun onSelect(item: T, viewHolder: RecyclerView.ViewHolder) {
        val items: List<Music> = displayedItems()
        if (items.isEmpty()) {
            listModel.select(item)
            return
        }
        listModel.selectRange(items, item)
        // Can't be picked, dragging from it would only unselect things
        if (item is MusicParent && item.songs.isEmpty()) return
        val recycler: RecyclerView = viewHolder.itemView.parent as? RecyclerView ?: return
        val base: List<Music> = listModel.selected.value
        val adding: Boolean = item in base
        recycler.dragSelect().start(activity?.findViewById(R.id.main_select_scroller)) { row ->
            val over: Music = row.getTag(R.id.tag_drag_item) as? Music ?: return@start
            listModel.selectDrag(items, base, item, over, adding)
        }
    }
}
