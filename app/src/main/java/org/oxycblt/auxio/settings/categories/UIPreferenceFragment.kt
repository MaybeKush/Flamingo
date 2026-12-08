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

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.settings.BasePreferenceFragment
import org.oxycblt.auxio.settings.ui.DeadSpacePreview
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.util.isNight
import org.oxycblt.auxio.util.navigateSafe
import timber.log.Timber as L

/**
 * Display preferences.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class UIPreferenceFragment : BasePreferenceFragment(R.xml.preferences_ui) {
    @Inject lateinit var uiSettings: UISettings

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        if (preference.key == getString(R.string.set_key_accent)) {
            L.d("Navigating to accent dialog")
            findNavController().navigateSafe(UIPreferenceFragmentDirections.accentSettings())
        } else if (preference.key == getString(R.string.set_key_edge_dead_space)) {
            showDeadSpaceDialog(preference)
        }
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

        MaterialAlertDialogBuilder(context)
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
            getString(R.string.set_key_theme) -> {
                L.d("Configuring theme setting")
                preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, value ->
                        L.d("Theme changed, recreating")
                        requireActivity().recreate()
                        true
                    }
            }
            getString(R.string.set_key_edge_dead_space) ->
                preference.summary = describeDeadSpace(uiSettings.edgeDeadSpaceDp)
            getString(R.string.set_key_accent) -> {
                L.d("Configuring accent setting")
                preference.summary = getString(uiSettings.accent.name)
            }
            getString(R.string.set_key_full_cover) -> {
                preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, _ ->
                        requireActivity().recreate()
                        true
                    }
            }
            getString(R.string.set_key_black_theme) -> {
                L.d("Configuring black theme setting")
                preference.onPreferenceChangeListener =
                    Preference.OnPreferenceChangeListener { _, _ ->
                        val activity = requireActivity()
                        if (activity.isNight) {
                            L.d("Black theme changed in night mode, recreating")
                            activity.recreate()
                        }

                        true
                    }
            }
        }
    }
}
