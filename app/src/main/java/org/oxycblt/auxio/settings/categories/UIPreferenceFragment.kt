/*
 * Copyright (c) 2023 Auxio Project
 * UIPreferenceFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.settings.categories

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.roundToInt
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.ImageSettings
import org.oxycblt.auxio.image.PIXEL_GRIDS
import org.oxycblt.auxio.settings.BasePreferenceFragment
import org.oxycblt.auxio.settings.ui.DeadSpacePreview
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.util.navigateSafe

/**
 * Display preferences.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class UIPreferenceFragment : BasePreferenceFragment(R.xml.preferences_ui) {
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var imageSettings: ImageSettings

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        if (preference.key == getString(R.string.set_key_accent)) {
            findNavController().navigateSafe(UIPreferenceFragmentDirections.accentSettings())
        } else if (preference.key == getString(R.string.set_key_edge_dead_space)) {
            showDeadSpaceDialog(preference)
        } else if (preference.key == getString(R.string.set_key_pixel_covers)) {
            showPixelCoversDialog(preference)
        } else if (preference.key == getString(R.string.set_key_sfx_strength)) {
            showSfxStrengthDialog(preference)
        }
    }

    private fun describeSfxStrength(strength: Float): String =
        if (strength <= 0f) getString(R.string.lbl_dead_space_off)
        else getString(R.string.fmt_sfx_strength, strength)

    private fun showSfxStrengthDialog(preference: Preference) {
        val context = requireContext()
        val pad: Int = (20 * resources.displayMetrics.density).toInt()
        val value =
            TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 18f
                text = describeSfxStrength(uiSettings.sfxStrength)
            }
        val slider =
            Slider(context).apply {
                valueFrom = 0f
                valueTo = 2f
                stepSize = 0.1f
                // Slider throws on a value off its steps
                this.value = (uiSettings.sfxStrength * 10).roundToInt().coerceIn(0, 20) / 10f
                setLabelFormatter { describeSfxStrength(it) }
                addOnChangeListener { _, v, _ -> value.text = describeSfxStrength(v) }
            }
        val hint =
            TextView(context).apply {
                setText(R.string.set_sfx_strength_desc)
                textSize = 13f
            }

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        content.setPadding(pad, pad / 2, pad, 0)
        content.addView(value)
        content.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        content.addView(hint)

        SfxDialogBuilder(context)
            .setTitle(R.string.set_sfx_strength)
            .setView(content)
            .setPositiveButton(R.string.lbl_save) { _, _ ->
                uiSettings.sfxStrength = slider.value
                preference.summary = describeSfxStrength(slider.value)
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun describePixelCovers(grid: Int): String =
        if (grid <= 0) getString(R.string.lbl_dead_space_off)
        else getString(R.string.fmt_pixel_covers, grid)

    private fun showPixelCoversDialog(preference: Preference) {
        val context = requireContext()
        val pad: Int = (20 * resources.displayMetrics.density).toInt()
        val value =
            TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 18f
                text = describePixelCovers(imageSettings.pixelCovers)
            }
        val slider =
            Slider(context).apply {
                valueFrom = 0f
                valueTo = (PIXEL_GRIDS.size - 1).toFloat()
                stepSize = 1f
                this.value =
                    PIXEL_GRIDS.indexOf(imageSettings.pixelCovers).coerceAtLeast(0).toFloat()
                setLabelFormatter { describePixelCovers(PIXEL_GRIDS[it.toInt()]) }
                addOnChangeListener { _, v, _ ->
                    value.text = describePixelCovers(PIXEL_GRIDS[v.toInt()])
                }
            }
        val hint =
            TextView(context).apply {
                setText(R.string.set_pixel_covers_desc)
                textSize = 13f
            }

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        content.setPadding(pad, pad / 2, pad, 0)
        content.addView(value)
        content.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        content.addView(hint)

        SfxDialogBuilder(context)
            .setTitle(R.string.set_pixel_covers)
            .setView(content)
            .setPositiveButton(R.string.lbl_save) { _, _ ->
                val picked: Int = PIXEL_GRIDS[slider.value.toInt()]
                if (picked == imageSettings.pixelCovers) return@setPositiveButton
                imageSettings.pixelCovers = picked
                preference.summary = describePixelCovers(picked)
                // Covers on screen were loaded the old way
                requireActivity().recreate()
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    private fun describeDeadSpace(dp: Int): String =
        if (dp <= 0) getString(R.string.lbl_dead_space_off)
        else getString(R.string.fmt_dead_space_dp, dp)

    private fun showDeadSpaceDialog(preference: Preference) {
        val context = requireContext()
        val density: Float = resources.displayMetrics.density
        val pad: Int = (20 * density).toInt()

        val preview = DeadSpacePreview(context)
        preview.deadSpaceDp = uiSettings.edgeDeadSpaceDp
        val value =
            TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 18f
                text = describeDeadSpace(uiSettings.edgeDeadSpaceDp)
            }
        val slider =
            Slider(context).apply {
                valueFrom = 0f
                valueTo = 48f
                stepSize = 2f
                this.value = uiSettings.edgeDeadSpaceDp.toFloat()
                addOnChangeListener { _, v, _ ->
                    preview.deadSpaceDp = v.toInt()
                    value.text = describeDeadSpace(v.toInt())
                }
            }
        val hint =
            TextView(context).apply {
                setText(R.string.set_edge_dead_space_desc)
                textSize = 13f
            }

        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        content.setPadding(pad, pad / 2, pad, 0)
        content.addView(preview)
        content.addView(value)
        content.addView(
            slider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        content.addView(hint)
        val scroll = android.widget.ScrollView(context)
        scroll.addView(content)

        SfxDialogBuilder(context)
            .setTitle(R.string.set_edge_dead_space)
            .setView(scroll)
            .setPositiveButton(R.string.lbl_save) { _, _ ->
                uiSettings.edgeDeadSpaceDp = slider.value.toInt()
                preference.summary = describeDeadSpace(uiSettings.edgeDeadSpaceDp)
            }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    override fun onSetupPreference(preference: Preference) {
        when (preference.key) {
            getString(R.string.set_key_accent) ->
                preference.summary = getString(uiSettings.accent.name)
            getString(R.string.set_key_edge_dead_space) ->
                preference.summary = describeDeadSpace(uiSettings.edgeDeadSpaceDp)
            getString(R.string.set_key_pixel_covers) ->
                preference.summary = describePixelCovers(imageSettings.pixelCovers)
            getString(R.string.set_key_sfx_strength) ->
                preference.summary = describeSfxStrength(uiSettings.sfxStrength)
            getString(R.string.set_key_style) -> {
                preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, _ ->
                        // The value isn't saved yet while this runs
                        val activity = requireActivity()
                        activity.window.decorView.post { activity.recreate() }
                        true
                    }
            }
            getString(R.string.set_key_acrylic_follow) -> preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, _ ->
                        val activity = requireActivity()
                        activity.window.decorView.post { activity.recreate() }
                        true
                    }
            getString(R.string.set_key_full_cover) -> {
                // Retro always frames the cover
                preference.isVisible =
                    uiSettings.style != resources.getInteger(R.integer.style_retro)
                preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, _ ->
                        requireActivity().recreate()
                        true
                    }
            }
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        // Picking another theme recreates the page, so this is enough
        findPreference<PreferenceCategory>(getString(R.string.set_key_retro_header))?.isVisible =
            uiSettings.style == resources.getInteger(R.integer.style_retro)
        findPreference<PreferenceCategory>(getString(R.string.set_key_acrylic_header))?.isVisible =
            uiSettings.style == resources.getInteger(R.integer.style_acrylic)
    }
}
