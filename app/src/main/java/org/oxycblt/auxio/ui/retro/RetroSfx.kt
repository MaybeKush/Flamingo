/*
 * Copyright (c) 2026 Auxio Project
 * RetroSfx.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.retro

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.AbsSeekBar
import android.widget.Button
import android.widget.CompoundButton
import android.widget.ImageButton
import androidx.annotation.RawRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.menu.ActionMenuItemView
import androidx.core.view.children
import androidx.navigation.FloatingWindow
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.preference.PreferenceManager
import com.google.android.material.bottomsheet.BackportBottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationBarItemView
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.FeatherButton
import org.oxycblt.auxio.ui.skinDress

// Order matters, when several land together only the lowest one in this list is heard.
// Buttons are counted apart, so what a button does can't drown it out
enum class Sfx(@RawRes val res: Int, val isButton: Boolean = false) {
    CLICK(R.raw.sfx_click),
    SMALL_BUTTON(R.raw.sfx_small_button, true),
    TOGGLE(R.raw.sfx_toggle, true),
    BIG_BUTTON(R.raw.sfx_big_button, true),
    TRANSITION_BACK(R.raw.sfx_transition_back),
    TRANSITION(R.raw.sfx_transition),
    PLAYER_HIDE(R.raw.sfx_player_hide),
    PLAYER_SHOW(R.raw.sfx_player_show),
    QUEUE(R.raw.sfx_queue),
    DELETE(R.raw.sfx_delete),
}

private class Sound(val track: AudioTrack, val rate: Int)

/** The Retro theme's sound effects. Does nothing under any other theme. */
object RetroSfx {
    // The files are all the same loudness, buttons land right at full volume
    private const val VOLUME = 0.869f
    private const val BUTTON_BOOST = 1.15f
    // Under music the sounds back off, the queue sound is quieter either way
    private const val MUSIC_DUCK = 0.5f
    private const val QUEUE_DUCK = 0.5f
    // Everything but the buttons and toggles
    private const val OTHER_QUIET = 0.4f
    private const val GATHER_MS = 50L
    private const val BIG_DP = 56
    private const val TAB_QUIET_MS = 600L

