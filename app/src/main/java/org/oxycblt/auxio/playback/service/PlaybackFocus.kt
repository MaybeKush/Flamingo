/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackFocus.kt is part of Auxio.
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
import android.media.AudioManager
import androidx.core.content.getSystemService
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import androidx.media3.common.Player
import org.oxycblt.auxio.playback.PlaybackSettings

/**
 * Audio focus, handled here because ExoPlayer always ducks. Saying we'd rather pause when ducked
 * stops Android lowering the volume for us, and leaves the choice to the setting.
 */
class PlaybackFocus(
    context: Context,
    private val player: Player,
    private val playbackSettings: PlaybackSettings,
    private val fader: PlaybackFader,
) : Player.Listener, AudioManager.OnAudioFocusChangeListener {
    private val audioManager: AudioManager = requireNotNull(context.getSystemService())
    private val request: AudioFocusRequestCompat =
        AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributesCompat.Builder()
                    .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                    .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(this)
            .build()
    // Set when a call or another app paused us for a moment
    private var __resumeOnGain = false
    val resumesOnGain: Boolean
        get() = __resumeOnGain

    fun attach() {
        player.addListener(this)
    }

    fun release() {
        player.removeListener(this)
        AudioManagerCompat.abandonAudioFocusRequest(audioManager, request)
    }

    /** A pause from anywhere else means it shouldn't come back on its own. */
    fun forgetResume() {
        __resumeOnGain = false
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) return
        __resumeOnGain = false
        val result: Int = AudioManagerCompat.requestAudioFocus(audioManager, request)
        // Refused during calls
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) fader.duck = 1f else player.pause()
    }

    override fun onAudioFocusChange(focusChange: Int) {
        // Calls and voice chats put the phone out of normal mode, those still pause us
        if (
            playbackSettings.playOverOthers &&
                audioManager.mode == AudioManager.MODE_NORMAL &&
                focusChange != AudioManager.AUDIOFOCUS_GAIN
        )
            return
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                fader.duck = 1f
                if (__resumeOnGain) player.play()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                __resumeOnGain = false
                player.pause()
                AudioManagerCompat.abandonAudioFocusRequest(audioManager, request)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (!player.playWhenReady || fader.pausing) return
                __resumeOnGain = true
                player.pause()
            }
            // Notifications and navigation voices
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (playbackSettings.duckForOthers) fader.duck = DUCKED_VOLUME
        }
    }

    private companion object {
        const val DUCKED_VOLUME = 0.2f
    }
}
