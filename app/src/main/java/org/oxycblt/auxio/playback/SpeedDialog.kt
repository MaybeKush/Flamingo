/*
 * Copyright (c) 2026 Auxio Project
 * SpeedDialog.kt is part of Auxio.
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
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.playback.ui.SpeedWheelView
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.ui.squircle

/** Dial the playback speed, applied as it turns. */
@AndroidEntryPoint
class SpeedDialog : DialogFragment() {
    @Inject lateinit var playbackSettings: PlaybackSettings

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context: Context = requireContext()
        val dp: Float = resources.displayMetrics.density
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val pad: Int = (24 * dp).toInt()
                setPadding(pad, pad, pad, 0)
            }

        val amount =
            TextView(context).apply {
                textSize = 20f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (8 * dp).toInt())
            }
        root.addView(amount)

        val wheel = SpeedWheelView(context)
        fun show() {
            amount.text = getString(R.string.fmt_speed, playbackSettings.speed)
        }
        wheel.ticks = playbackSettings.speedTicks
        wheel.onTurned = {
            playbackSettings.speedTicks = it
            show()
        }
        show()
        root.addView(
            wheel,
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )

        val reset =
            MaterialButton(context).apply {
                squircle()
                setText(R.string.lbl_speed_reset)
                setOnClickListener {
                    wheel.ticks = SPEED_TICKS_NORMAL
                    playbackSettings.speedTicks = SPEED_TICKS_NORMAL
                    show()
                }
            }
        root.addView(
            reset,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )

        return SfxDialogBuilder(context)
            .setTitle(R.string.lbl_speed)
            .setView(root)
            .setPositiveButton(R.string.lbl_ok, null)
            .create()
    }
}
