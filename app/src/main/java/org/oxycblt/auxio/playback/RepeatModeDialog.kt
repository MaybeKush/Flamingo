/*
 * Copyright (c) 2026 Auxio Project
 * RepeatModeDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isInvisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.oxycblt.auxio.R
import org.oxycblt.auxio.playback.state.RepeatMode

/** Every repeat mode with what it does, for holding the repeat button. */
fun Context.showRepeatModes(current: RepeatMode, onPick: (RepeatMode) -> Unit) {
    val adapter =
        object :
            ArrayAdapter<RepeatMode>(
                this,
                R.layout.item_repeat_mode,
                R.id.repeat_mode_name,
                RepeatMode.entries,
            ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row: View = super.getView(position, convertView, parent)
                val mode: RepeatMode = RepeatMode.entries[position]
                row.findViewById<ImageView>(R.id.repeat_mode_icon).setImageResource(mode.icon)
                row.findViewById<TextView>(R.id.repeat_mode_name).setText(mode.nameRes)
                row.findViewById<TextView>(R.id.repeat_mode_info).setText(mode.infoRes)
                row.findViewById<View>(R.id.repeat_mode_current).isInvisible = mode != current
                return row
            }
        }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.lbl_repeat_mode)
        .setAdapter(adapter) { _, position -> onPick(RepeatMode.entries[position]) }
        .show()
}
