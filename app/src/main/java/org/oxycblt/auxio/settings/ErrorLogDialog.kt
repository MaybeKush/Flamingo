/*
 * Copyright (c) 2024 Auxio Project
 * ErrorLogDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.service.LibraryWatchJob
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.util.ErrorLog
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.auxio.util.showToast

/** Errors that popped up, newest on top. Copy to send it somewhere, clear to start over. */
class ErrorLogDialog : DialogFragment() {
    private var __text: TextView? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val pad: Int = (20 * resources.displayMetrics.density).toInt()
        val text = TextView(requireContext())
        text.typeface = Typeface.MONOSPACE
        text.textSize = 11f
        text.setTextIsSelectable(true)
        text.setPadding(pad, pad / 2, pad, 0)
        __text = text
        refresh()
        val scroll = ScrollView(requireContext())
        scroll.addView(text)
        return SfxDialogBuilder(requireContext())
            .setTitle(R.string.set_error_log)
            .setView(scroll)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_error_log_copy, null)
            .setNegativeButton(R.string.lbl_error_log_clear, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val dialog: AlertDialog = dialog as? AlertDialog ?: return
        // Those two keep the dialog open
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val clipboard = requireContext().getSystemServiceCompat(ClipboardManager::class)
            clipboard.setPrimaryClip(ClipData.newPlainText("errors", ErrorLog.read()))
            requireContext().showToast(R.string.lng_error_log_copied)
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            ErrorLog.clear()
            refresh()
        }
    }

    override fun onDestroyView() {
        __text = null
        super.onDestroyView()
    }

    private fun refresh() {
        val errors: String = ErrorLog.read().ifEmpty { getString(R.string.lng_error_log_empty) }
        __text?.text = LibraryWatchJob.status(requireContext()) + "\n\n" + errors
    }
}
