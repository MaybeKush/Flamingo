/*
 * Copyright (c) 2024 Auxio Project
 * IndexingHolder.kt is part of Auxio.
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

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import coil3.ImageLoader
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.oxycblt.auxio.BuildConfig
import org.oxycblt.auxio.ForegroundListener
import org.oxycblt.auxio.ForegroundServiceNotification
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicSettings
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.fs.FS
import org.oxycblt.musikr.fs.FSUpdate
import timber.log.Timber as L

class IndexingHolder
private constructor(
    private val workerContext: Context,
    private val foregroundListener: ForegroundListener,
    private val playbackManager: PlaybackStateManager,
    private val musicRepository: MusicRepository,
    private val musicSettings: MusicSettings,
    private val imageLoader: ImageLoader,
) :
    MusicRepository.IndexingWorker,
    MusicRepository.IndexingListener,
    MusicRepository.UpdateListener,
    MusicSettings.Listener {
    class Factory
    @Inject
    constructor(
        private val playbackManager: PlaybackStateManager,
        private val musicRepository: MusicRepository,
        private val musicSettings: MusicSettings,
        private val imageLoader: ImageLoader,
    ) {
        fun create(context: Context, listener: ForegroundListener) =
            IndexingHolder(
                context,
                listener,
                playbackManager,
                musicRepository,
                musicSettings,
                imageLoader,
            )
    }

    private val indexJob = Job()
    private val indexScope = CoroutineScope(indexJob + Dispatchers.IO)
    @Volatile private var currentIndexJob: Job? = null
    private val indexingNotification = IndexingNotification(workerContext)
    private val wakeLock =
        workerContext
            .getSystemServiceCompat(PowerManager::class)
            .newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                BuildConfig.APPLICATION_ID + ":IndexingComponent",
            )
    private var trackingJob: Job? = null

    private val fingerprints = IndexFingerprint(workerContext, musicSettings)
    private var __checkJob: Job? = null
    private val __hintSignal = Channel<Unit>(Channel.CONFLATED)
    // Guarded by this. The hints that came in since the last check
    private var __hintFirstAt = 0L
    private var __hintLastAt = 0L
    private var __hintForce = false
    // A change landed while indexing, so it has to look again once that's done
    private var __dirty = false
    private var __dirtyForce = false
    private var __lastForcedAt = 0L
    @Volatile private var __lastIndexEndAt = 0L

    fun attach() {
        musicSettings.registerListener(this)
        musicRepository.addUpdateListener(this)
        musicRepository.addIndexingListener(this)
        musicRepository.registerWorker(this)
        LibraryWatchJob.update(workerContext, musicSettings.shouldBeObserving)
        startChecking()
        startTracking()
    }

    fun release() {
        stopTracking()
        __checkJob?.cancel()
        __checkJob = null
        musicRepository.unregisterWorker(this)
        musicRepository.removeIndexingListener(this)
        musicRepository.removeUpdateListener(this)
        musicSettings.unregisterListener(this)
    }

    fun start() {
        val state: IndexingState? = musicRepository.indexingState
        if (state == null) requestIndex(true, false)
        // The background job is loading already (app opened mid-reload), it looks again itself
        else if (state is IndexingState.Indexing) return
        // Library is up already, but nothing was watching while the service was gone
        else onHint(false)
    }

    fun createNotification(post: (ForegroundServiceNotification?) -> Unit) {
        val state = musicRepository.indexingState
        if (state is IndexingState.Indexing) {
            val changed = indexingNotification.updateIndexingState(state.progress)
            if (changed) {
                post(indexingNotification)
            }
        } else {
            // Done loading. Automatic reloading doesn't need us in the foreground, the system
            // wakes LibraryWatchJob when audio changes
            post(null)
        }
    }

    override fun requestIndex(withCache: Boolean, quiet: Boolean) {
        L.d("Starting new indexing job (previous=${currentIndexJob?.hashCode()}, quiet=$quiet)")
        // Cancel the previous music loading job.
        currentIndexJob?.cancel()
        // Start a new music loading job on a co-routine.
        val job: Job = indexScope.launch {
            // Read before, so a song landing mid-index still counts as new afterwards
            val before: String? = fingerprints.read()
            musicRepository.index(this@IndexingHolder, withCache, quiet)
            // A failed one keeps the old fingerprint, so it gets retried
            val completed: IndexingState? = musicRepository.indexingState
            if (completed is IndexingState.Completed && completed.error == null)
                fingerprints.save(before)
        }
        // Only once it's really over, so a check can't mark it dirty in between and get lost
        job.invokeOnCompletion {
            __lastIndexEndAt = SystemClock.elapsedRealtime()
            takeDirty()?.let { force -> onHint(force) }
        }
        currentIndexJob = job
    }

    override fun onIndexingStateChanged() {
        foregroundListener.updateForeground(ForegroundListener.Change.INDEXER)
        val state = musicRepository.indexingState
        if (state is IndexingState.Indexing) {
            wakeLock.acquireSafe()
        } else {
            wakeLock.releaseSafe()
        }
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        val library = musicRepository.library ?: return
        L.d("Music changed, updating shared objects")
        // Wipe possibly-invalidated outdated covers. Playlist edits can't change a cover
        // (custom playlist covers are files, keyed by modified time), keep the cache then
        if (changes.deviceLibrary && !changes.removalOnly) imageLoader.memoryCache?.clear()
        // Clear invalid models from PlaybackStateManager. This is not connected
        // to a listener as it is bad practice for a shared object to attach to
        // the listener system of another.
        playbackManager.toSavedState()?.let { savedState ->
            playbackManager.applySavedState(
                savedState.copy(
                    parent =
                        savedState.parent?.let { musicRepository.find(it.uid) as? MusicParent? },
                    heap = savedState.heap.map { song -> song?.let { library.findSong(it.uid) } },
                ),
                true,
            )
        }
    }

    private fun startTracking() {
        stopTracking()
        val fs: FS = fingerprints.fs()
        trackingJob = indexScope.launch {
            fs.track().collect { update -> onHint(update is FSUpdate.LocationChanged) }
        }
    }

    private fun stopTracking() {
        trackingJob?.cancel()
        trackingJob = null
    }

    /**
     * Something might have changed. Hints are bunched together until things go quiet (or too long
     * passes), then checked once.
     *
     * @param force Skip the fingerprint check, the folder's own provider said it changed.
     */
    private fun onHint(force: Boolean) {
        val now: Long = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (__hintFirstAt == 0L) __hintFirstAt = now
            __hintLastAt = now
            __hintForce = __hintForce || force
        }
        __hintSignal.trySend(Unit)
    }

    private fun startChecking() {
        __checkJob?.cancel()
        __checkJob = indexScope.launch {
            for (signal in __hintSignal) {
                // Copying a pile of files keeps the hints coming, so wait for a quiet moment
                while (true) {
                    val wait: Long =
                        synchronized(this@IndexingHolder) {
                            if (__hintFirstAt == 0L) return@synchronized -1L
                            minOf(__hintLastAt + QUIET_MS, __hintFirstAt + MAX_WAIT_MS) -
                                SystemClock.elapsedRealtime()
                        }
                    if (wait <= 0L) break
                    delay(wait)
                }
                val force: Boolean? =
                    synchronized(this@IndexingHolder) {
                        val had: Boolean = __hintFirstAt != 0L
                        val forced: Boolean = __hintForce
                        __hintFirstAt = 0L
                        __hintForce = false
                        if (had) forced else null
                    }
                if (force != null) checkForChanges(force)
            }
        }
    }

    private suspend fun checkForChanges(force: Boolean) {
        // Cancelling it now would throw away what it already did, let it finish and look again
        if (currentIndexJob?.isActive == true) {
            synchronized(this) {
                __dirty = true
                __dirtyForce = __dirtyForce || force
            }
            // It might have ended right as we marked it
            if (currentIndexJob?.isActive != true) takeDirty()?.let { forced -> onHint(forced) }
            return
        }
        // A provider that keeps pinging can't make us scan non-stop. Counted from when the last
        // index ended too, a long one would outlast it and its own echo would force another
        val now: Long = SystemClock.elapsedRealtime()
        val calm: Boolean = now - maxOf(__lastForcedAt, __lastIndexEndAt) > FORCE_COOLDOWN_MS
        if (force && calm) __lastForcedAt = now
        else {
            val fingerprint: String? = fingerprints.read()
            if (fingerprint != null && fingerprint == fingerprints.saved()) {
                L.d("Audio is the same as the last index, skipping")
                IndexFingerprint.note(workerContext, "app: audio is the same")
                return
            }
            // Can't tell, and it just finished loading, so this is most likely its own echo
            if (fingerprint == null && !calm) {
                IndexFingerprint.note(workerContext, "app: can't tell, just indexed, skipped")
                return
            }
        }
        // A copy that's still going keeps touching its rows, wait it out so it indexes once
        fingerprints.settled()
        // What came in while waiting is what the index is about to see anyway
        synchronized(this) {
            __hintFirstAt = 0L
            __hintForce = false
        }
        L.d("Audio changed, indexing")
        IndexFingerprint.note(workerContext, "app: audio changed, indexing")
        requestIndex(true, false)
    }

    private fun takeDirty(): Boolean? =
        synchronized(this) {
            if (!__dirty) return@synchronized null
            val forced: Boolean = __dirtyForce
            __dirty = false
            __dirtyForce = false
            forced
        }

    override fun onMusicLocationsChanged() {
        super.onMusicLocationsChanged()
        startTracking()
        musicRepository.requestIndex(true)
    }

    override fun onIndexingSettingChanged() {
        super.onIndexingSettingChanged()
        musicRepository.requestIndex(true)
    }

    override fun onObservingChanged() {
        super.onObservingChanged()
        LibraryWatchJob.update(workerContext, musicSettings.shouldBeObserving)
    }

    /** Utility to safely acquire a [PowerManager.WakeLock] without crashes/inefficiency. */
    private fun PowerManager.WakeLock.acquireSafe() {
        // Avoid unnecessary acquire calls.
        if (!wakeLock.isHeld) {
            L.d("Acquiring wake lock")
            // Time out after a minute, which is the average music loading time for a medium-sized
            // library. If this runs out, we will re-request the lock, and if music loading is
            // shorter than the timeout, it will be released early.
            acquire(WAKELOCK_TIMEOUT_MS)
        }
    }

    /** Utility to safely release a [PowerManager.WakeLock] without crashes/inefficiency. */
    private fun PowerManager.WakeLock.releaseSafe() {
        // Avoid unnecessary release calls.
        if (wakeLock.isHeld) {
            L.d("Releasing wake lock")
            release()
        }
    }

    companion object {
        const val WAKELOCK_TIMEOUT_MS = 60 * 1000L
        // Quiet time after the last change before looking, and the most a steady stream of
        // changes can delay it
        const val QUIET_MS = 1000L
        const val MAX_WAIT_MS = 5000L
        const val FORCE_COOLDOWN_MS = 15 * 1000L
    }
}
