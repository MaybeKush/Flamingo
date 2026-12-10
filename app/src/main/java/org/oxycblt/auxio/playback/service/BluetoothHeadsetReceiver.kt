/*
 * Copyright (c) 2022 Auxio Project
 * BluetoothHeadsetReceiver.kt is part of Auxio.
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

import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import org.oxycblt.auxio.AuxioService
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.R
import timber.log.Timber as L

/**
 * A [BroadcastReceiver] that resumes music when a bluetooth headset connects, if headset autoplay
 * is on. Needs the BLUETOOTH_CONNECT permission on Android 12+.
 *
 * @author seijikun, OxygenCobalt
 */
class BluetoothHeadsetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) return
        val newState =
            intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
        if (newState != BluetoothProfile.STATE_CONNECTED) return
        val enabled =
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(context.getString(R.string.set_key_headset_autoplay), false)
        if (!enabled) return
        // Something is already playing, here or in another app
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audioManager.isMusicActive) return
        // Straight to our own service like Tasker does, a media key could land in any app
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AuxioService::class.java)
                    .setAction(AuxioService.ACTION_START)
                    .putExtra(AuxioService.INTENT_KEY_START_ID, IntegerTable.START_ID_TASKER),
            )
        } catch (e: IllegalStateException) {
            L.e("Not allowed to start from the background: $e")
        }
    }
}
