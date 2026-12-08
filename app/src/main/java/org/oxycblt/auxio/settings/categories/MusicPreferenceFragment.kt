/*
 * Copyright (c) 2023 Auxio Project
 * MusicPreferenceFragment.kt is part of Auxio.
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
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import coil3.ImageLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.migrate.BackupManager
import org.oxycblt.auxio.migrate.DataFolder
import org.oxycblt.auxio.migrate.PowerampImporter
import org.oxycblt.auxio.migrate.TaskRunner
import org.oxycblt.auxio.migrate.TaskState
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.settings.BasePreferenceFragment
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.openAllFilesAccess
import org.oxycblt.auxio.util.showToast
import timber.log.Timber as L

/**
 * "Content" settings.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class MusicPreferenceFragment : BasePreferenceFragment(R.xml.preferences_music) {
    private val musicModel: MusicViewModel by viewModels()
    @Inject lateinit var imageLoader: ImageLoader
    @Inject lateinit var tasks: TaskRunner
    @Inject lateinit var powerampImporter: PowerampImporter
    @Inject lateinit var backupManager: BackupManager
    @Inject lateinit var dataFolder: DataFolder
    private var __progressDialog: AlertDialog? = null
    private var __finishedDialog: AlertDialog? = null

    private val pickPlaylists =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) powerampImporter.importPlaylists(uris)
        }
    private val pickCovers =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(powerampImporter::importCovers)
        }
    private val createBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri
            ->
            uri?.let(backupManager::export)
        }
    private val pickBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(backupManager::restore)
        }

    // Access gets granted over in system settings, so check again on the way back
    override fun onResume() {
        super.onResume()
        findPreference<Preference>(getString(R.string.set_key_data_folder))?.apply {
            isVisible = dataFolder.supported
            setSummary(
                if (dataFolder.allowed) R.string.set_data_folder_on
                else R.string.set_data_folder_off,
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                tasks.state.collect(::showTaskState)
            }
        }
    }

    override fun onDestroyView() {
        __progressDialog?.dismiss()
        __progressDialog = null
        __finishedDialog?.dismiss()
        __finishedDialog = null
        super.onDestroyView()
    }

    private fun showTaskState(state: TaskState) {
        when (state) {
            is TaskState.Idle -> {
                __progressDialog?.dismiss()
                __progressDialog = null
            }
            is TaskState.Running -> {
                val message =
                    when {
                        state.total > 0 -> "${state.done} / ${state.total}"
                        state.done > 0 -> "${state.done} done"
                        else -> "Working, this can take a few minutes"
                    }
                val dialog =
                    __progressDialog
                        ?: MaterialAlertDialogBuilder(requireContext())
                            .setTitle(state.label)
                            .setCancelable(false)
                            .create()
                            .also { __progressDialog = it }
                dialog.setMessage(message)
                if (!dialog.isShowing) dialog.show()
            }
            is TaskState.Finished -> {
                __progressDialog?.dismiss()
                __progressDialog = null
                if (__finishedDialog?.isShowing == true) return
                __finishedDialog =
                    MaterialAlertDialogBuilder(requireContext())
                        .setMessage(state.message)
                        .setPositiveButton(android.R.string.ok, null)
                        .setOnDismissListener { tasks.dismiss() }
                        .show()
            }
        }
    }

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        if (preference.key == getString(R.string.set_key_separators)) {
            L.d("Navigating to separator dialog")
            findNavController().navigateSafe(MusicPreferenceFragmentDirections.separatorsSettings())
        }
    }

    override fun onSetupPreference(preference: Preference) {
        when (preference.key) {
            getString(R.string.set_key_import_playlists) ->
                preference.setOnPreferenceClickListener {
                    pickPlaylists.launch(arrayOf("*/*"))
                    true
                }
            getString(R.string.set_key_import_covers) ->
                preference.setOnPreferenceClickListener {
                    pickCovers.launch(arrayOf("*/*"))
                    true
                }
            getString(R.string.set_key_data_folder) ->
                preference.setOnPreferenceClickListener {
                    if (dataFolder.allowed) {
                        val app = requireContext().applicationContext
                        app.showToast(R.string.lng_data_folder_syncing)
                        dataFolder.sync { success ->
                            app.showToast(
                                if (success) R.string.lng_data_folder_synced
                                else R.string.lng_data_folder_sync_failed,
                            )
                        }
                    } else {
                        requireContext().openAllFilesAccess()
                    }
                    true
                }
            getString(R.string.set_key_backup_create) ->
                preference.setOnPreferenceClickListener {
                    createBackup.launch("flamingo-backup.zip")
                    true
                }
            getString(R.string.set_key_backup_restore) ->
                preference.setOnPreferenceClickListener {
                    pickBackup.launch(arrayOf("*/*"))
                    true
                }
        }
        if (preference.key == getString(R.string.set_key_cover_mode)) {
            L.d("Configuring cover mode setting")
            preference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, _ ->
                L.d("Cover mode changed, reloading music")
                musicModel.refresh()
                true
            }
        }
        if (preference.key == getString(R.string.set_key_square_covers)) {
            L.d("Configuring square cover setting")
            preference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, _ ->
                L.d("Cover mode changed, resetting image memory cache")
                imageLoader.memoryCache?.clear()
                true
            }
        }
        if (preference.key == getString(R.string.set_key_with_hidden)) {
            L.d("Configuring ignore hidden files setting")
            preference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, _ ->
                L.d("Ignore hidden files setting changed, reloading music")
                musicModel.refresh()
                true
            }
        }
    }
}