    /** Set by the player, the sounds are quieter while it's true. */
    var musicPlaying = false
    private var __on = false
    private val __sounds = mutableMapOf<Sfx, Sound>()
    private var __app: Context? = null
    // Each load gets a number, a slower older one can't land over a newer one
    private var __loads = 0
    private var __strength = 1f
    private var __tabUntil = 0L
    private val __settingsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            val app: Context = __app ?: return@OnSharedPreferenceChangeListener
            when (key) {
                app.getString(R.string.set_key_sfx_strength) -> {
                    __strength = prefs.getFloat(key, 1f)
                    reload()
                }
            }
        }
    private var __pending: Sfx? = null
    private var __button: Sfx? = null
    private var __buttonExempt = false
    private val __handler = Handler(Looper.getMainLooper())
    private val __flush = Runnable {
        val button: Sfx? = __button
        // A button beats a plain click
        val other: Sfx? = __pending.takeUnless { button != null && it == Sfx.CLICK }
        val exempt: Boolean = __buttonExempt
        __button = null
        __buttonExempt = false
        __pending = null
        button?.let { start(it, VOLUME * BUTTON_BOOST, exempt) }
        other?.let { start(it, VOLUME) }
    }

    /** [context] must carry the theme. */
    fun setup(context: Context) {
        val prefs: SharedPreferences =
            PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        if (!context.isRetro) {
            __on = false
            __loads++
            prefs.unregisterOnSharedPreferenceChangeListener(__settingsListener)
            release()
            return
        }
        if (__on) return
        __on = true
        val app: Context = context.applicationContext
        __app = app
        __strength = prefs.getFloat(app.getString(R.string.set_key_sfx_strength), 1f)
        prefs.registerOnSharedPreferenceChangeListener(__settingsListener)
        reload()
    }

    private fun release() {
        for (sound in __sounds.values) sound.track.release()
        __sounds.clear()
    }

    // Strength goes past full volume, so it's baked into the samples
    private fun reload() {
        val app: Context = __app ?: return
        val load: Int = ++__loads
        val gain: Float = __strength
        Thread {
            val loaded: Map<Sfx, Sound> = load(app, gain)
            __handler.post {
                if (__on && load == __loads) {
                    release()
                    __sounds.putAll(loaded)
                } else for (sound in loaded.values) sound.track.release()
            }
        }
            .start()
    }

    private fun load(context: Context, gain: Float): Map<Sfx, Sound> {
        // Game usage follows the media volume and leaves the music alone
        val attributes: AudioAttributes =
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        val sounds = mutableMapOf<Sfx, Sound>()
        for (sfx in Sfx.entries) {
            val wav: Wav = readWav(context, sfx.res) ?: continue
            if (gain != 1f) amplify(wav.pcm, gain)
            val track: AudioTrack =
                try {
                    AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(wav.rate)
                                .setChannelMask(
                                    if (wav.channels == 2) AudioFormat.CHANNEL_OUT_STEREO
                                    else AudioFormat.CHANNEL_OUT_MONO,
                                )
                                .build(),
                        )
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(wav.pcm.size)
                        .build()
                } catch (e: Exception) {
                    continue
                }
            track.write(wav.pcm, 0, wav.pcm.size)
            sounds[sfx] = Sound(track, wav.rate)
        }
        return sounds
    }

    private class Wav(val pcm: ByteArray, val rate: Int, val channels: Int)

    // 16 bit little endian samples, loud peaks clip
    private fun amplify(pcm: ByteArray, gain: Float) {
        var i = 0
        while (i + 1 < pcm.size) {
            val sample: Int = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val louder: Int = (sample * gain).roundToInt().coerceIn(-32768, 32767)
            pcm[i] = louder.toByte()
            pcm[i + 1] = (louder shr 8).toByte()
            i += 2
        }
    }

    // Only 16 bit PCM, that's what all the sfx files are
    private fun readWav(context: Context, @RawRes res: Int): Wav? {
        val bytes: ByteArray = context.resources.openRawResource(res).use { it.readBytes() }
        val data: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var rate = 44100
        var channels = 1
        var at = 12
        while (at + 8 <= bytes.size) {
            val chunk = String(bytes, at, 4, Charsets.US_ASCII)
            val size: Int = data.getInt(at + 4)
            val body: Int = at + 8
            if (chunk == "fmt ") {
                channels = data.getShort(body + 2).toInt()
                rate = data.getInt(body + 4)
            }
            if (chunk == "data") {
                val end: Int = min(body + size, bytes.size)
                val frame: Int = channels * 2
                return Wav(bytes.copyOfRange(body, end - (end - body) % frame), rate, channels)
            }
            at = body + size + (size and 1)
        }
        return null
    }

    /** [exempt] sounds stay at full volume while a song plays. */
    fun play(sfx: Sfx, exempt: Boolean = false) {
        if (!__on || __strength <= 0f) return
        // The page a tab opens is covered by the tab's own sound
        if (
            (sfx == Sfx.TRANSITION || sfx == Sfx.TRANSITION_BACK) &&
                SystemClock.uptimeMillis() < __tabUntil
        )
            return
        if (__pending == null && __button == null) __handler.postDelayed(__flush, GATHER_MS)
        val waiting: Sfx? = if (sfx.isButton) __button else __pending
        if (waiting != null && sfx < waiting) return
        if (sfx.isButton) {
            __button = sfx
            __buttonExempt = exempt
        } else __pending = sfx
    }

    private fun start(sfx: Sfx, requested: Float, exempt: Boolean = false) {
        val sound: Sound = __sounds[sfx] ?: return
        var volume: Float = requested
        if (sfx == Sfx.QUEUE) volume *= QUEUE_DUCK
        if (!sfx.isButton) volume *= OTHER_QUIET
        if (musicPlaying && !exempt) volume *= MUSIC_DUCK
        val track: AudioTrack = sound.track
        val pitch: Float = 0.9f + Random.nextFloat() * 0.2f
        // Same sound again cuts the last one short and starts over
        try {
            track.pause()
            track.setPlaybackHeadPosition(0)
            track.setPlaybackRate((sound.rate * pitch).toInt())
            track.setVolume(min(volume, AudioTrack.getMaxVolume()))
            track.play()
        } catch (e: IllegalStateException) {}
    }

    /** For views that handle their own touches, the rest are picked up by [touch]. */
    fun tapped(view: View) {
        if (view is NavigationBarItemView) __tabUntil = SystemClock.uptimeMillis() + TAB_QUIET_MS
        val playPause: Boolean =
            view.id == R.id.playback_play_pause || view.id == R.id.lyrics_strip_play_pause
        play(soundOf(view), playPause)
    }

    /** Every touch of a window goes through here, [dispatch] hands it on. */
    fun touch(window: Window, event: MotionEvent, dispatch: () -> Boolean): Boolean {
        if (!__on || event.actionMasked != MotionEvent.ACTION_UP) return dispatch()
        val root: View? = window.peekDecorView()
        // Sliders stop being pressed as soon as they get this, so look first
        val slid: View? = root?.findPressed {
            it is Slider || it is RangeSlider || it is AbsSeekBar
        }
        val handled: Boolean = dispatch()
        if (slid != null) {
            play(Sfx.CLICK)
            return handled
        }
        // Whatever is about to be clicked is still pressed right now
        val target: View = root?.findPressed { it.isClickable } ?: return handled
        val held: Boolean =
            target.isLongClickable &&
                event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
        if (!held) tapped(target)
        return handled
    }

    /** Sounds for [dialog] opening, closing and being tapped. */
    fun watch(dialog: Dialog) {
        val window: Window = dialog.window ?: return
        val inner: Window.Callback = window.callback ?: return
        if (!__on || inner is DialogCallback) return
        window.callback = DialogCallback(window, inner)
    }

    private class DialogCallback(
        private val window: Window,
        private val inner: Window.Callback,
    ) : Window.Callback by inner {
        private val __stepper = TouchStepper()

        override fun dispatchTouchEvent(event: MotionEvent): Boolean =
            __stepper.dispatch(event) { stepped ->
                touch(window, stepped) { inner.dispatchTouchEvent(stepped) }
            }

        override fun onAttachedToWindow() {
            play(Sfx.TRANSITION)
            inner.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            play(Sfx.TRANSITION_BACK)
            inner.onDetachedFromWindow()
        }
    }

    private fun View.findPressed(matches: (View) -> Boolean): View? {
        if (visibility != View.VISIBLE) return null
        if (this is ViewGroup) {
            for (i in childCount - 1 downTo 0) {
                getChildAt(i).findPressed(matches)?.let {
                    return it
                }
            }
        }
        return takeIf { isPressed && matches(this) }
    }

    @SuppressLint("RestrictedApi")
    private fun soundOf(view: View): Sfx {
        if (view is NavigationBarItemView) return Sfx.TOGGLE
        if (view.id == R.id.playback_repeat || view.id == R.id.playback_shuffle) return Sfx.TOGGLE
        // Cycles through its modes like repeat
        if (view.id == R.id.queue_end_button) return Sfx.TOGGLE
        if (view is Chip && !view.isCheckable) return Sfx.SMALL_BUTTON
        // The second one is for settings rows with a switch in them
        if (view is CompoundButton || view.holdsSwitch()) return Sfx.TOGGLE
        val button: Boolean =
            view is Button ||
                view is ImageButton ||
                view is FeatherButton ||
                view is ActionMenuItemView
        if (!button) return Sfx.CLICK
        // Size goes first, play/pause is checkable too
        val bigPx: Float = BIG_DP * view.resources.displayMetrics.density
        if (minOf(view.width, view.height) >= bigPx) return Sfx.BIG_BUTTON
        if (view is MaterialButton && view.isCheckable) return Sfx.TOGGLE
        return Sfx.SMALL_BUTTON
    }

    private fun View.holdsSwitch(): Boolean =
        this is ViewGroup && children.any { it is CompoundButton || it.holdsSwitch() }
}

