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
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.getSystemService
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.DialogQueuesBinding
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder

@AndroidEntryPoint
class QueuesDialog : DialogFragment() {
    @Inject lateinit var slots: QueueSlotsManager
    private var __items: List<QueueSlotsManager.Info> = listOf()
    private var __adapter: SlotAdapter? = null
    // The queue being renamed, what's typed so far survives the rows being rebound
    private var __editing = NOT_EDITING
    private var __draft = ""
    private var __selectDraft = false
    // The queue being dragged, the list is left alone until it's dropped
    private var __dragging = NOT_EDITING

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
                        val from: Int = viewHolder.bindingAdapterPosition
                        val to: Int = target.bindingAdapterPosition
                        if (from !in __items.indices || to !in __items.indices) return false
                        __dragging = __items[from].id
                        __items = __items.toMutableList().apply { add(to, removeAt(from)) }
                        adapter.notifyItemMoved(from, to)
                        return true
                    }

                    override fun clearView(
                        recyclerView: RecyclerView,
                        viewHolder: RecyclerView.ViewHolder,
                    ) {
                        super.clearView(recyclerView, viewHolder)
                        val id: Long = __dragging
                        if (id == NOT_EDITING) return
                        __dragging = NOT_EDITING
                        val to: Int = __items.indexOfFirst { it.id == id }
                        val from: Int = slots.infos.value.indexOfFirst { it.id == id }
                        // Can't change the list while it's still laying out
                        recyclerView.post {
                            slots.move(from, to)
                            __items = slots.infos.value
                            adapter.notifyDataSetChanged()
                        }
                    }

                    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

                    override fun isLongPressDragEnabled() = false
                },
            )
        touchHelper.attachToRecyclerView(binding.queuesRecycler)
        adapter.startDrag = { touchHelper.startDrag(it) }

        lifecycleScope.launch {
            slots.infos.collect {
                if (__dragging != NOT_EDITING) return@collect
                __items = it
                adapter.notifyDataSetChanged()
            }
        }

        return SfxDialogBuilder(requireContext())
            .setTitle(R.string.lbl_queues)
            .setView(binding.root)
            .setNeutralButton(R.string.lbl_queue_remove_others) { _, _ -> slots.removeOthers() }
            .setPositiveButton(R.string.lbl_queue_close, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        // The dialog had no text field when it was made, so it blocks the keyboard
        dialog
            ?.window
            ?.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            )
    }

    override fun onDismiss(dialog: DialogInterface) {
        commitRename()
        super.onDismiss(dialog)
    }

    private fun startRename(info: QueueSlotsManager.Info) {
        commitRename()
        __editing = info.id
        __draft = info.name
        __selectDraft = true
        __adapter?.notifyDataSetChanged()
    }

    private fun commitRename() {
        val id: Long = __editing
        if (id == NOT_EDITING) return
        __editing = NOT_EDITING
        val name: String = __draft.trim()
        if (name.isNotEmpty()) slots.rename(id, name)
        __adapter?.notifyDataSetChanged()
    }

    private fun showKeyboard(input: EditText) {
        input.post {
            input.requestFocus()
            if (__selectDraft) input.selectAll() else input.setSelection(input.length())
            __selectDraft = false
            input.context
                .getSystemService<InputMethodManager>()
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard(view: View) {
        view.context
            .getSystemService<InputMethodManager>()
            ?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private inner class SlotAdapter : RecyclerView.Adapter<SlotHolder>() {
        var startDrag: (RecyclerView.ViewHolder) -> Unit = {}

        override fun getItemCount() = __items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SlotHolder {
            val holder =
                SlotHolder(
                    LayoutInflater.from(parent.context)
                        .inflate(R.layout.item_queue_slot, parent, false),
                )
            holder.input.doAfterTextChanged {
                if (holder.slotId == __editing) __draft = it.toString()
            }
            holder.input.setOnEditorActionListener { view, action, _ ->
                if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                hideKeyboard(view)
                commitRename()
                true
            }
            return holder
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(holder: SlotHolder, position: Int) {
            val info: QueueSlotsManager.Info = __items[position]
            holder.number.text = (position + 1).toString()
            holder.name.text = info.name
            holder.slotId = info.id
            val editing: Boolean = info.id == __editing
            holder.name.isVisible = !editing
            holder.input.isVisible = editing
            if (editing) {
                if (holder.input.text.toString() != __draft) holder.input.setText(__draft)
                showKeyboard(holder.input)
            }
            holder.rename.setImageResource(
                if (editing) R.drawable.ic_check_24 else R.drawable.ic_edit_24,
            )
            holder.radio.isChecked = info.isActive
            holder.playing.isInvisible = !info.isActive
            holder.delete.isVisible = !(info.isActive && __items.size == 1)
            holder.itemView.setOnClickListener {
                if (info.id == __editing) return@setOnClickListener
                hideKeyboard(it)
                commitRename()
                slots.switchTo(info.id)
            }
            holder.rename.setOnClickListener {
                if (info.id != __editing) {
                    startRename(info)
                    return@setOnClickListener
                }
                hideKeyboard(it)
                commitRename()
            }
            holder.delete.setOnClickListener {
                if (info.id == __editing) {
                    __editing = NOT_EDITING
                    hideKeyboard(it)
                }
                slots.remove(info.id)
            }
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
        val input: EditText = view.findViewById(R.id.slot_name_edit)
        var slotId = NOT_EDITING
        val rename: ImageButton = view.findViewById(R.id.slot_rename)
        val delete: ImageButton = view.findViewById(R.id.slot_delete)
    }

    private companion object {
        const val NOT_EDITING = -1L
    }
}
