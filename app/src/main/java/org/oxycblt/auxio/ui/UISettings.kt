/*
 * Copyright (c) 2023 Auxio Project
 * UISettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.settings.Settings
import org.oxycblt.auxio.ui.accent.Accent
import timber.log.Timber as L

/**
 * User configuration for the general app UI.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
interface UISettings : Settings<UISettings.Listener> {
    /** The current theme. Represented by the AppCompatDelegate constants. */
    val theme: Int
    /** Whether to use a black background when a dark theme is currently used. */
    val useBlackTheme: Boolean
    /** The current [Accent] (Color Scheme). */
    var accent: Accent
    /** Whether to round additional UI elements that require album covers to be rounded. */
    val roundMode: Boolean
    /** Size of the touch dead space along the left, right and bottom edges, 0 is off. */
    var edgeDeadSpaceDp: Int

    /** The picked theme, one of the style_ integers. */
    val style: Int

    /** Whether the player cover runs edge to edge instead of framed with round corners. */
    val fullCover: Boolean

    /** Retro's UI sound loudness, 0 to 2. */
    var sfxStrength: Float

    /** Whether acrylic colors the whole app after the playing song, not just the player. */
    val acrylicFollow: Boolean

    interface Listener {
        /** Called when [roundMode] changes. */
        fun onRoundModeChanged()
    }
}

// Only tall phone screens have room for a screen wide cover above the controls
fun UISettings.edgeToEdgeCover(resources: Resources): Boolean {
    val config: Configuration = resources.configuration
    if (!fullCover || config.screenWidthDp >= 600) return false
    // Retro keeps the cover in its pixel frame
    if (style == resources.getInteger(R.integer.style_retro)) return false
    return config.screenHeightDp * 2 >= config.screenWidthDp * 3
}

class UISettingsImpl @Inject constructor(@ApplicationContext context: Context) :
    Settings.Impl<UISettings.Listener>(context), UISettings {
    override val theme: Int
        get() =
            sharedPreferences.getInt(
                getString(R.string.set_key_theme),
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            )

    override val useBlackTheme: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_black_theme), false)

    override var accent: Accent
        get() =
            Accent.from(
                sharedPreferences.getInt(getString(R.string.set_key_accent), Accent.DEFAULT),
            )
        set(value) {
            sharedPreferences.edit {
                putInt(getString(R.string.set_key_accent), value.index)
                apply()
            }
        }

    // No switch for it anymore, an old saved off would be stuck
    override val roundMode: Boolean
        get() = true

    override val style: Int
        get() = sharedPreferences.getInt(getString(R.string.set_key_style), 0)

    override val fullCover: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_full_cover), true)

    override val acrylicFollow: Boolean
        get() = sharedPreferences.getBoolean(getString(R.string.set_key_acrylic_follow), false)

    override var sfxStrength: Float
        get() = sharedPreferences.getFloat(getString(R.string.set_key_sfx_strength), 1f)
        set(value) {
            sharedPreferences.edit {
                putFloat(getString(R.string.set_key_sfx_strength), value)
                apply()
            }
        }

    override var edgeDeadSpaceDp: Int
        get() = sharedPreferences.getInt(getString(R.string.set_key_edge_dead_space), 10)
        set(value) {
            sharedPreferences.edit {
                putInt(getString(R.string.set_key_edge_dead_space), value)
                apply()
            }
        }

    // Called on startup, nothing old to move over
    override fun migrate() {}

    override fun onSettingChanged(key: String, listener: UISettings.Listener) {
        if (key == getString(R.string.set_key_round_mode)) {
            L.d("Dispatching round mode setting change")
            listener.onRoundModeChanged()
        }
    }
}
