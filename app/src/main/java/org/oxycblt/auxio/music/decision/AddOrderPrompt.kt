/*
 * Copyright (c) 2026 Auxio Project
 * AddOrderPrompt.kt is part of Auxio.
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
 
package org.oxycblt.auxio.music.decision

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.musikr.Song

/** Asks in what order songs should be added to a playlist, then hands back the sorted list. */
class AddOrderPrompt(private val context: Context) {
    private val modes: List<Sort.Mode> =
        listOf(
            Sort.Mode.ByDateAdded,
            Sort.Mode.ByDateModified,
            Sort.Mode.ByName,
            Sort.Mode.ByArtist,
            Sort.Mode.ByAlbum,
            Sort.Mode.ByTrack,
            Sort.Mode.ByDate,
            Sort.Mode.ByDuration,
            Sort.Mode.ByRating,
            Sort.Mode.ByPlayCount,
            Sort.Mode.ByLastPlayed,
        )

    fun show(songs: List<Song>, onChosen: (List<Song>) -> Unit) {
        // Nothing to order
        if (songs.size < 2) {
            onChosen(songs)
            return
        }
        val density: Float = context.resources.displayMetrics.density
        val pad: Int = (20 * density).toInt()

        val group = RadioGroup(context)
        val keepId: Int = android.view.View.generateViewId()
        group.addView(
            MaterialRadioButton(context).apply {
                id = keepId
                text = context.getString(R.string.lbl_order_keep)
            },
        )
        val modeIds: List<Int> = modes.map { mode ->
            val id: Int = android.view.View.generateViewId()
            group.addView(
                MaterialRadioButton(context).apply {
                    this.id = id
                    text = context.getString(mode.stringRes)
                },
            )
            id
        }
        // Date added = when the file landed on the phone, so oldest first by default
        group.check(modeIds[0])

        val reverse =
            MaterialCheckBox(context).apply { text = context.getString(R.string.lbl_order_reverse) }

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(pad, pad / 2, pad, 0)
        content.addView(group)
        content.addView(
            reverse,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val scroll = ScrollView(context)
        scroll.addView(content)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lbl_order_title)
            .setView(scroll)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                val checked: Int = group.checkedRadioButtonId
                val index: Int = modeIds.indexOf(checked)
                val direction: Sort.Direction =
                    if (reverse.isChecked) Sort.Direction.DESCENDING else Sort.Direction.ASCENDING
                onChosen(
                    when {
                        index == -1 && reverse.isChecked -> songs.reversed()
                        index == -1 -> songs
                        else -> Sort(modes[index], direction).songs(songs)
                    },
                )
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }
}
