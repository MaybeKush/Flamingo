/*
 * Copyright (c) 2026 Auxio Project
 * LibraryWatchJob.kt is part of Auxio.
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
 
package org.oxycblt.auxio.music.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.preference.PreferenceManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicSettings
import timber.log.Timber as L

/**
 * Reloads the library when audio on the device changes, with no service or notification running.
 * The system watches MediaStore for us and starts this when something changes, even if the app is
 * closed.
 *
 * A job with content triggers only fires once, so each run sets up the next one first. Two ids take
 * turns, so setting up the next never cancels the one that is running.
 */
@AndroidEntryPoint
class LibraryWatchJob : JobService() {
    @Inject lateinit var musicRepository: MusicRepository
    @Inject lateinit var musicSettings: MusicSettings
    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var __running: Job? = null
    @Volatile private var __busy = false

    override fun onStartJob(params: JobParameters): Boolean {
        // Turned off since it was set up, let it end here
        if (!musicSettings.shouldBeObserving) return false
        val periodic: Boolean = params.jobId == ID_PERIODIC
        // Before the work, or a change that lands during it would go unseen. The periodic one
        // also puts the content watcher back if the system dropped it
        if (periodic) update(this, true) else arm(this, if (params.jobId == ID_A) ID_B else ID_A)
        // One check at a time, the next one looks again anyway
        if (__busy) return false
        __busy = true
        __running = __scope.launch {
            try {
                reload(periodic)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.e("Background reload failed: ${e.stackTraceToString()}")
                IndexFingerprint.note(this@LibraryWatchJob, "background: failed, see errors")
            } finally {
                __busy = false
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        __running?.cancel()
        // The next one is armed already
        return false
    }

    override fun onDestroy() {
        __scope.cancel()
        super.onDestroy()
    }

    private suspend fun reload(periodic: Boolean) {
        val fingerprints = IndexFingerprint(this, musicSettings)
        val source: String = if (periodic) "periodic" else "background"
        // More can land while indexing, go round again until it's calm
        repeat(MAX_ROUNDS) {
            val before: String? = fingerprints.read()
            if (before != null && before == fingerprints.saved()) {
                L.d("Background check: audio is the same")
                IndexFingerprint.note(this, "$source: audio is the same")
                return
            }
            // Can't tell, so a timer going off every so often shouldn't walk the folders
            if (before == null && periodic) {
                IndexFingerprint.note(this, "periodic: can't tell, skipped")
                return
            }
            // The music service is up and watching the same changes itself, so it handles them.
            // Asking it too would restart its index and show the reload twice
            if (musicRepository.hasWorker) {
                L.d("Background check: audio changed, the service has it")
                IndexFingerprint.note(this, "$source: audio changed, the service has it")
                // The timer is only a safety net for a dropped watcher
                if (periodic) musicRepository.requestIndex(true)
                return
            }
            // A copy that's still going keeps touching its rows, wait it out so it indexes once
            val settled: String? = fingerprints.settled()
            L.d("Background check: audio changed, indexing")
            IndexFingerprint.note(this, "$source: audio changed, indexing")
            musicRepository.index(NoWorker, true)
            val state: IndexingState? = musicRepository.indexingState
            if (state !is IndexingState.Completed || state.error != null) {
                IndexFingerprint.note(this, "$source: indexing did not finish, see errors")
                return
            }
            fingerprints.save(settled)
            // Can't tell if it moved on, so one go is all it gets
            if (before == null) return
        }
    }

    // Indexing from here, so there is nothing to hand a later request to
    private object NoWorker : MusicRepository.IndexingWorker {
        override fun requestIndex(withCache: Boolean, quiet: Boolean) {}
    }

    companion object {
        private const val ID_A = 0x4C57
        private const val ID_B = 0x4C58
        private const val ID_PERIODIC = 0x4C59
        // The system won't go lower than this
        private const val PERIOD_MS = 15 * 60 * 1000L
        private const val MAX_ROUNDS = 3
        // Quiet time after a change before it starts, and the most a stream of them can delay it
        private const val QUIET_MS = 1000L
        private const val MAX_WAIT_MS = 5000L

        /** Starts or stops the watching to match the "Automatic reloading" setting. */
        fun update(context: Context, observing: Boolean) {
            val scheduler: JobScheduler = schedulerOf(context) ?: return
            if (!observing) {
                scheduler.cancel(ID_A)
                scheduler.cancel(ID_B)
                scheduler.cancel(ID_PERIODIC)
                return
            }
            if (scheduler.getPendingJob(ID_A) == null && scheduler.getPendingJob(ID_B) == null)
                arm(context, ID_A)
            // Survives a reboot by itself, and covers for the content watcher being dropped
            if (scheduler.getPendingJob(ID_PERIODIC) == null)
                try {
                    scheduler.schedule(
                        JobInfo.Builder(
                                ID_PERIODIC,
                                ComponentName(context, LibraryWatchJob::class.java),
                            )
                            .setPeriodic(PERIOD_MS)
                            .setPersisted(true)
                            .build(),
                    )
                } catch (e: Exception) {
                    L.e("Could not set up the periodic library check: $e")
                }
        }

        /** What the watching is doing, shown on top of the error log. */
        fun status(context: Context): String {
            val scheduler: JobScheduler? = schedulerOf(context)
            val observing: Boolean =
                PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(context.getString(R.string.set_key_observing), true)
            val watching: Boolean =
                scheduler?.getPendingJob(ID_A) != null || scheduler?.getPendingJob(ID_B) != null
            val periodic: Boolean = scheduler?.getPendingJob(ID_PERIODIC) != null
            val last: String? =
                context
                    .getSharedPreferences(IndexFingerprint.FILE, Context.MODE_PRIVATE)
                    .getString(IndexFingerprint.LAST_CHECK, null)
            return "Automatic reloading: ${if (observing) "on" else "off"}\n" +
                "Watching audio changes: ${if (watching) "yes" else "no"}\n" +
                "Periodic check: ${if (periodic) "yes" else "no"}\n" +
                "Last check: ${last ?: "none yet"}"
        }

        private fun arm(context: Context, id: Int) {
            val scheduler: JobScheduler = schedulerOf(context) ?: return
            val builder =
                JobInfo.Builder(id, ComponentName(context, LibraryWatchJob::class.java))
                    .addTriggerContentUri(audioTrigger(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI))
                    .setTriggerContentUpdateDelay(QUIET_MS)
                    .setTriggerContentMaxDelay(MAX_WAIT_MS)
            // Newer versions notify under the volume's own name instead of the generic one
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                builder.addTriggerContentUri(
                    audioTrigger(
                        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    ),
                )
            try {
                scheduler.schedule(builder.build())
            } catch (e: Exception) {
                L.e("Could not set up the library watcher: $e")
            }
        }

        private fun schedulerOf(context: Context): JobScheduler? =
            context.getSystemService(JobScheduler::class.java)

        private fun audioTrigger(uri: Uri) =
            JobInfo.TriggerContentUri(uri, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
    }
}

/** Puts the watcher back after a reboot or an update, the system forgets jobs then. */
class LibraryWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The app starting up sets the watcher up by itself (see Auxio), this only wakes it
        L.d("Woken by ${intent.action}")
    }
}
