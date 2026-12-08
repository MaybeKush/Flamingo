/*
 * Copyright (c) 2026 Auxio Project
 * SleepTimerDialog.kt is part of Auxio.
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

import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.playback.ui.SleepWheelView

/** Dial up how long until playback pauses. */
@AndroidEntryPoint
class SleepTimerDialog : DialogFragment() {
    @Inject lateinit var sleepTimer: SleepTimer

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context: Context = requireContext()
        val dp: Float = resources.displayMetrics.density
        val prefs: SharedPreferences =
            context.getSharedPreferences("sleep_timer", Context.MODE_PRIVATE)
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad: Int = (24 * dp).toInt()
                setPadding(pad, pad, pad, 0)
            }

        val title =
            TextView(context).apply {
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((14 * dp).toInt(), 0, 0, 0)
            }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_timer_24)
                alpha = 0.6f
            },
            (30 * dp).toInt(),
            (30 * dp).toInt(),
        )
        header.addView(title)
        root.addView(header)

        val amount =
            TextView(context).apply {
                textSize = 20f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, (12 * dp).toInt(), 0, 0)
            }
        root.addView(amount)

        val wheel = SleepWheelView(context)
        wheel.onTurned = { amount.text = getString(R.string.fmt_sleep_minutes, it) }
        val left: Long? = sleepTimer.remainingMs.value
        wheel.minutes =
            if (left != null && left > 0) ((left + 59_999) / 60_000).toInt()
            else prefs.getInt("minutes", 30)
        amount.text = getString(R.string.fmt_sleep_minutes, wheel.minutes)
        root.addView(
            wheel,
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )

        val finishSong =
            MaterialCheckBox(context).apply {
                setText(R.string.lbl_sleep_finish_song)
                isChecked = prefs.getBoolean("finish_song", true)
            }
        root.addView(finishSong)

        lifecycleScope.launch {
            sleepTimer.remainingMs.collect { title.text = describe(it) }
        }

        return MaterialAlertDialogBuilder(context)
            .setView(root)
            .setPositiveButton(R.string.lbl_ok) { _, _ ->
                prefs
                    .edit()
                    .putInt("minutes", wheel.minutes)
                    .putBoolean("finish_song", finishSong.isChecked)
                    .apply()
                if (wheel.minutes == 0) sleepTimer.cancel()
                else sleepTimer.start(wheel.minutes, finishSong.isChecked)
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .setNeutralButton(R.string.lbl_sleep_disable) { _, _ -> sleepTimer.cancel() }
            .create()
    }

    override fun onStart() {
        super.onStart()
        val ok: MaterialButton =
            (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE) as? MaterialButton
                ?: return
        val accent: Int = MaterialColors.getColor(ok, androidx.appcompat.R.attr.colorPrimary)
        ok.setBackgroundColor(ColorUtils.setAlphaComponent(accent, 0x55))
    }

    private fun describe(left: Long?): String =
        when {
            left == null -> getString(R.string.lbl_sleep_off)
            left == 0L -> getString(R.string.lbl_sleep_finishing)
            else -> getString(R.string.fmt_sleep_running, (left + 59_999) / 60_000)
        }
}