/** Tells going forward from going back by whether the page was already underneath. */
class NavSfx : NavController.OnDestinationChangedListener {
    private val __pages = mutableListOf<String>()

    @SuppressLint("RestrictedApi")
    override fun onDestinationChanged(
        controller: NavController,
        destination: NavDestination,
        arguments: Bundle?,
    ) {
        // Dialogs make their own sounds
        if (destination is FloatingWindow) return
        val page: String = controller.currentBackStackEntry?.id ?: return
        if (__pages.lastOrNull() == page) return
        val at: Int = __pages.indexOf(page)
        if (at >= 0) {
            while (__pages.size > at + 1) __pages.removeAt(__pages.lastIndex)
            RetroSfx.play(Sfx.TRANSITION_BACK)
            return
        }
        if (__pages.isNotEmpty()) RetroSfx.play(Sfx.TRANSITION)
        __pages.add(page)
    }
}

/** Sounds for a sheet opening and closing, as soon as it knows where it's heading. */
fun <V : View> BackportBottomSheetBehavior<V>.addSheetSfx(opened: Sfx, closed: Sfx) {
    val behavior: BackportBottomSheetBehavior<V> = this
    addBottomSheetCallback(
        object : BackportBottomSheetBehavior.BottomSheetCallback() {
            private var __open = false

            override fun onStateChanged(bottomSheet: View, newState: Int) {
                // The target is only filled in after this call
                if (newState == BackportBottomSheetBehavior.STATE_SETTLING)
                    bottomSheet.post { update(bottomSheet, behavior.targetState) }
                else update(bottomSheet, newState)
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {}

            private fun update(sheet: View, state: Int) {
                if (
                    state == BackportBottomSheetBehavior.STATE_DRAGGING ||
                        state == BackportBottomSheetBehavior.STATE_SETTLING
                )
                    return
                val open: Boolean = state == BackportBottomSheetBehavior.STATE_EXPANDED
                if (open == __open) return
                __open = open
                if (sheet.isLaidOut) RetroSfx.play(if (open) opened else closed)
            }
        },
    )
}

/** Dialogs made straight from a builder, ones in a DialogFragment are caught by the activity. */
class SfxDialogBuilder(context: Context, theme: Int = 0) :
    MaterialAlertDialogBuilder(context, theme) {
    override fun create(): AlertDialog =
        super.create().also {
            RetroSfx.watch(it)
            it.skinDress()
        }
}
