/*
 * Copyright (c) 2026 Auxio Project
 * LayoutEditor.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.ItemHeaderBinding
import org.oxycblt.auxio.databinding.ItemTabBinding
import org.oxycblt.auxio.ui.Choice
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.util.inflater

/** Pick an area, then drag its choices around. Tapping one hides it or brings it back. */
class LayoutEditor(private val context: Context) {
    fun show() {
        val areas: List<LayoutArea> = LayoutArea.entries
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.set_layout)
            .setItems(areas.map { context.getString(it.titleRes) }.toTypedArray()) { _, which ->
                edit(areas[which])
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun edit(area: LayoutArea) {
        val builder = MaterialAlertDialogBuilder(context)
        val recycler = RecyclerView(builder.context)
        val adapter = Adapter(area, area.load(context))
        recycler.layoutManager = LinearLayoutManager(builder.context)
        recycler.adapter = adapter
        adapter.touchHelper.attachToRecyclerView(recycler)
        builder
            .setTitle(area.titleRes)
            .setView(recycler)
            .setPositiveButton(R.string.lbl_ok) { _, _ -> area.save(context, adapter.layout()) }
            .setNegativeButton(R.string.lbl_cancel, null)
            .setNeutralButton(R.string.layout_reset) { _, _ -> area.reset(context) }
            // Back to the list of areas, usually there's more than one to change
            .setOnDismissListener { show() }
            .show()
    }

    // A section header when there's no choice
    private class Row(val titleRes: Int, val choice: Choice? = null)

    private class Holder(val binding: ItemTabBinding) : RecyclerView.ViewHolder(binding.root)

    private class Header(val binding: ItemHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    private class Adapter(private val area: LayoutArea, layout: List<List<String>>) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val rows: MutableList<Row> = mutableListOf()
        private val hiddenHeader = Row(R.string.layout_hidden)

        init {
            val headers: List<Row> =
                area.sections.map { Row(it) } + if (area.canHide) listOf(hiddenHeader) else listOf()
            headers.forEachIndexed { i, header ->
                rows.add(header)
                for (key in layout[i]) {
                    val choice: Choice = area.choices.first { it.key == key }
                    rows.add(Row(choice.labelRes, choice))
                }
            }
        }

        val touchHelper =
            ItemTouchHelper(
                object :
                    ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
                    override fun getDragDirs(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ): Int =
                        if (viewHolder is Header) 0 else super.getDragDirs(recyclerView, viewHolder)

                    override fun onMove(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                        target: RecyclerView.ViewHolder,
                    ): Boolean =
                        move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)

                    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

                    override fun clearView(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ) {
                        super.clearView(recyclerView, viewHolder)
                        // The checkbox follows the section it was dropped in
                        val position: Int = viewHolder.bindingAdapterPosition
                        if (position >= 0) notifyItemChanged(position)
                    }
                },
            )

        fun layout(): List<List<String>> {
            val result: MutableList<MutableList<String>> = mutableListOf()
            for (row in rows) {
                val choice: Choice? = row.choice
                if (choice == null) result.add(mutableListOf()) else result.last().add(choice.key)
            }
            if (!area.canHide) result.add(mutableListOf())
            return result
        }

        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = if (rows[position].choice == null) 0 else 1

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): RecyclerView.ViewHolder {
            if (viewType == 0) {
                val header = ItemHeaderBinding.inflate(parent.context.inflater, parent, false)
                header.root.background = null
                return Header(header)
            }
            val holder = Holder(ItemTabBinding.inflate(parent.context.inflater, parent, false))
            holder.binding.root.setOnClickListener { toggle(holder.bindingAdapterPosition) }
            holder.binding.tabDragHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) touchHelper.startDrag(holder)
                false
            }
            return holder
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row: Row = rows[position]
            if (holder is Header) holder.binding.root.setText(row.titleRes)
            if (holder !is Holder) return
            val hidden: Int = rows.indexOf(hiddenHeader)
            holder.binding.tabCheckBox.apply {
                setText(row.titleRes)
                isChecked = hidden < 0 || position < hidden
                isEnabled = area.canHide && row.choice?.locked == false
            }
        }

        private fun move(from: Int, to: Int): Boolean {
            // Nothing goes above the first header
            if (from < 0 || to < 1) return false
            val choice: Choice = rows[from].choice ?: return false
            val hidden: Int = rows.indexOf(hiddenHeader)
            if (choice.locked && hidden in 0..to) return false
            rows.add(to, rows.removeAt(from))
            notifyItemMoved(from, to)
            return true
        }

        private fun toggle(position: Int) {
            val choice: Choice = rows.getOrNull(position)?.choice ?: return
            if (!area.canHide || choice.locked) return
            val hidden: Int = rows.indexOf(hiddenHeader)
            val headers: List<Int> = rows.indices.filter { rows[it].choice == null }
            val row: Row = rows.removeAt(position)
            // Shown ones go to the bottom, hidden ones back to the end of their usual section
            // Ones that start out hidden have no usual section
            val home: Int = if (choice.section < area.sections.size) choice.section else 0
            val to: Int = if (position > hidden) headers[home + 1] else rows.size
            rows.add(to, row)
            notifyItemMoved(position, to)
            notifyItemChanged(to)
        }
    }
}
