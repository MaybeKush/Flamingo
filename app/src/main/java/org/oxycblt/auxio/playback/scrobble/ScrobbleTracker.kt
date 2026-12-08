/*
 * Copyright (c) 2026 Auxio Project
 * ScrobbleTracker.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.scrobble

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name

/** Adds up how long each song was really heard, and scrobbles it once that's enough. */
class ScrobbleTracker(
    private val context: Context,
    private val player: Player,
    private val scrobbler: Scrobbler,
    private val songOf: (MediaItem) -> Song?,
) : Player.Listener {
    private var __song: Song? = null
    private var __startedAt = 0L
    private var __heardMs = 0L
    private var __since: Long? = null
    private var __speed = 1f
    private var __sent = false

    fun attach() {
        player.addListener(this)
        scrobbler.flush()
    }

    fun release() {
        bank()
        player.removeListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        bank()
        start(mediaItem?.let(songOf))
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) bank() else if (__since == null) begin()
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        bank()
        if (player.isPlaying) begin()
    }

    // Playing it again after a stop is a new listen
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
            return
        bank()
        start(__song)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_ENDED) return
        bank()
        start(__song)
    }

    private fun start(song: Song?) {
        __song = song
        __startedAt = 0L
        __heardMs = 0L
        __since = null
        __sent = false
        if (player.isPlaying) begin()
    }

    private fun begin() {
        val song: Song = __song ?: return
        __speed = player.playbackParameters.speed
        __since = SystemClock.elapsedRealtime()
        if (__startedAt != 0L) return
        __startedAt = System.currentTimeMillis() / 1000
        track(song)?.let { scrobbler.nowPlaying(it) }
    }

    // Closes off the stretch just played
    private fun bank() {
        val since: Long = __since ?: return
        __since = null
        __heardMs += ((SystemClock.elapsedRealtime() - since) * __speed).toLong()
        val song: Song = __song ?: return
        // The usual scrobble rule: over 30s long, and half of it or 4 minutes heard
        if (__sent || song.durationMs <= 30_000L) return
        if (__heardMs < minOf(song.durationMs / 2, 240_000L)) return
        __sent = true
        track(song)?.let { scrobbler.scrobble(it) }
    }

    private fun track(song: Song): ScrobbleTrack? {
        // The services need an artist
        if (song.artists.all { it.name is Name.Unknown }) return null
        return ScrobbleTrack(
            song.artists.resolveNames(context),
            song.name.resolve(context),
            (song.album.name as? Name.Known)?.raw,
            song.durationMs / 1000,
            __startedAt,
        )
    }
}
