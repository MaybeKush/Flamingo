/*
 * Copyright (c) 2023 Auxio Project
 * PlaybackSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import org.oxycblt.auxio.playback.replaygain.ReplayGainMode
import org.oxycblt.auxio.playback.replaygain.ReplayGainPreAmp
import org.oxycblt.auxio.settings.Settings
import org.oxycblt.auxio.ui.LayoutArea
import timber.log.Timber as L

// Order matches values_queued_action
enum class QueuedAction {
    ASK,
    KEEP,
    FRESH,
}

const val SPEED_TICKS_NORMAL = 20

/**
 * User configuration specific to the playback system.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
interface PlaybackSettings : Settings<PlaybackSettings.Listener> {
    /** The action to display on the playback bar. */
    val barAction: ActionMode
    /** Whether to start playback when a headset is plugged in. */
    val headsetAutoplay: Boolean
    /** The current ReplayGain configuration. */
    val replayGainMode: ReplayGainMode
    /** The current ReplayGain pre-amp configuration. */
    var replayGainPreAmp: ReplayGainPreAmp
    /** Amplitude multiplier on top of whatever ReplayGain resolves to. */
    var normalizerMultiplier: Float
    /** Whether songs get measured on their own when they're played. */
    var normalizeOnPlay: Boolean
    /** How to play a song from a general list of songs, specified by [PlaySong] */
    val playInListWith: PlaySong
    /**
     * How to play a song from a parent item, specified by [PlaySong]. Null if to delegate to the UI
     * context.
     */
    val inParentPlaybackMode: PlaySong?
    /** Whether to keep shuffle on when playing a new Song. */
    val keepShuffle: Boolean
    /** Whether to rewind when the skip previous button is pressed before skipping back. */
    val rewindWithPrev: Boolean
    /** Whether a song should pause after every repeat. */
    val pauseOnRepeat: Boolean
    /** Whether to maintain the play/pause state when skipping or editing the queue */
    val rememberPause: Boolean
    /** Whether to always exit when task is removed, even if playing. */
    val exitOnTaskRemoval: Boolean
    /** Whether notifications and navigation voices turn the music down. */
    val duckForOthers: Boolean
    /** Whether other apps taking audio focus leave the music playing (calls still pause it). */
    val playOverOthers: Boolean
    /** Whether the skip ahead / go back buttons show in the player. */
    val showSeekButtons: Boolean
    /** How far the skip ahead / go back buttons jump, in seconds. */
    val seekStepSec: Int
    /** What starting new playback does with the songs queued by hand. */
    var queuedAction: QueuedAction
    /** What happens when the queue runs out. */
    var queueEnd: QueueEnd
    /** Playback speed counted in dial ticks, [SPEED_TICKS_NORMAL] is 1x. */
    var speedTicks: Int
    val speed: Float
        get() = speedTicks / SPEED_TICKS_NORMAL.toFloat()

    val fadePlay: Boolean
    val fadePause: Boolean
    val fadeSeek: Boolean
    val fadeSkip: Boolean

    interface Listener {
        /** Called when one of the ReplayGain configurations have changed. */
        fun onReplayGainSettingsChanged() {}

        /** Called when [barAction] has changed. */
        fun onBarActionChanged() {}

        /** Called when [pauseOnRepeat] has changed. */
        fun onPauseOnRepeatChanged() {}

        fun onSpeedChanged() {}

        fun onQueueEndChanged() {}
    }
}

