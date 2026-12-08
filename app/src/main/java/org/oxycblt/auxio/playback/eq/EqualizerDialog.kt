/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.eq

import android.app.Dialog
import android.os.Bundle
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R

/** Our own equalizer: on/off, presets, preamp and five bands. */
@AndroidEntryPoint
class EqualizerDialog : DialogFragment() {
    @Inject lateinit var settings: EqualizerSettings

    private val sliders = mutableListOf<Slider>()
    private lateinit var chips: ChipGroup
    private lateinit var __controls: LinearLayout

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val dp = resources.displayMetrics.density
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (24 * dp).toInt()
                setPadding(pad, (8 * dp).toInt(), pad, 0)
            }

        root.addView(
            MaterialSwitch(context).apply {
                text = getString(R.string.lbl_equalizer)
                isChecked = settings.enabled
                setOnCheckedChangeListener { _, checked ->
                    settings.enabled = checked
                    dimControls()
                }
            },
        )
        __controls = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        root.addView(__controls)
        sliders.clear()

        chips = ChipGroup(context).apply { isSingleSelection = true }
        EqualizerSettings.PRESETS.keys.forEach { name ->
            chips.addView(
                Chip(context).apply {
                    text = name
                    isCheckable = true
                    isChecked = name == settings.presetName
                    setOnClickListener {
                        settings.applyPreset(name)
                        syncSliders()
                    }
                },
            )
        }
        __controls.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            },
        )

        addSlider(__controls, getString(R.string.lbl_preamp)) { v -> settings.setPreamp(v) }
        EqualizerSettings.BAND_HZ.forEachIndexed { i, hz ->
            val label = if (hz >= 1000) "${hz / 1000} kHz" else "${hz.toInt()} Hz"
            addSlider(__controls, label) { v -> settings.setBand(i, v) }
        }
        syncSliders()
        dimControls()

        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lbl_equalizer)
            .setView(root)
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_reset, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Set here so pressing it doesn't close the dialog
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            settings.applyPreset("Flat")
            settings.setPreamp(0f)
            syncSliders()
            (chips.getChildAt(0) as Chip).isChecked = true
        }
    }

    private fun dimControls() {
        __controls.alpha = if (settings.enabled) 1f else 0.4f
    }

    private fun addSlider(root: LinearLayout, label: String, onChange: (Float) -> Unit) {
        val context = requireContext()
        val row = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        row.addView(
            TextView(context).apply {
                text = label
                layoutParams =
                    LinearLayout.LayoutParams((72 * resources.displayMetrics.density).toInt(), -2)
            },
        )
        val slider =
            Slider(context).apply {
                valueFrom = -EqualizerSettings.MAX_DB
                valueTo = EqualizerSettings.MAX_DB
                stepSize = 0.5f
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addOnChangeListener { _, value, fromUser ->
                    if (!fromUser) return@addOnChangeListener
                    onChange(value)
                    if (settings.presetName == null) chips.clearCheck()
                }
            }
        sliders.add(slider)
        row.addView(slider)
        root.addView(row)
    }

    private fun syncSliders() {
        sliders[0].value = settings.preampDb
        for (i in 0 until EqualizerSettings.BAND_COUNT) sliders[i + 1].value = settings.gainsDb[i]
    }
}
