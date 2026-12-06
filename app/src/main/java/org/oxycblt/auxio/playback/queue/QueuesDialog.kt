/*
 * Copyright (c) 2026 Auxio Project
 * QueuesDialog.kt is part of Auxio.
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
import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogQueuesBinding

@AndroidEntryPoint
class QueuesDialog : DialogFragment() {
    @Inject lateinit var slots: QueueSlotsManager
    private var __items: List<QueueSlotsManager.Info> = listOf()
    private var __adapter: SlotAdapter? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        slots.refresh()
        val binding: DialogQueuesBinding = DialogQueuesBinding.inflate(layoutInflater)
        val adapter = SlotAdapter()
        __adapter = adapter
        binding.queuesRecycler.layoutManager = LinearLayoutManager(requireContext())
        binding.queuesRecycler.adapter = adapter

        val touchHelper =
            ItemTouchHelper(
                object :
                    ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
                    override fun onMove(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                        target: RecyclerView.ViewHolder,
                    ): Boolean {
                        slots.move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                        return true
                    }

                    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

                    override fun isLongPressDragEnabled() = false
                },
            )
        touchHelper.attachToRecyclerView(binding.queuesRecycler)
        adapter.startDrag = { touchHelper.startDrag(it) }

        lifecycleScope.launch {
            slots.infos.collect {
                __items = it
                adapter.notifyDataSetChanged()
            }
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lbl_queues)
            .setView(binding.root)
            .setNeutralButton(R.string.lbl_queue_remove_others) { _, _ -> slots.removeOthers() }
            .setPositiveButton(R.string.lbl_queue_close, null)
            .create()
    }

    private fun askRename(info: QueueSlotsManager.Info) {
        val input = EditText(requireContext())
        input.setText(info.name)
        input.setSelectAllOnFocus(true)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lbl_queue_rename)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name: String = input.text.toString().trim()
                if (name.isNotEmpty()) slots.rename(info.id, name)
            }
            .show()
    }

    private inner class SlotAdapter : RecyclerView.Adapter<SlotHolder>() {
        var startDrag: (RecyclerView.ViewHolder) -> Unit = {}

        override fun getItemCount() = __items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            SlotHolder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_queue_slot, parent, false),
            )

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(holder: SlotHolder, position: Int) {
            val info: QueueSlotsManager.Info = __items[position]
            holder.number.text = (position + 1).toString()
            holder.name.text = info.name
            holder.radio.isChecked = info.isActive
            holder.playing.isInvisible = !info.isActive
            holder.delete.isVisible = !(info.isActive && __items.size == 1)
            holder.itemView.setOnClickListener { slots.switchTo(info.id) }
            holder.rename.setOnClickListener { askRename(info) }
            holder.delete.setOnClickListener { slots.remove(info.id) }
            holder.handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) startDrag(holder)
                false
            }
        }
    }

    private class SlotHolder(view: View) : RecyclerView.ViewHolder(view) {
        val handle: ImageView = view.findViewById(R.id.slot_handle)
        val radio: RadioButton = view.findViewById(R.id.slot_radio)
        val number: TextView = view.findViewById(R.id.slot_number)
        val playing: ImageView = view.findViewById(R.id.slot_playing)
        val name: TextView = view.findViewById(R.id.slot_name)
        val rename: ImageButton = view.findViewById(R.id.slot_rename)
        val delete: ImageButton = view.findViewById(R.id.slot_delete)
    }
}
