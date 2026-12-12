/*
 * Copyright (c) 2024 Auxio Project
 * PlaybackServiceFragment.kt is part of Auxio.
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

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.session.MediaSessionCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import javax.inject.Inject
import org.oxycblt.auxio.AuxioService.Companion.INTENT_KEY_START_ID
import org.oxycblt.auxio.ForegroundListener
import org.oxycblt.auxio.ForegroundServiceNotification
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.Progression
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.auxio.widgets.WidgetComponent
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

class PlaybackServiceFragment
private constructor(
    context: Context,
    private val foregroundListener: ForegroundListener,
    private val playbackManager: PlaybackStateManager,
    private val playbackSettings: PlaybackSettings,
    exoHolderFactory: ExoPlaybackStateHolder.Factory,
    sessionHolderFactory: MediaSessionHolder.Factory,
    widgetComponentFactory: WidgetComponent.Factory,
    systemReceiverFactory: SystemPlaybackReceiver.Factory,
) : PlaybackStateManager.Listener {
    class Factory
    @Inject
    constructor(
        private val playbackManager: PlaybackStateManager,
        private val playbackSettings: PlaybackSettings,
        private val exoHolderFactory: ExoPlaybackStateHolder.Factory,
        private val sessionHolderFactory: MediaSessionHolder.Factory,
        private val widgetComponentFactory: WidgetComponent.Factory,
        private val systemReceiverFactory: SystemPlaybackReceiver.Factory,
    ) {
        fun create(context: Context, foregroundListener: ForegroundListener) =
            PlaybackServiceFragment(
                context,
                foregroundListener,
                playbackManager,
                playbackSettings,
                exoHolderFactory,
                sessionHolderFactory,
                widgetComponentFactory,
                systemReceiverFactory,
            )
    }

    private val alarmManager = context.getSystemServiceCompat(AlarmManager::class)
    private val __handler = Handler(Looper.getMainLooper())
    private var __stopArmed = false
    private val __autoStop = AlarmManager.OnAlarmListener { autoStop() }
    private val __updateAutoStop = Runnable { updateAutoStop() }
    private val appWatcher =
        object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = updateAutoStop()

            override fun onStop(owner: LifecycleOwner) = updateAutoStop()
        }
    private val appVisible: Boolean
        get() =
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private val exoHolder = exoHolderFactory.create()
    private val sessionHolder = sessionHolderFactory.create(context, foregroundListener)
    private val widgetComponent = widgetComponentFactory.create(context)
    private val systemReceiver =
        systemReceiverFactory.create(
            context,
            widgetComponent,
            onExitRequested = { playbackManager.endSession() },
        )

    // Only runs while nothing plays and the app isn't on screen
    private fun updateAutoStop() {
        cancelAutoStop()
        if (playbackManager.progression.isPlaying || appVisible) return
        val waitMs: Long =
            when {
                !exoHolder.sessionOngoing -> IDLE_STOP_MS
                exoHolder.resumesOnItsOwn -> INTERRUPTED_STOP_MS
                else -> PAUSED_STOP_MS
            }
        __stopArmed = true
        // An alarm coz a normal delay stands still while the phone sleeps
        alarmManager.set(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + waitMs,
            AUTO_STOP_TAG,
            __autoStop,
            __handler,
        )
    }

    private fun cancelAutoStop() {
        if (!__stopArmed) return
        __stopArmed = false
        alarmManager.cancel(__autoStop)
    }

    private fun autoStop() {
        __stopArmed = false
        if (playbackManager.progression.isPlaying || appVisible) return
        L.d("Nothing played for a while, stopping")
        if (exoHolder.sessionOngoing) playbackManager.endSession()
        else foregroundListener.stopIfIdle()
    }

    // Can come from the music loader's thread
    fun handleForegroundLeft() {
        __handler.removeCallbacks(__updateAutoStop)
        __handler.post(__updateAutoStop)
    }

    // --- MEDIASESSION CALLBACKS ---

    fun attach(): MediaSessionCompat.Token {
        exoHolder.attach()
        sessionHolder.attach()
        widgetComponent.attach()
        systemReceiver.attach()
        playbackManager.addListener(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(appWatcher)
        updateAutoStop()
        return sessionHolder.token
    }

    fun handleTaskRemoved() {
        if (!playbackManager.progression.isPlaying || playbackSettings.exitOnTaskRemoval) {
            playbackManager.endSession()
        }
    }

    fun start(intent: Intent?) {
        // At minimum we want to ensure an active playback state.
        // TODO: Possibly also force to go foreground?
        val startId = intent?.getIntExtra(INTENT_KEY_START_ID, -1)
        val action =
            when (startId) {
                IntegerTable.START_ID_ACTIVITY -> null
                IntegerTable.START_ID_TASKER ->
                    DeferredPlayback.RestoreState(
                        play = true,
                        fallback = DeferredPlayback.ShuffleAll,
                    )
                IntegerTable.START_ID_MEDIA_BUTTON -> {
                    if (!sessionHolder.tryMediaButtonIntent(intent)) {
                        // Malformed intent, need to restore state immediately
                        DeferredPlayback.RestoreState(
                            play = true,
                            fallback = DeferredPlayback.ShuffleAll,
                        )
                    } else {
                        null
                    }
                }
                else -> {
                    L.d("Handling non-native start.")
                    if (intent != null && sessionHolder.tryMediaButtonIntent(intent)) {
                        // Just a media button intent, move on.
                        return
                    }
                    // External services using Auxio better know what they are doing.
                    DeferredPlayback.RestoreState(play = false)
                }
            }
        if (action != null) {
            L.d("Initing service fragment using action $action")
            playbackManager.playDeferred(action)
        }
    }

    val notification: ForegroundServiceNotification?
        get() = if (exoHolder.sessionOngoing) sessionHolder.notification else null

    fun release() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appWatcher)
        cancelAutoStop()
        __handler.removeCallbacksAndMessages(null)
        playbackManager.removeListener(this)
        systemReceiver.release()
        widgetComponent.release()
        sessionHolder.release()
        exoHolder.release()
    }

    override fun onNewPlayback(
        parent: MusicParent?,
        queue: List<Song>,
        index: Int,
        isShuffled: Boolean,
    ) {
        cancelAutoStop()
    }

    override fun onProgressionChanged(progression: Progression) {
        // Update timer whenever play/pause state changes
        updateAutoStop()
    }

    override fun onSessionEnded() {
        foregroundListener.updateForeground(ForegroundListener.Change.MEDIA_SESSION)
        if (!appVisible) foregroundListener.stopIfIdle()
    }

    private companion object {
        const val AUTO_STOP_TAG = "flamingo:auto_stop"
        const val PAUSED_STOP_MS = 5L * 60L * 1000L
        // Calls can take long, and the song has to come back after them
        const val INTERRUPTED_STOP_MS = 30L * 60L * 1000L
        const val IDLE_STOP_MS = 30L * 1000L
    }
}
