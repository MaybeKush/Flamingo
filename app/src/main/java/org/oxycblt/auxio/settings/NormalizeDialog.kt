/*
 * Copyright (c) 2026 Auxio Project
 * NormalizeDialog.kt is part of Auxio.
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
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.normalize.LoudnessRepository
import org.oxycblt.auxio.playback.replaygain.ReplayGainMode
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Song

/** The two normalizer jobs, each can be paused and picked back up. */
@AndroidEntryPoint
class NormalizeDialog : DialogFragment() {
    @Inject lateinit var bulkTasks: BulkTasks
    @Inject lateinit var loudnessRepository: LoudnessRepository
    @Inject lateinit var musicRepository: MusicRepository
    @Inject lateinit var playbackSettings: PlaybackSettings

    private class Section(val status: TextView, val button: MaterialButton)

    private lateinit var __measure: Section
    private lateinit var __write: Section

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context: Context = requireContext()
        val pad: Int = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(context)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(pad, pad / 3, pad, 0)
        __measure =
            addSection(content, R.string.lbl_normalize_all, R.string.lng_normalize_all) {
                toggleMeasure()
            }
        __write =
            addSection(content, R.string.lbl_normalize_write, R.string.lng_normalize_write) {
                toggleWrite()
            }
        lifecycleScope.launch {
            combine(bulkTasks.loudness, bulkTasks.writing, loudnessRepository.changes) { _, _, _ ->
                }
                .collect { refresh() }
        }
        val scroll = ScrollView(context)
        scroll.addView(content)
        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.set_normalize)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }

    private fun addSection(
        content: LinearLayout,
        @StringRes title: Int,
        @StringRes description: Int,
        onClick: () -> Unit,
    ): Section {
        val context: Context = requireContext()
        val gap: Int = (6 * resources.displayMetrics.density).toInt()
        val heading = TextView(context)
        heading.setText(title)
        heading.textSize = 16f
        heading.setTypeface(null, Typeface.BOLD)
        heading.setPadding(0, gap * 2, 0, 0)
        val info = TextView(context)
        info.setText(description)
        info.textSize = 13f
        info.alpha = 0.7f
        val status = TextView(context)
        status.textSize = 13f
        status.setPadding(0, gap, 0, 0)
        val button = MaterialButton(context)
        button.setOnClickListener { onClick() }
        content.addView(heading)
        content.addView(info)
        content.addView(status)
        content.addView(button)
        return Section(status, button)
    }

    private fun refresh() {
        val songs: Collection<Song> = musicRepository.library?.songs ?: emptyList()
        refreshMeasure(songs)
        refreshWrite(songs)
    }

    private fun refreshMeasure(songs: Collection<Song>) {
        val progress: BulkTasks.Progress? = bulkTasks.loudness.value
        val running: Boolean = progress?.state == BulkTasks.State.RUNNING
        val left: Int = songs.count(loudnessRepository::needsAnalysis)
        var status: String =
            if (running) getString(R.string.fmt_normalize_running, progress!!.done, progress.total)
            else getString(R.string.fmt_normalize_status, songs.size - left, songs.size)
        if (progress?.state == BulkTasks.State.DONE && progress.total > progress.made) {
            val failed: Int = progress.total - progress.made
            status += "\n" + getString(R.string.fmt_normalize_failed, failed)
        }
        __measure.status.text = status
        __measure.button.setText(
            when {
                running -> R.string.lbl_normalize_pause
                progress?.state == BulkTasks.State.CANCELLED ||
                    songs.any(loudnessRepository::isNormalized) -> R.string.lbl_normalize_continue
                else -> R.string.lbl_normalize_start
            },
        )
        __measure.button.isEnabled = running || left > 0
    }

    private fun refreshWrite(songs: Collection<Song>) {
        val progress: BulkTasks.Progress? = bulkTasks.writing.value
        val running: Boolean = progress?.state == BulkTasks.State.RUNNING
        val waiting: Int = songs.count(loudnessRepository::isNormalized)
        var status: String =
            if (running) getString(R.string.fmt_normalize_writing, progress!!.done, progress.total)
            else getString(R.string.fmt_normalize_waiting, waiting)
        if (progress?.state == BulkTasks.State.DONE && progress.total > progress.made) {
            val skipped: Int = progress.total - progress.made
            status += "\n" + getString(R.string.fmt_normalize_skipped, skipped)
        }
        __write.status.text = status
        __write.button.setText(
            when {
                running -> R.string.lbl_normalize_pause
                progress?.state == BulkTasks.State.CANCELLED -> R.string.lbl_normalize_continue
                else -> R.string.lbl_normalize_write_start
            },
        )
        __write.button.isEnabled = running || waiting > 0
    }

    private fun toggleMeasure() {
        if (bulkTasks.loudness.value?.state == BulkTasks.State.RUNNING) {
            bulkTasks.pauseNormalize()
            return
        }
        if (!bulkTasks.normalizeAll()) {
            requireContext().showToast(R.string.lng_bulk_not_ready)
        } else if (playbackSettings.replayGainMode == ReplayGainMode.OFF) {
            requireContext().showToast(R.string.lng_normalize_off)
        }
    }

    private fun toggleWrite() {
        when (bulkTasks.writing.value?.state) {
            BulkTasks.State.RUNNING -> bulkTasks.pauseWrite()
            // Already confirmed before pausing
            BulkTasks.State.CANCELLED -> startWrite()
            else -> confirmWrite()
        }
    }

    private fun confirmWrite() {
        val songs: Collection<Song> = musicRepository.library?.songs ?: return
        val waiting: Int = songs.count(loudnessRepository::isNormalized)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lbl_normalize_write)
            .setMessage(getString(R.string.fmt_normalize_warning, waiting))
            .setNegativeButton(R.string.lbl_cancel, null)
            .setPositiveButton(R.string.lbl_normalize_write_start) { _, _ -> startWrite() }
            .show()
    }

    private fun startWrite() {
        if (!bulkTasks.writeVolumes()) requireContext().showToast(R.string.lng_bulk_not_ready)
    }
}
