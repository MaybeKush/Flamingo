/*
 * Copyright (c) 2026 Auxio Project
 * QueuePicker.kt is part of Auxio.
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

import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.musikr.Song

/** Pick a queue for [songs] or make a new one. [onAdded] only runs if that happened. */
fun Fragment.pickQueue(slots: QueueSlotsManager, songs: List<Song>, onAdded: () -> Unit) {
    // So the playing one is listed too
    slots.refresh()
    val infos = slots.infos.value
    val names: List<String> = infos.map {
        if (it.isActive) "${it.name} (${getString(R.string.lbl_queue_playing)})" else it.name
    }
    val rows: Array<String> = (listOf(getString(R.string.lbl_new_queue)) + names).toTypedArray()
    SfxDialogBuilder(requireContext())
        .setTitle(R.string.lbl_queues)
        .setItems(rows) { _, which ->
            if (which == 0) {
                createQueue(slots, songs, onAdded)
                return@setItems
            }
            val info = infos[which - 1]
            slots.addToQueueSlot(info.id, songs)
            showAdded(info.name)
            onAdded()
        }
        .show()
}

private fun Fragment.showDropped(name: String, dropped: List<String>) {
    Toast.makeText(
            requireContext(),
            getString(R.string.lng_queue_added_dropped, name, dropped.joinToString()),
            Toast.LENGTH_LONG,
        )
        .show()
}

private fun Fragment.createQueue(slots: QueueSlotsManager, songs: List<Song>, onAdded: () -> Unit) {
    val input = EditText(requireContext())
    input.isSingleLine = true
    input.setHint(R.string.lbl_queue_selection)
    val frame = FrameLayout(requireContext())
    val side: Int = resources.getDimensionPixelSize(R.dimen.spacing_large)
    frame.setPadding(side, 0, side, 0)
    frame.addView(input)
    val dialog =
        SfxDialogBuilder(requireContext())
            .setTitle(R.string.lbl_new_queue)
            .setView(frame)
            .setNegativeButton(R.string.lbl_cancel, null)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                val name: String =
                    input.text.toString().trim().ifEmpty {
                        getString(R.string.lbl_queue_selection)
                    }
                val dropped: List<String> = slots.addNewQueue(songs, name)
                if (dropped.isEmpty()) showAdded(name) else showDropped(name, dropped)
                onAdded()
            }
            .create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    input.requestFocus()
}

private fun Fragment.showAdded(name: String) {
    Toast.makeText(
            requireContext(),
            getString(R.string.lng_queue_added_to, name),
            Toast.LENGTH_SHORT,
        )
        .show()
}
