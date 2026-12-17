/*
 * Copyright (c) 2024 Auxio Project
 * ExoPlaybackStateHolder.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.service

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.oxycblt.auxio.image.ImageSettings
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.QueueEnd
import org.oxycblt.auxio.playback.eq.EqualizerAudioProcessor
import org.oxycblt.auxio.playback.normalize.LoudnessRepository
import org.oxycblt.auxio.playback.persist.PersistenceRepository
import org.oxycblt.auxio.playback.replaygain.ReplayGainAudioProcessor
import org.oxycblt.auxio.playback.replaygain.ReplayGainMode
import org.oxycblt.auxio.playback.scrobble.ScrobbleTracker
import org.oxycblt.auxio.playback.scrobble.Scrobbler
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateHolder
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.playback.state.RawQueue
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.state.ShuffleMode
import org.oxycblt.auxio.playback.state.StateAck
import org.oxycblt.auxio.stats.StatsRepository
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

@OptIn(UnstableApi::class)
class ExoPlaybackStateHolder(
    private val context: Context,
    private val player: ExoPlayer,
    private val playbackManager: PlaybackStateManager,
    private val persistenceRepository: PersistenceRepository,
    private val playbackSettings: PlaybackSettings,
    private val commandFactory: PlaybackCommand.Factory,
    private val replayGainProcessor: ReplayGainAudioProcessor,
    private val musicRepository: MusicRepository,
    private val imageSettings: ImageSettings,
    private val statsRepository: StatsRepository,
    private val loudnessRepository: LoudnessRepository,
    scrobbler: Scrobbler,
) :
    PlaybackStateHolder,
    Player.Listener,
    MusicRepository.UpdateListener,
    PlaybackSettings.Listener,
    ImageSettings.Listener {
    private val saveJob = Job()
    private val saveScope = CoroutineScope(Dispatchers.IO + saveJob)
    private val restoreScope = CoroutineScope(Dispatchers.IO + saveJob)
    private var currentSaveJob: Job? = null
    private var openAudioEffectSession = false
    private val fader = PlaybackFader(player, playbackSettings)
    private val focus = PlaybackFocus(context, player, playbackSettings, fader)
    private val tracker = ScrobbleTracker(context, player, scrobbler) { it.song }

    var sessionOngoing = false
        private set

    /** Paused by a call or another app, and comes back on its own. */
    val resumesOnItsOwn: Boolean
        get() = focus.resumesOnGain

    fun attach() {
        player.addListener(this)
        fader.attach()
        tracker.attach()
        focus.attach()
        replayGainProcessor.attach()
        // These two can start playing right away, so the player has to be listened to by now
        playbackManager.registerStateHolder(this)
        musicRepository.addUpdateListener(this)
        playbackSettings.registerListener(this)
        imageSettings.registerListener(this)
        onSpeedChanged()
    }

    fun release() {
        saveJob.cancel()
        playbackManager.unregisterStateHolder(this)
        musicRepository.removeUpdateListener(this)
        player.removeListener(this)
        focus.release()
        fader.release()
        tracker.release()
        replayGainProcessor.release()
        imageSettings.unregisterListener(this)
        playbackSettings.unregisterListener(this)
        player.release()
    }

    override var parent: MusicParent? = null
        private set

    override val progression: Progression
        get() {
            val mediaItem = player.currentMediaItem ?: return Progression.nil()
            val duration = mediaItem.mediaMetadata.extras?.getLong("durationMs") ?: Long.MAX_VALUE
            val clampedPosition = player.currentPosition.coerceAtLeast(0).coerceAtMost(duration)
            return Progression.from(
                // Shows as paused as soon as the fade starts
                player.playWhenReady && !fader.pausing,
                player.isPlaying,
                clampedPosition,
                player.playbackParameters.speed,
            )
        }

    // The player has fewer modes than we do, so it can't be asked
    private var __repeatMode = RepeatMode.NONE
    override val repeatMode
        get() = __repeatMode

    override val audioSessionId: Int
        get() = player.audioSessionId

    override fun resolveQueue(): RawQueue {
        if (musicRepository.library == null) {
            // No library, cannot do anything.
            return RawQueue(emptyList(), emptyList(), 0)
        }
        val heap = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val shuffledMapping =
            if (player.shuffleModeEnabled) {
                player.unscrambleQueueIndices()
            } else {
                emptyList()
            }
        return RawQueue(heap.mapNotNull { it.song }, shuffledMapping, player.currentMediaItemIndex)
    }

    override fun handleDeferred(action: DeferredPlayback): Boolean {
        val library =
            musicRepository.library?.takeIf { !it.empty() }
                // No library, cannot do anything.
                ?: return false

        when (action) {
            // Restore state -> Start a new restoreState job
            is DeferredPlayback.RestoreState -> {
                L.d("Restoring playback state")
                restoreScope.launch {
                    val state = persistenceRepository.readState()
                    withContext(Dispatchers.Main) {
                        if (state != null) {
                            // Apply the saved state on the main thread to prevent code expecting
                            // state updates on the main thread from crashing.
                            playbackManager.applySavedState(state, false)
                            if (action.play) {
                                playbackManager.playing(true)
                            }
                        } else if (action.fallback != null) {
                            playbackManager.playDeferred(action.fallback)
                        }
                    }
                }
            }
            // Shuffle all -> Start new playback from all songs
            is DeferredPlayback.ShuffleAll -> {
                L.d("Shuffling all tracks")
                playbackManager.play(
                    requireNotNull(commandFactory.all(ShuffleMode.ON)) {
                        "Invalid playback parameters"
                    },
                )
            }
            // Open -> Try to find the Song for the given file and then play it from all songs
            is DeferredPlayback.Open -> {
                L.d("Opening specified file")
                context.applicationContext.contentResolver
                    .query(
                        action.uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )
                    ?.use { cursor ->
                        val displayNameIndex =
                            cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            val displayName = cursor.getString(displayNameIndex)
                            val size = cursor.getLong(sizeIndex)
                            val song =
                                library.songs.find {
                                    it.path.name == displayName && it.size == size
                                }
                            if (song != null) {
                                val command =
                                    requireNotNull(
                                        commandFactory.songFromAll(song, ShuffleMode.IMPLICIT),
                                    ) {
                                        "Invalid playback command"
                                    }
                                playbackManager.play(command)
                            }
                        }
                    }
            }
        }

        return true
    }

    override fun playing(playing: Boolean, fade: Boolean) {
        if (playing) {
            if (fader.pausing) keepPlaying() else player.playWhenReady = true
            return
        }
        focus.forgetResume()
        if (fade && playbackSettings.fadePause && player.isPlaying) {
            if (fader.pausing) return
            fader.fadeOut {
                focus.forgetResume()
                player.playWhenReady = false
            }
            playbackManager.ack(this, StateAck.ProgressionChanged)
        } else {
            fader.cancel()
            player.playWhenReady = false
        }
    }

    // Calls off a pause that's still fading out
    private fun keepPlaying() {
        if (!fader.pausing) return
        fader.resume()
        playbackManager.ack(this, StateAck.ProgressionChanged)
    }

    private fun fadeSkip() {
        if (playbackSettings.fadeSkip) fader.fadeIn()
    }

    override fun seekTo(positionMs: Long) {
        val audible: Boolean = player.playWhenReady && !fader.pausing
        player.seekTo(positionMs)
        if (audible && playbackSettings.fadeSeek) fader.fadeIn()
        deferSave()
        // Ack handled w/ExoPlayer events
    }

    override fun repeatMode(repeatMode: RepeatMode) {
        __repeatMode = repeatMode
        updatePlayerRepeat()
        updatePauseOnRepeat()
        playbackManager.ack(this, StateAck.RepeatModeChanged)
        deferSave()
    }

    private fun updatePlayerRepeat() {
        player.repeatMode =
            when (__repeatMode) {
                RepeatMode.NONE ->
                    if (playbackSettings.queueEnd == QueueEnd.LOOP) Player.REPEAT_MODE_ALL
                    else Player.REPEAT_MODE_OFF
                RepeatMode.TRACK -> Player.REPEAT_MODE_ONE
                RepeatMode.ALL,
                // 1 and 1+ pause before looping, this just stops the queue from "ending"
                RepeatMode.STOP_ONE,
                RepeatMode.STOP_NEXT -> Player.REPEAT_MODE_ALL
            }
    }

    override fun onQueueEndChanged() {
        updatePlayerRepeat()
    }

    override fun newPlayback(command: PlaybackCommand) {
        keepPlaying()
        parent = command.parent
        player.shuffleModeEnabled = command.shuffled
        player.setMediaItems(command.queue.map { it.buildMediaItem(command.parent) })
        val startIndex =
            command.song
                ?.let { command.queue.indexOf(it) }
                .also { check(it != -1) { "Start song not in queue" } }
        if (command.shuffled) {
            player.setShuffleOrder(BetterShuffleOrder(command.queue.size, startIndex ?: -1))
        }
        val target = startIndex ?: player.currentTimeline.getFirstWindowIndex(command.shuffled)
        player.seekTo(target, C.TIME_UNSET)
        player.prepare()
        player.play()
        fadeSkip()
        playbackManager.ack(this, StateAck.NewPlayback)
        deferSave()
    }

    override fun shuffled(shuffled: Boolean) {
        player.setShuffleModeEnabled(shuffled)
        if (player.shuffleModeEnabled) {
            // Have to manually refresh the shuffle seed and anchor it to the new current songs
            player.setShuffleOrder(
                BetterShuffleOrder(player.mediaItemCount, player.currentMediaItemIndex),
            )
        }
        playbackManager.ack(this, StateAck.QueueReordered)
        deferSave()
    }

    override fun next() {
        keepPlaying()
        // Replicate the old pseudo-circular queue behavior when no repeat option is implemented.
        // Basically, you can't skip back and wrap around the queue, but you can skip forward and
        // wrap around the queue, albeit playback will be paused.
        if (player.repeatMode == Player.REPEAT_MODE_ALL || player.hasNextMediaItem()) {
            player.seekToNext()
        } else {
            player.seekTo(
                player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled),
                C.TIME_UNSET,
            )
        }
        // Skipping always starts playback, pause isn't carried over
        player.play()
        fadeSkip()
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun prev() {
        keepPlaying()
        if (playbackSettings.rewindWithPrev) {
            player.seekToPrevious()
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0)
        }
        player.play()
        fadeSkip()
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun goto(index: Int) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        val trueIndex = indices[index]
        keepPlaying()
        player.seekTo(trueIndex, C.TIME_UNSET) // Handles remaining custom logic
        player.play()
        fadeSkip()
        playbackManager.ack(this, StateAck.IndexMoved)
        deferSave()
    }

    override fun playNext(songs: List<Song>, ack: StateAck.PlayNext) {
        // ack.at is a spot in the play order, which shuffle scrambles
        val at: Int? = player.unscrambleQueueIndices().getOrNull(ack.at)
        val items = songs.map { it.buildMediaItem(parent) }
        if (at == null) player.addMediaItems(items) else player.addMediaItems(at, items)
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun stopGate(gate: Boolean) {
        __stopGate = gate
        updatePauseOnRepeat()
        deferSave()
    }

    override fun addToQueue(songs: List<Song>, ack: StateAck.AddToQueue) {
        player.addMediaItems(songs.map { it.buildMediaItem(parent) })
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun swap(ack: StateAck.Swap) {
        // Items trade places but the spots don't, so these only need working out once
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) return
        for ((a, b) in ack.pairs) trade(indices[a], indices[b])
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun move(from: Int, to: Int, ack: StateAck.Move) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        if (!player.shuffleModeEnabled) {
            player.moveMediaItem(from, to)
        } else {
            // ExoPlayer doesn't update it's ShuffleOrder when moving items, so walk it over
            // one trade at a time
            val step: Int = if (to > from) 1 else -1
            var at: Int = from
            while (at != to) {
                trade(indices[at], indices[at + step])
                at += step
            }
        }
        playbackManager.ack(this, ack)
        deferSave()
    }

    private fun trade(a: Int, b: Int) {
        val low: Int = minOf(a, b)
        val high: Int = maxOf(a, b)
        player.moveMediaItem(low, high)
        player.moveMediaItem(high - 1, low)
    }

    override fun remove(at: Int, ack: StateAck.Remove) {
        val indices = player.unscrambleQueueIndices()
        if (indices.isEmpty()) {
            return
        }

        val trueIndex = indices[at]
        val songWillChange = player.currentMediaItemIndex == trueIndex
        player.removeMediaItem(trueIndex)
        if (songWillChange && !playbackSettings.rememberPause) {
            player.play()
        }
        playbackManager.ack(this, ack)
        deferSave()
    }

    override fun applySavedState(
        parent: MusicParent?,
        rawQueue: RawQueue,
        positionMs: Long,
        repeatMode: RepeatMode,
        ack: StateAck.NewPlayback?,
    ) {
        var sendNewPlaybackEvent = false
        var shouldSeek = false
        if (this.parent != parent) {
            this.parent = parent
            sendNewPlaybackEvent = true
        }
        if (rawQueue != resolveQueue()) {
            player.setMediaItems(rawQueue.heap.map { it.buildMediaItem(parent) })
            if (rawQueue.isShuffled) {
                player.shuffleModeEnabled = true
                player.setShuffleOrder(BetterShuffleOrder(rawQueue.shuffledMapping.toIntArray()))
            } else {
                player.shuffleModeEnabled = false
            }
            player.seekTo(rawQueue.heapIndex, C.TIME_UNSET)
            player.prepare()
            player.pause()
            sendNewPlaybackEvent = true
            shouldSeek = true
        }

        repeatMode(repeatMode)
        // See if we differ by more than a second. This allows us to avoid a meaningless seek
        // in the case of a "tight restore" (i.e music was reloaded).
        // In the case that this is a false positive, it's not very percievable (at least compared
        // to skipping when updating the library).
        // TODO: Introduce a better state management system rather than do something finicky like
        // this.
        if (shouldSeek || abs(player.currentPosition - positionMs) > 1000L) {
            player.seekTo(positionMs)
        }

        if (sendNewPlaybackEvent) {
            ack?.let { playbackManager.ack(this, it) }
        }
    }

    override fun endSession() {
        // This session has ended, so we need to reset this flag for when the next
        // session starts.
        playbackManager.playing(false, fade = false)
        save {
            // User could feasibly start playing again if they were fast enough, so
            // we need to avoid stopping the foreground state if that's the case.
            if (!playbackManager.progression.isPlaying) {
                sessionOngoing = false
                playbackManager.ack(this, StateAck.SessionEnded)
            }
        }
    }

    override fun reset(ack: StateAck.NewPlayback) {
        player.setMediaItems(listOf())
        playbackManager.ack(this, ack)
        deferSave()
    }

    // --- PLAYER OVERRIDES ---

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        super.onPlayWhenReadyChanged(playWhenReady, reason)

        if (
            !playWhenReady &&
                __stopGate &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
        )
            stoppedAtMarker()

        if (player.playWhenReady) {
            // Mark that we have started playing so that the notification can now be posted.
            L.d("Player has started playing")
            sessionOngoing = true
            if (!openAudioEffectSession) {
                // Convention to start an audioeffect session on play/pause rather than
                // start/stop
                L.d("Opening audio effect session")
                broadcastAudioEffectAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                openAudioEffectSession = true
            }
        } else if (openAudioEffectSession) {
            // Make sure to close the audio session when we stop playback.
            L.d("Closing audio effect session")
            broadcastAudioEffectAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            openAudioEffectSession = false
        }
    }

    private fun stoppedAtMarker() {
        if (!__repeatMode.stops) {
            playbackManager.stopMarkerReached()
            return
        }
        // Rewinding the same item isn't seen as a finished play, so count it here
        if (__repeatMode == RepeatMode.STOP_ONE || player.mediaItemCount == 1)
            player.currentMediaItem?.song?.let { statsRepository.recordPlay(it.statsKey()) }
        if (__repeatMode == RepeatMode.STOP_ONE) {
            player.seekTo(0)
        } else {
            player.seekToNextMediaItem()
            playbackManager.ack(this, StateAck.IndexMoved)
        }
        // The player arms this once per item, a rewind needs it set again
        player.pauseAtEndOfMediaItems = false
        updatePauseOnRepeat()
        deferSave()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        super.onPlaybackStateChanged(playbackState)

        if (playbackState == Player.STATE_ENDED && player.repeatMode == Player.REPEAT_MODE_OFF) {
            val command: PlaybackCommand? =
                if (!playbackSettings.queueEnd.nextCategory) null
                else
                    commandFactory.nextCategory(
                        parent,
                        playbackSettings.queueEnd == QueueEnd.ALL,
                        ShuffleMode.IMPLICIT,
                    )
            // A one song queue has no item change for the discontinuity listener to see, unless
            // another category takes over
            if (player.mediaItemCount == 1 && (command == null || command.parent == parent))
                player.currentMediaItem?.song?.let { statsRepository.recordPlay(it.statsKey()) }
            if (command != null) {
                playbackManager.play(command, false)
                return
            }
            goto(0)
            player.pause()
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        super.onPositionDiscontinuity(oldPosition, newPosition, reason)
        val oldItem = oldPosition.mediaItem ?: return
        val auto = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
        // Same item means a plain seek, unless it just looped
        if (!auto && oldItem == newPosition.mediaItem) return
        val song = oldItem.song ?: return
        // Counts when it played to the end, or at least 30s / half of it before moving on
        if (auto && oldPosition.positionMs < song.durationMs - 5_000L)
            L.e(
                "Song ended early: \"${song.name.resolve(context)}\" " +
                    "stopped at ${oldPosition.positionMs}ms of ${song.durationMs}ms",
            )
        val enough = oldPosition.positionMs >= minOf(30_000L, song.durationMs / 2)
        if (auto || enough) statsRepository.recordPlay(song.statsKey())
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        super.onMediaItemTransition(mediaItem, reason)

        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            playbackManager.ack(this, StateAck.IndexMoved)
            deferSave()
        }
        measureNearby()
    }

    // The next one too, so its volume is known before it starts
    private fun measureNearby() {
        if (!playbackSettings.normalizeOnPlay) return
        if (playbackSettings.replayGainMode == ReplayGainMode.OFF) return
        player.currentMediaItem?.song?.let(loudnessRepository::measureSoon)
        if (player.hasNextMediaItem())
            player
                .getMediaItemAt(player.nextMediaItemIndex)
                .song
                ?.let(loudnessRepository::measureSoon)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        super.onEvents(player, events)

        // So many actions trigger progression changes that it becomes easier just to handle it
        // in an ExoPlayer callback anyway. This doesn't really cause issues anywhere.
        if (
            events.containsAny(
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
            )
        ) {
            L.d("Player state changed, must synchronize state")
            playbackManager.ack(this, StateAck.ProgressionChanged)
        }
        // A restored song never gets a transition, so start measuring once it plays
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && player.isPlaying) measureNearby()
    }

    override fun onSpeedChanged() {
        player.setPlaybackSpeed(playbackSettings.speed)
    }

    override fun onPlayerError(error: PlaybackException) {
        // TODO: Replace with no skipping and a notification instead
        // If there's any issue, just go to the next song.
        val song: Song? = player.currentMediaItem?.song
        L.e(
            error,
            "Player error ${error.errorCodeName} on \"${song?.name?.resolve(context)}\" " +
                "at ${player.currentPosition}ms of ${song?.durationMs}ms, skipping to next",
        )
        player.prepare()
        playbackManager.next()
    }

    private fun broadcastAudioEffectAction(event: String) {
        L.d("Broadcasting AudioEffect event: $event")
        context.sendBroadcast(
            Intent(event)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
        )
    }

    // --- MUSICREPOSITORY METHODS ---

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.deviceLibrary && musicRepository.library?.takeIf { !it.empty() } != null) {
            // We now have a library, see if we have anything we need to do.
            L.d("Library obtained, requesting action")
            playbackManager.requestAction(this)
        }
    }

    // --- PLAYBACKSETTINGS OVERRIDES ---

    override fun onPauseOnRepeatChanged() {
        super.onPauseOnRepeatChanged()
        updatePauseOnRepeat()
    }

    private var __stopGate = false

    private fun updatePauseOnRepeat() {
        player.pauseAtEndOfMediaItems =
            __stopGate || (__repeatMode == RepeatMode.TRACK && playbackSettings.pauseOnRepeat)
    }

    private fun save(cb: () -> Unit) {
        saveJob {
            if (sessionOngoing) {
                persistenceRepository.saveState(playbackManager.toSavedState())
            }
            withContext(Dispatchers.Main) { cb() }
        }
    }

    private fun deferSave() {
        saveJob {
            L.d("Waiting for save buffer")
            delay(SAVE_BUFFER.milliseconds)
            yield()
            L.d("Committing saved state")
            if (sessionOngoing) {
                persistenceRepository.saveState(playbackManager.toSavedState())
            }
        }
    }

    private fun saveJob(block: suspend () -> Unit) {
        currentSaveJob?.let {
            L.d("Discarding prior save job")
            it.cancel()
        }
        currentSaveJob = saveScope.launch { block() }
    }

    private fun Song.buildMediaItem(parent: MusicParent?) =
        MediaItem.Builder().setUri(uri).setTag(AuxioTag(this, parent)).build()

    private val MediaItem.song: Song?
        get() = (this.localConfiguration?.tag as? AuxioTag?)?.song

    private fun Player.unscrambleQueueIndices(): List<Int> {
        val timeline = currentTimeline
        if (timeline.isEmpty) {
            return emptyList()
        }
        val queue = ArrayDeque<Int>(timeline.windowCount)

        // Add the active queue item.
        val currentMediaItemIndex = currentMediaItemIndex
        queue.add(currentMediaItemIndex)

        // Fill queue alternating with next and/or previous queue items.
        var firstMediaItemIndex = currentMediaItemIndex
        var lastMediaItemIndex = currentMediaItemIndex
        val shuffleModeEnabled = shuffleModeEnabled
        while ((firstMediaItemIndex != C.INDEX_UNSET || lastMediaItemIndex != C.INDEX_UNSET)) {
            // Begin with next to have a longer tail than head if an even sized queue needs to be
            // trimmed.
            if (lastMediaItemIndex != C.INDEX_UNSET) {
                lastMediaItemIndex =
                    timeline.getNextWindowIndex(
                        lastMediaItemIndex,
                        Player.REPEAT_MODE_OFF,
                        shuffleModeEnabled,
                    )
                if (lastMediaItemIndex != C.INDEX_UNSET) {
                    queue.addLast(lastMediaItemIndex)
                }
            }
            if (firstMediaItemIndex != C.INDEX_UNSET) {
                firstMediaItemIndex =
                    timeline.getPreviousWindowIndex(
                        firstMediaItemIndex,
                        Player.REPEAT_MODE_OFF,
                        shuffleModeEnabled,
                    )
                if (firstMediaItemIndex != C.INDEX_UNSET) {
                    queue.addFirst(firstMediaItemIndex)
                }
            }
        }

        return queue
    }

    class Factory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val playbackManager: PlaybackStateManager,
        private val persistenceRepository: PersistenceRepository,
        private val playbackSettings: PlaybackSettings,
        private val commandFactory: PlaybackCommand.Factory,
        private val mediaSourceFactory: MediaSource.Factory,
        private val replayGainProcessor: ReplayGainAudioProcessor,
        private val equalizerProcessor: EqualizerAudioProcessor,
        private val musicRepository: MusicRepository,
        private val imageSettings: ImageSettings,
        private val statsRepository: StatsRepository,
        private val loudnessRepository: LoudnessRepository,
        private val scrobbler: Scrobbler,
    ) {
        fun create(): ExoPlaybackStateHolder {
            val audioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(replayGainProcessor, equalizerProcessor))
                    .build()
            // Since Auxio is a music player, only specify an audio renderer to save
            // battery/apk size/cache size
            val audioRenderer = RenderersFactory { handler, _, audioListener, _, _ ->
                arrayOf<BaseRenderer>(
                    FfmpegAudioRenderer(handler, audioListener, audioSink),
                    MediaCodecAudioRenderer(
                        context,
                        MediaCodecSelector.DEFAULT,
                        handler,
                        audioListener,
                        audioSink,
                    ),
                )
            }

            val exoPlayer =
                ExoPlayer.Builder(context, audioRenderer)
                    .setMediaSourceFactory(mediaSourceFactory)
                    // Enable automatic WakeLock support
                    .setWakeMode(C.WAKE_MODE_LOCAL)
                    .setAudioAttributes(
                        // Signal that we are a music player.
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        // PlaybackFocus does this
                        false,
                    )
                    .build()
            // Has the start of the next song ready, so skipping doesn't wait for the file
            exoPlayer.setPreloadConfiguration(ExoPlayer.PreloadConfiguration(PRELOAD_US))

            return ExoPlaybackStateHolder(
                context,
                exoPlayer,
                playbackManager,
                persistenceRepository,
                playbackSettings,
                commandFactory,
                replayGainProcessor,
                musicRepository,
                imageSettings,
                statsRepository,
                loudnessRepository,
                scrobbler,
            )
        }
    }

    private companion object {
        const val SAVE_BUFFER = 5000L
        const val PRELOAD_US = 5_000_000L
    }
}
