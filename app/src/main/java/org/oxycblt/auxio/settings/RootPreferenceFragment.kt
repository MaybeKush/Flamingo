/*
 * Copyright (c) 2021 Auxio Project
 * RootPreferenceFragment.kt is part of Auxio.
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

import android.os.Bundle
import android.view.View
import androidx.annotation.StringRes
import androidx.fragment.app.activityViewModels
import androidx.navigation.NavController
import androidx.navigation.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.scrobble.ScrobbleDialog
import org.oxycblt.auxio.playback.scrobble.ScrobbleService
import org.oxycblt.auxio.playback.scrobble.Scrobbler
import org.oxycblt.auxio.settings.ui.WrappedDialogPreference
import org.oxycblt.auxio.ui.AuxioToolbar
import org.oxycblt.auxio.ui.retro.pixelFadeThrough
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.showToast
import timber.log.Timber as L

/**
 * The [PreferenceFragmentCompat] that displays the root settings list.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class RootPreferenceFragment : BasePreferenceFragment(R.xml.preferences_root) {
    private val musicModel: MusicViewModel by activityViewModels()
    @Inject lateinit var bulkTasks: BulkTasks
    @Inject lateinit var scrobbler: Scrobbler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enterTransition = pixelFadeThrough(requireContext())
        returnTransition = pixelFadeThrough(requireContext())
        exitTransition = pixelFadeThrough(requireContext())
        reenterTransition =
            MaterialSharedAxis(MaterialSharedAxis.X, false).pixelSteps(requireContext())
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // It's a tab, nothing to go back to
        view.findViewById<AuxioToolbar>(R.id.preferences_toolbar).hideNavigation()
        childFragmentManager.setFragmentResultListener(
            ScrobbleDialog.CHANGED,
            viewLifecycleOwner,
        ) { _, _ ->
            showAccounts()
        }
        showAccounts()
        collectImmediately(bulkTasks.lyrics) {
            showProgress(
                R.string.set_key_bulk_lyrics,
                R.string.set_key_bulk_lyrics_cancel,
                R.string.set_bulk_lyrics_desc,
                it,
            )
        }
        collectImmediately(bulkTasks.waveforms) {
            showProgress(
                R.string.set_key_bulk_waveforms,
                R.string.set_key_bulk_waveforms_cancel,
                R.string.set_bulk_waveforms_desc,
                it,
            )
        }
    }

    override fun onOpenDialogPreference(preference: WrappedDialogPreference) {
        when (preference.key) {
            getString(R.string.set_key_music_dirs) -> openOuter(R.id.music_locations_dialog)
        }
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        // Hook generic preferences to their specified preferences
        // TODO: These seem like good things to put into a side navigation view, if I choose to
        //  do one.
        when (preference.key) {
            getString(R.string.set_key_ui) -> openOuter(R.id.ui_preferences_fragment)
            getString(R.string.set_key_personalize) ->
                openOuter(R.id.personalize_preferences_fragment)
            getString(R.string.set_key_music) -> openOuter(R.id.music_preferences_fragment)
            getString(R.string.set_key_audio) -> openOuter(R.id.audio_preferences_fragment)
            getString(R.string.set_key_scrobble_lastfm) -> openScrobble(ScrobbleService.LASTFM)
            getString(R.string.set_key_scrobble_librefm) -> openScrobble(ScrobbleService.LIBREFM)
            getString(R.string.set_key_scrobble_listenbrainz) ->
                openScrobble(ScrobbleService.LISTENBRAINZ)
            getString(R.string.set_key_reindex) -> musicModel.refresh()
            getString(R.string.set_key_rescan) -> musicModel.rescan()
            getString(R.string.set_key_normalize) ->
                NormalizeDialog().show(childFragmentManager, null)
            getString(R.string.set_key_error_log) ->
                ErrorLogDialog().show(childFragmentManager, null)
            getString(R.string.set_key_bulk_lyrics) -> startBulk(bulkTasks.findLyrics())
            getString(R.string.set_key_bulk_lyrics_cancel) -> bulkTasks.cancelLyrics()
            getString(R.string.set_key_bulk_waveforms) -> startBulk(bulkTasks.makeWaveforms())
            getString(R.string.set_key_bulk_waveforms_cancel) -> bulkTasks.cancelWaveforms()
            else -> return super.onPreferenceTreeClick(preference)
        }

        return true
    }

    private fun openScrobble(service: ScrobbleService) {
        ScrobbleDialog.of(service).show(childFragmentManager, "scrobble")
    }

    private fun showAccounts() {
        val keys =
            mapOf(
                ScrobbleService.LASTFM to R.string.set_key_scrobble_lastfm,
                ScrobbleService.LIBREFM to R.string.set_key_scrobble_librefm,
                ScrobbleService.LISTENBRAINZ to R.string.set_key_scrobble_listenbrainz,
            )
        for ((service, key) in keys) {
            val user: String? = scrobbler.user(service)
            findPreference<Preference>(getString(key))?.summary =
                when {
                    user == null -> getString(R.string.set_scrobble_off)
                    scrobbler.needsLogin(service) -> getString(R.string.set_scrobble_expired)
                    else -> getString(R.string.fmt_scrobble_user, user)
                }
        }
    }

    private fun startBulk(started: Boolean) {
        if (!started) requireContext().showToast(R.string.lng_bulk_not_ready)
    }

    private fun showProgress(
        @StringRes key: Int,
        @StringRes cancelKey: Int,
        @StringRes idleRes: Int,
        progress: BulkTasks.Progress?,
    ) {
        findPreference<Preference>(getString(cancelKey))?.isVisible =
            progress?.state == BulkTasks.State.RUNNING
        val row: Preference = findPreference(getString(key)) ?: return
        if (progress == null) {
            row.summary = getString(idleRes)
            return
        }
        val res: Int =
            when (progress.state) {
                BulkTasks.State.RUNNING -> R.string.fmt_bulk_running
                BulkTasks.State.DONE -> R.string.fmt_bulk_done
                BulkTasks.State.CANCELLED -> R.string.fmt_bulk_cancelled
                BulkTasks.State.UNREACHABLE -> R.string.fmt_bulk_unreachable
            }
        row.summary =
            if (progress.state == BulkTasks.State.DONE) getString(res, progress.made)
            else getString(res, progress.done, progress.total, progress.made)
    }

    // These cover the whole app, so they open from the activity's nav rather than the tab's
    private fun openOuter(destination: Int) {
        val nav: NavController = requireActivity().findNavController(R.id.nav_host)
        if (nav.currentDestination?.id != R.id.main_fragment) return
        L.d("Opening settings screen")
        nav.navigate(destination)
    }
}
