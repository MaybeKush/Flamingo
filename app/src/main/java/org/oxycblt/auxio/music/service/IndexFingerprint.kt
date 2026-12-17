/*
 * Copyright (c) 2026 Auxio Project
 * IndexFingerprint.kt is part of Auxio.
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import org.oxycblt.auxio.music.MusicSettings
import org.oxycblt.auxio.music.locations.LocationMode
import org.oxycblt.musikr.fs.FS
import org.oxycblt.musikr.fs.mediastore.MediaStore
import org.oxycblt.musikr.fs.saf.SAF

/**
 * What the audio on the device looked like at the last good index, kept across restarts. Shared by
 * the music service and the background job, so both skip work when nothing changed.
 */
class IndexFingerprint(context: Context, private val musicSettings: MusicSettings) {
    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The source the library is loaded from right now. */
    fun fs(): FS =
        when (musicSettings.locationMode) {
            LocationMode.MEDIA_STORE -> MediaStore.from(appContext, musicSettings.mediaStoreQuery)
            LocationMode.SAF -> SAF.from(appContext, musicSettings.safQuery)
        }

    /** Null if it can't be told, assume something changed then. */
    suspend fun read(): String? = fs().fingerprint()

    // Reads until two in a row match, so a copy still going isn't indexed half way and again

    suspend fun settled(): String? {
        var last: String? = read()
        repeat(SETTLE_ROUNDS) {
            delay(SETTLE_MS)
            val now: String? = read()
            if (now == last) return now
            last = now
        }
        return last
    }

    fun saved(): String? = prefs.getString(KEY, null)

    fun save(fingerprint: String?) {
        prefs.edit().apply {
            if (fingerprint != null) putString(KEY, fingerprint) else remove(KEY)
            apply()
        }
    }

    companion object {
        const val FILE = "flamingo_index_state"
        const val LAST_CHECK = "last_check"
        private const val KEY = "fingerprint"
        private const val SETTLE_MS = 1500L
        private const val SETTLE_ROUNDS = 6

        /** Leaves a line about the latest check, for the status in the error log. */
        fun note(context: Context, result: String) {
            val time: String = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            context.applicationContext
                .getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit()
                .putString(LAST_CHECK, "$time $result")
                .apply()
        }
    }
}
