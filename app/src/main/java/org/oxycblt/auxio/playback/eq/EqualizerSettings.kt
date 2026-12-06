/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.eq

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Saved equalizer state. The audio thread reads this, so [version] bumps on every change. */
@Singleton
class EqualizerSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)

    @Volatile
    var version = 0
        private set

    var enabled: Boolean = prefs.getBoolean("enabled", false)
        set(value) {
            field = value
            prefs.edit().putBoolean("enabled", value).apply()
            version++
        }

    var preampDb: Float = prefs.getFloat("preamp", 0f)
        private set

    val gainsDb: FloatArray = FloatArray(BAND_COUNT) { prefs.getFloat("band$it", 0f) }

    var presetName: String? = prefs.getString("preset", "Flat")
        private set

    fun setBand(index: Int, db: Float) {
        gainsDb[index] = db
        presetName = null
        save()
    }

    fun setPreamp(db: Float) {
        preampDb = db
        save()
    }

    fun applyPreset(name: String) {
        val preset = PRESETS[name] ?: return
        preset.forEachIndexed { i, db -> gainsDb[i] = db }
        presetName = name
        save()
    }

    private fun save() {
        prefs
            .edit()
            .apply {
                putFloat("preamp", preampDb)
                gainsDb.forEachIndexed { i, db -> putFloat("band$i", db) }
                putString("preset", presetName)
            }
            .apply()
        version++
    }

    companion object {
        const val BAND_COUNT = 5
        val BAND_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
        const val MAX_DB = 12f
        val PRESETS =
            linkedMapOf(
                "Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f),
                "Bass boost" to floatArrayOf(6f, 4f, 0f, 0f, 0f),
                "Treble boost" to floatArrayOf(0f, 0f, 0f, 4f, 6f),
                "Vocal" to floatArrayOf(-2f, 0f, 3f, 3f, 0f),
                "Rock" to floatArrayOf(4f, 2f, -1f, 2f, 4f),
                "Pop" to floatArrayOf(-1f, 2f, 4f, 2f, -1f),
                "Classical" to floatArrayOf(3f, 2f, -1f, 2f, 3f),
                "Jazz" to floatArrayOf(3f, 1f, -1f, 1f, 3f),
                "Electronic" to floatArrayOf(5f, 2f, 0f, 2f, 5f),
                "Loudness" to floatArrayOf(6f, 3f, 0f, 3f, 6f),
            )
    }
}
