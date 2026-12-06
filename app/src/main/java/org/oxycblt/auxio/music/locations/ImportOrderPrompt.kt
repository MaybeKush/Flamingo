/*
 * Copyright (c) 2026 Auxio Project
 * ImportOrderPrompt.kt is part of Auxio.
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
 
package org.oxycblt.auxio.music.locations

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.sort.ShuffleSeed
import org.oxycblt.auxio.list.sort.Sort

/** Asks in what order songs added to the library should show up, hands back the [Sort] picked. */
class ImportOrderPrompt(private val context: Context) {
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
            Sort.Mode.ByShuffle,
        )

    fun show(onChosen: (Sort) -> Unit, onSkipped: () -> Unit) {
        val density: Float = context.resources.displayMetrics.density
        val pad: Int = (20 * density).toInt()

        val group = RadioGroup(context)
        val modeIds: List<Int> = modes.map { mode ->
            val id: Int = View.generateViewId()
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

        val hint =
            TextView(context).apply {
                setText(R.string.lbl_order_hint)
                textSize = 14f
            }

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(pad, pad / 2, pad, 0)
        content.addView(hint)
        content.addView(group)
        content.addView(
            reverse,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        // Capped so the buttons below can never get pushed off screen
        val maxHeight: Int = (context.resources.displayMetrics.heightPixels * 0.5f).toInt()
        val scroll =
            object : ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    super.onMeasure(
                        widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST),
                    )
                }
            }
        scroll.addView(content)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lbl_order_title)
            .setView(scroll)
            .setCancelable(false)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                val mode: Sort.Mode = modes[modeIds.indexOf(group.checkedRadioButtonId)]
                val direction: Sort.Direction =
                    if (reverse.isChecked) Sort.Direction.DESCENDING else Sort.Direction.ASCENDING
                if (mode == Sort.Mode.ByShuffle) ShuffleSeed.reroll()
                onChosen(Sort(mode, direction))
            }
            .setNegativeButton(R.string.lbl_order_skip) { _, _ -> onSkipped() }
            .show()
    }
}