class PlaybackSettingsImpl @Inject constructor(@ApplicationContext private val context: Context) :
    Settings.Impl<PlaybackSettings.Listener>(context), PlaybackSettings {
    override val playInListWith: PlaySong
        get() =
            PlaySong.fromIntCode(
                sharedPreferences.getInt(
                    getString(R.string.set_key_play_in_list_with),
                    Int.MIN_VALUE,
                ),
            ) ?: PlaySong.FromAll

    override val inParentPlaybackMode: PlaySong?
        get() =
            PlaySong.fromIntCode(
                sharedPreferences.getInt(
                    getString(R.string.set_key_play_in_parent_with),
                    Int.MIN_VALUE,
                ),
            )

    override val barAction: ActionMode
        get() =
            ActionMode.fromIntCode(
                sharedPreferences.getInt(getString(R.string.set_key_bar_action), Int.MIN_VALUE),
            ) ?: ActionMode.NEXT

    override val headsetAutoplay: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_headset_autoplay), false)

    override val replayGainMode: ReplayGainMode
        get() =
            ReplayGainMode.fromIntCode(
                sharedPreferences.getInt(getString(R.string.set_key_replay_gain), Int.MIN_VALUE),
            ) ?: ReplayGainMode.DYNAMIC

    override var replayGainPreAmp: ReplayGainPreAmp
        get() =
            ReplayGainPreAmp(
                sharedPreferences.getFloat(getString(R.string.set_key_pre_amp_with), 0f),
                sharedPreferences.getFloat(getString(R.string.set_key_pre_amp_without), 0f),
            )
        set(value) {
            sharedPreferences.edit {
                putFloat(getString(R.string.set_key_pre_amp_with), value.with)
                putFloat(getString(R.string.set_key_pre_amp_without), value.without)
                apply()
            }
        }

    override var normalizerMultiplier: Float
        get() = sharedPreferences.getFloat(getString(R.string.set_key_normalize_multiplier), 1.65f)
        set(value) {
            sharedPreferences.edit {
                putFloat(getString(R.string.set_key_normalize_multiplier), value)
            }
        }

    override var normalizeOnPlay: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_normalize_on_play), false)
        set(value) {
            sharedPreferences.edit {
                putBoolean(getString(R.string.set_key_normalize_on_play), value)
            }
        }

    override val keepShuffle: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_keep_shuffle), true)

    override val rewindWithPrev: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_rewind_prev), true)

    override val pauseOnRepeat: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_repeat_pause), false)

    override val rememberPause: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_remember_pause), true)

    override val exitOnTaskRemoval: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_task_exit), false)

    override val duckForOthers: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_duck), false)

    override val playOverOthers: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_play_over), false)

    override val showSeekButtons: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_seek_buttons), false)

    override val seekStepSec: Int
        get() = sharedPreferences.getInt(getString(R.string.set_key_seek_step), 5)

    override var queuedAction: QueuedAction
        get() =
            QueuedAction.entries.getOrElse(
                sharedPreferences.getInt(getString(R.string.set_key_queued_action), 0),
            ) {
                QueuedAction.ASK
            }
        set(value) {
            sharedPreferences.edit {
                putInt(getString(R.string.set_key_queued_action), value.ordinal)
            }
        }

    override var queueEnd: QueueEnd
        get() =
            QueueEnd.entries.getOrElse(
                sharedPreferences.getInt(getString(R.string.set_key_queue_end), 0),
            ) {
                QueueEnd.STOP
            }
        set(value) {
            sharedPreferences.edit { putInt(getString(R.string.set_key_queue_end), value.ordinal) }
        }

    override var speedTicks: Int
        get() = sharedPreferences.getInt(getString(R.string.set_key_speed), SPEED_TICKS_NORMAL)
        set(value) {
            sharedPreferences.edit { putInt(getString(R.string.set_key_speed), value) }
        }

    override val fadePlay: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_fade_play), true)

    override val fadePause: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_fade_pause), true)

    override val fadeSeek: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_fade_seek), true)

    override val fadeSkip: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_fade_skip), true)

    override fun migrate() {
        // The speed button used to replace another one, now it's its own button in the layout
        if (sharedPreferences.contains(OLD_KEY_SPEED_BUTTON)) {
            val slot: Int = sharedPreferences.getInt(OLD_KEY_SPEED_BUTTON, 0)
            OLD_SPEED_SLOTS.getOrNull(slot - 1)?.let {
                LayoutArea.PLAYER.swap(context, it, "speed")
            }
            sharedPreferences.edit { remove(OLD_KEY_SPEED_BUTTON) }
        }

        // MusicMode was converted to PlaySong in 3.2.0
        fun Int.migrateMusicMode() =
            when (this) {
                IntegerTable.MUSIC_MODE_SONGS -> PlaySong.FromAll
                IntegerTable.MUSIC_MODE_ALBUMS -> PlaySong.FromAlbum
                IntegerTable.MUSIC_MODE_ARTISTS -> PlaySong.FromArtist(null)
                IntegerTable.MUSIC_MODE_GENRES -> PlaySong.FromGenre(null)
                else -> null
            }

        if (sharedPreferences.contains(OLD_KEY_LIB_MUSIC_PLAYBACK_MODE)) {
            L.d("Migrating $OLD_KEY_LIB_MUSIC_PLAYBACK_MODE")

            val mode =
                sharedPreferences
                    .getInt(OLD_KEY_LIB_MUSIC_PLAYBACK_MODE, Int.MIN_VALUE)
                    .migrateMusicMode()

            sharedPreferences.edit {
                putInt(
                    getString(R.string.set_key_play_in_list_with),
                    mode?.intCode ?: Int.MIN_VALUE,
                )
                remove(OLD_KEY_LIB_MUSIC_PLAYBACK_MODE)
                apply()
            }
        }

        if (sharedPreferences.contains(OLD_KEY_DETAIL_MUSIC_PLAYBACK_MODE)) {
            L.d("Migrating $OLD_KEY_DETAIL_MUSIC_PLAYBACK_MODE")

            val mode =
                sharedPreferences
                    .getInt(OLD_KEY_DETAIL_MUSIC_PLAYBACK_MODE, Int.MIN_VALUE)
                    .migrateMusicMode()

            sharedPreferences.edit {
                putInt(
                    getString(R.string.set_key_play_in_parent_with),
                    mode?.intCode ?: Int.MIN_VALUE,
                )
                remove(OLD_KEY_DETAIL_MUSIC_PLAYBACK_MODE)
                apply()
            }
        }
    }

    override fun onSettingChanged(key: String, listener: PlaybackSettings.Listener) {
        when (key) {
            getString(R.string.set_key_replay_gain),
            getString(R.string.set_key_pre_amp_with),
            getString(R.string.set_key_pre_amp_without),
            getString(R.string.set_key_normalize_multiplier) -> {
                L.d("Dispatching ReplayGain setting change")
                listener.onReplayGainSettingsChanged()
            }
            getString(R.string.set_key_bar_action) -> {
                L.d("Dispatching bar action change")
                listener.onBarActionChanged()
            }
            getString(R.string.set_key_repeat_pause) -> {
                L.d("Dispatching pause on repeat change")
                listener.onPauseOnRepeatChanged()
            }
            getString(R.string.set_key_speed) -> listener.onSpeedChanged()
            getString(R.string.set_key_queue_end) -> listener.onQueueEndChanged()
        }
    }

    private companion object {
        const val OLD_KEY_LIB_MUSIC_PLAYBACK_MODE = "auxio_library_playback_mode"
        const val OLD_KEY_DETAIL_MUSIC_PLAYBACK_MODE = "auxio_detail_playback_mode"
        const val OLD_KEY_SPEED_BUTTON = "flamingo_speed_button"
        // In the order of the old setting's entries
        val OLD_SPEED_SLOTS =
            listOf("eq", "sleep", "repeat", "shuffle", "edit", "playlist", "lyrics", "queue")
    }
}
