/*
 * Copyright (c) 2021 Auxio Project
 * QueueDragCallback.kt is part of Auxio.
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

import android.graphics.Canvas
import android.view.ViewConfiguration
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import org.oxycblt.auxio.list.recycler.MaterialDragCallback

/**
 * A highly customized [ItemTouchHelper.Callback] that enables some extra eye candy in the queue UI,
 * such as an animation when lifting items.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class QueueDragCallback(
    private val queueModel: QueueViewModel,
    private val group: () -> QueueGroupDrag?,
    private val onReleased: () -> Unit,
    private val onRemove: (Int) -> Unit,
) : MaterialDragCallback() {
    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder,
    ): Boolean {
        val from: Int = viewHolder.bindingAdapterPosition
        val to: Int = target.bindingAdapterPosition
        val drag: QueueGroupDrag = group() ?: return queueModel.moveQueueDataItems(from, to)
        if (from < 0 || to < 0) return false
        // Only the rows move until it's dropped
        drag.merge()
        drag.move(from, to)
        return true
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean,
    ) {
        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        val drag: QueueGroupDrag = group() ?: return
        if (drag.started || !isCurrentlyActive) return
        if (actionState != ItemTouchHelper.ACTION_STATE_DRAG) return
        // Just touching the handle shouldn't gather them
        if (abs(dY) < ViewConfiguration.get(recyclerView.context).scaledTouchSlop) return
        recyclerView.post { drag.merge() }
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        recyclerView.post { onReleased() }
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        onRemove(viewHolder.bindingAdapterPosition)
    }
}
