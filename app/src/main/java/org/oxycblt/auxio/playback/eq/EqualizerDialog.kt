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
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.ui.squircle

/** The equalizer: curve, presets, tone knobs and what each output remembers. */
@AndroidEntryPoint
class EqualizerDialog : DialogFragment() {
    @Inject lateinit var settings: EqualizerSettings

    private lateinit var __enabled: MaterialSwitch
    private lateinit var __separate: MaterialSwitch
    private lateinit var __output: TextView
    private lateinit var __controls: LinearLayout
    private lateinit var __chips: ChipGroup
    private lateinit var __graph: EqGraphView
    private lateinit var __add: MaterialButton
    private lateinit var __remove: MaterialButton
    private lateinit var __multiplier: AppCompatEditText
    private lateinit var __bass: EqKnobView
    private lateinit var __treble: EqKnobView
    private lateinit var __balance: Slider
    private lateinit var __width: Slider
    private lateinit var __mono: MaterialSwitch
    private lateinit var __limiter: MaterialSwitch
    // Filling the controls in must not count as the user changing them
    private var __binding = false

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context: Context = requireContext()
        val root: LinearLayout = column(context).apply { setPadding(dp(20), dp(4), dp(20), 0) }

        __enabled =
            switch(root, R.string.lbl_equalizer) { settings.update { p -> p.copy(enabled = it) } }
        __output = TextView(context).apply { alpha = 0.7f }
        root.addView(__output)
        __separate =
            switch(root, R.string.lbl_eq_separate) {
                settings.setSeparate(it)
                bind()
            }

        __controls = column(context)
        root.addView(__controls)

