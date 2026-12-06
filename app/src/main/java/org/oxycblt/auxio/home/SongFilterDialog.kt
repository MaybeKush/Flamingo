/*
 * Copyright (c) 2026 Auxio Project
 * SongFilterDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import android.app.Dialog
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R

@AndroidEntryPoint
class SongFilterDialog : DialogFragment() {
    private val homeModel: HomeViewModel by activityViewModels()
    private val dayOptions = intArrayOf(0, 7, 30, 90, 365)

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val current = homeModel.songFilter
        val pad = (20 * resources.displayMetrics.density).toInt()
        val form = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        form.setPadding(pad, pad / 2, pad, 0)

        fun label(text: String) =
            TextView(context).apply {
                this.text = text
                textSize = 12f
                setPadding(0, pad / 2, 0, 0)
            }

        val ratingSpinner =
            Spinner(context).apply {
                adapter =
                    ArrayAdapter(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        listOf(getString(R.string.lbl_filter_any)) + (1..5).map { "★ $it+" },
                    )
                setSelection(current.minRating)
            }
        val daysSpinner =
            Spinner(context).apply {
                adapter =
                    ArrayAdapter(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        listOf(getString(R.string.lbl_filter_any)) +
                            dayOptions.drop(1).map { getString(R.string.fmt_filter_days, it) },
                    )
                setSelection(dayOptions.indexOf(current.addedWithinDays).coerceAtLeast(0))
            }
        val textEdit =
            EditText(context).apply {
                setText(current.text)
                inputType = InputType.TYPE_CLASS_TEXT
                setSingleLine()
            }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        form.addView(label(getString(R.string.lbl_filter_rating)))
        form.addView(
            ratingSpinner,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap),
        )
        form.addView(label(getString(R.string.lbl_filter_added)))
        form.addView(
            daysSpinner,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap),
        )
        form.addView(label(getString(R.string.lbl_filter_text)))
        form.addView(textEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap))

        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lbl_filter_songs)
            .setView(form)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.lbl_filter_clear) { _, _ ->
                homeModel.applySongFilter(SongFilter())
            }
            .setPositiveButton(R.string.lbl_filter_apply) { _, _ ->
                homeModel.applySongFilter(
                    SongFilter(
                        ratingSpinner.selectedItemPosition,
                        dayOptions[daysSpinner.selectedItemPosition],
                        textEdit.text.toString(),
                    ),
                )
            }
            .create()
    }
}
