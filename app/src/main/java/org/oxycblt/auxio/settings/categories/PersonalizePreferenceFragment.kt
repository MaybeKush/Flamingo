/*
 * Copyright (c) 2023 Auxio Project
 * PersonalizePreferenceFragment.kt is part of Auxio.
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

import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.oxycblt.auxio.R
import org.oxycblt.auxio.home.HomeCategory
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.settings.BasePreferenceFragment
import org.oxycblt.auxio.settings.ui.LayoutEditor
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.util.navigateSafe
import timber.log.Timber as L

/**
 * Personalization settings interface.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class PersonalizePreferenceFragment : BasePreferenceFragment(R.xml.preferences_personalize) {
    private val homeModel: HomeViewModel by activityViewModels()

    override fun onSetupPreference(preference: Preference) {
        if (preference.key == getString(R.string.set_key_home_button))
            preference.summary = homeLabel(homeModel.homeCategory, homeModel.homeFolder)
    }

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        if (preference.key == getString(R.string.set_key_home_button)) pickHome(preference)
        if (preference.key == getString(R.string.set_key_home_tabs)) {
            L.d("Navigating to home tab dialog")
            findNavController().navigateSafe(PersonalizePreferenceFragmentDirections.tabSettings())
        }
        if (preference.key == getString(R.string.set_key_layout))
            LayoutEditor(requireContext()).show()
    }

    // Playlists has its own tab, so it isn't offered. Single folders go at the end
    private fun pickHome(preference: Preference) {
        val choices: List<Pair<HomeCategory?, String?>> =
            listOf<Pair<HomeCategory?, String?>>(null to null) +
                (HomeCategory.entries - HomeCategory.PLAYLISTS).map { it to null } +
                homeModel.folders.value.map { HomeCategory.FOLDERS to it.key }
        val labels: Array<String> = choices.map { homeLabel(it.first, it.second) }.toTypedArray()
        val current: Pair<HomeCategory?, String?> =
            homeModel.homeCategory to
                homeModel.homeFolder.takeIf { homeModel.homeCategory == HomeCategory.FOLDERS }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.set_home_button)
            .setSingleChoiceItems(labels, choices.indexOf(current)) { dialog, which ->
                val (category, folder) = choices[which]
                homeModel.setHome(category, folder)
                preference.summary = labels[which]
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun homeLabel(category: HomeCategory?, folder: String?): String =
        when {
            category == null -> getString(R.string.lbl_main_menu)
            category == HomeCategory.FOLDERS && folder != null ->
                getString(R.string.fmt_home_folder, folder.substringAfter('/'))
            else -> getString(category.titleRes)
        }
}