        __chips = ChipGroup(context).apply { isSingleLine = true }
        __controls.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(__chips)
            },
        )

        __graph = EqGraphView(context)
        __graph.onChanged = { nodes ->
            settings.update { it.copy(nodes = nodes, preset = null) }
            __chips.clearCheck()
            syncButtons()
        }
        __graph.onSelected = ::syncButtons
        __controls.addView(__graph, MATCH, WRAP)

        val points: LinearLayout = row(context)
        __remove = button(points, "−") { __graph.removeSelected() }
        __add = button(points, "+") { __graph.addInGap() }
        __controls.addView(points)

        val amplitude: LinearLayout = row(context)
        amplitude.addView(TextView(context).apply { setText(R.string.lbl_eq_multiplier) })
        __multiplier =
            AppCompatEditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                gravity = Gravity.CENTER
                setSelectAllOnFocus(true)
                doAfterTextChanged { text ->
                    if (__binding) return@doAfterTextChanged
                    val value: Float =
                        text?.toString()?.replace(',', '.')?.toFloatOrNull()
                            ?: return@doAfterTextChanged
                    settings.update { it.copy(multiplier = value.coerceIn(0f, 4f), preset = null) }
                    __chips.clearCheck()
                }
            }
        amplitude.addView(__multiplier, dp(96), WRAP)
        __controls.addView(amplitude)

        val knobs: LinearLayout = row(context)
        __bass = knob(knobs, R.string.lbl_eq_bass) { p, db -> p.copy(bassDb = db) }
        __treble = knob(knobs, R.string.lbl_eq_treble) { p, db -> p.copy(trebleDb = db) }
        __controls.addView(knobs)

        __balance =
            slider(__controls, R.string.lbl_eq_balance, -100f, 100f) { p, value ->
                p.copy(balance = value / 100)
            }
        __width =
            slider(__controls, R.string.lbl_eq_width, 0f, 200f) { p, value ->
                p.copy(width = value / 100)
            }
        __mono =
            switch(__controls, R.string.lbl_eq_mono) { settings.update { p -> p.copy(mono = it) } }
        __limiter =
            switch(__controls, R.string.lbl_eq_limiter) {
                settings.update { p -> p.copy(limiter = it) }
            }

        bind()

        return SfxDialogBuilder(context)
            .setView(ScrollView(context).apply { addView(root) })
            .setPositiveButton(R.string.lbl_ok, null)
            .setNeutralButton(R.string.lbl_reset, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(MATCH, WRAP)
        // Set here so pressing it doesn't close the dialog
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            settings.update { EqProfile(enabled = it.enabled, limiter = it.limiter) }
            bind()
        }
        settings.onDeviceChanged = ::bind
        settings.refreshDevice()
        bind()
    }

    override fun onStop() {
        super.onStop()
        settings.onDeviceChanged = null
    }

    private fun bind() {
        __binding = true
        val profile: EqProfile = settings.active
        __enabled.isChecked = profile.enabled
        __output.text = getString(R.string.fmt_eq_output, settings.device.label)
        __separate.isChecked = settings.separate
        __controls.alpha = if (profile.enabled) 1f else 0.4f
        showPresets()
        __graph.nodes = profile.nodes
        __multiplier.setText(String.format(Locale.US, "%.2f", profile.multiplier))
        __bass.db = profile.bassDb
        __treble.db = profile.trebleDb
        // Sliders only take exact steps
        __balance.value = ((profile.balance * 20).roundToInt() * 5f).coerceIn(-100f, 100f)
        __width.value = ((profile.width * 20).roundToInt() * 5f).coerceIn(0f, 200f)
        __mono.isChecked = profile.mono
        __limiter.isChecked = profile.limiter
        syncButtons()
        __binding = false
    }

    private fun syncButtons() {
        __add.isEnabled = __graph.canAdd
        __remove.isEnabled = __graph.canRemove
    }

    private fun showPresets() {
        val context: Context = requireContext()
        __chips.removeAllViews()
        for (name in settings.presetNames) {
            val chip =
                Chip(context).apply {
                    text = name
                    isCheckable = true
                    isChecked = name == settings.active.preset
                    setOnClickListener {
                        settings.applyPreset(name)
                        bind()
                    }
                    if (!settings.isBuiltIn(name))
                        setOnLongClickListener {
                            askDelete(name)
                            true
                        }
                }
            __chips.addView(chip)
        }
        __chips.addView(
            Chip(context).apply {
                setText(R.string.lbl_eq_save_preset)
                setOnClickListener { askName() }
            },
        )
    }

    private fun askName() {
        val context: Context = requireContext()
        val input = AppCompatEditText(context).apply { setHint(R.string.lbl_eq_preset_name) }
        val holder: LinearLayout = column(context).apply { setPadding(dp(24), dp(8), dp(24), 0) }
        holder.addView(input, MATCH, WRAP)
        SfxDialogBuilder(context)
            .setTitle(R.string.lbl_eq_save_preset)
            .setView(holder)
            .setPositiveButton(R.string.lbl_save) { _, _ ->
                var name: String = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                // Built in ones can't be replaced
                if (settings.isBuiltIn(name)) name = "$name 2"
                settings.savePreset(name)
                bind()
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun askDelete(name: String) {
        SfxDialogBuilder(requireContext())
            .setMessage(getString(R.string.fmt_eq_delete_preset, name))
            .setPositiveButton(R.string.lbl_delete) { _, _ ->
                settings.deletePreset(name)
                bind()
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun switch(
        parent: LinearLayout,
        label: Int,
        change: (Boolean) -> Unit,
    ): MaterialSwitch {
        val view =
            MaterialSwitch(parent.context).apply {
                setText(label)
                setOnCheckedChangeListener { _, checked ->
                    if (__binding) return@setOnCheckedChangeListener
                    change(checked)
                    __controls.alpha = if (settings.active.enabled) 1f else 0.4f
                }
            }
        parent.addView(view, MATCH, WRAP)
        return view
    }

    private fun button(parent: LinearLayout, label: String, click: () -> Unit): MaterialButton {
        val view =
            MaterialButton(parent.context).apply {
                squircle()
                text = label
                textSize = 18f
                setOnClickListener { click() }
            }
        parent.addView(view, LinearLayout.LayoutParams(dp(72), WRAP).apply { marginEnd = dp(8) })
        return view
    }

    private fun knob(
        parent: LinearLayout,
        label: Int,
        change: (EqProfile, Float) -> EqProfile,
    ): EqKnobView {
        val view = EqKnobView(parent.context, getString(label))
        view.onTurned = { db ->
            settings.update { change(it, db).copy(preset = null) }
            __chips.clearCheck()
        }
        parent.addView(view, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(24) })
        return view
    }

    private fun slider(
        parent: LinearLayout,
        label: Int,
        from: Float,
        to: Float,
        change: (EqProfile, Float) -> EqProfile,
    ): Slider {
        parent.addView(TextView(parent.context).apply { setText(label) })
        val view =
            Slider(parent.context).apply {
                valueFrom = from
                valueTo = to
                stepSize = 5f
                addOnChangeListener { _, value, fromUser ->
                    if (fromUser) settings.update { change(it, value) }
                }
            }
        parent.addView(view, MATCH, WRAP)
        return view
    }

    private fun column(context: Context) =
        LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun row(context: Context) = LinearLayout(context).apply { gravity = Gravity.CENTER }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
