/*
 * Copyright (c) 2026 Auxio Project
 * PixelResources.kt is part of Auxio.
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

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.preference.PreferenceManager
import org.oxycblt.auxio.R

val PIXEL_ICONS: Map<Int, Int> =
    mapOf(
        R.drawable.ic_play_24 to R.drawable.ic_px_play_24,
        R.drawable.ic_pause_24 to R.drawable.ic_px_pause_24,
        R.drawable.ic_pause_48 to R.drawable.ic_px_pause_48,
        R.drawable.ic_skip_next_24 to R.drawable.ic_px_skip_next_24,
        R.drawable.ic_skip_next_40 to R.drawable.ic_px_skip_next_40,
        R.drawable.ic_skip_prev_24 to R.drawable.ic_px_skip_prev_24,
        R.drawable.ic_skip_prev_40 to R.drawable.ic_px_skip_prev_40,
        R.drawable.ic_fast_forward_24 to R.drawable.ic_px_fast_forward_24,
        R.drawable.ic_fast_rewind_24 to R.drawable.ic_px_fast_rewind_24,
        R.drawable.ic_shuffle_on_24 to R.drawable.ic_px_shuffle_on_24,
        R.drawable.ic_shuffle_off_24 to R.drawable.ic_px_shuffle_off_24,
        R.drawable.ic_repeat_on_24 to R.drawable.ic_px_repeat_on_24,
        R.drawable.ic_repeat_off_24 to R.drawable.ic_px_repeat_off_24,
        R.drawable.ic_repeat_one_24 to R.drawable.ic_px_repeat_one_24,
        R.drawable.ic_search_24 to R.drawable.ic_px_search_24,
        R.drawable.ic_more_vert_24 to R.drawable.ic_px_more_vert_24,
        R.drawable.ic_more_24 to R.drawable.ic_px_more_24,
        R.drawable.ic_settings_24 to R.drawable.ic_px_settings_24,
        R.drawable.ic_add_24 to R.drawable.ic_px_add_24,
        R.drawable.ic_close_24 to R.drawable.ic_px_close_24,
        R.drawable.ic_check_24 to R.drawable.ic_px_check_24,
        R.drawable.ic_check_20 to R.drawable.ic_px_check_20,
        R.drawable.ic_back_24 to R.drawable.ic_px_back_24,
        R.drawable.ic_down_24 to R.drawable.ic_px_down_24,
        R.drawable.ic_home_24 to R.drawable.ic_px_home_24,
        R.drawable.ic_song_24 to R.drawable.ic_px_song_24,
        R.drawable.ic_song_48 to R.drawable.ic_px_song_48,
        R.drawable.ic_album_24 to R.drawable.ic_px_album_24,
        R.drawable.ic_album_48 to R.drawable.ic_px_album_48,
        R.drawable.ic_person_24 to R.drawable.ic_px_person_24,
        R.drawable.ic_artist_24 to R.drawable.ic_px_artist_24,
        R.drawable.ic_artist_48 to R.drawable.ic_px_artist_48,
        R.drawable.ic_genre_24 to R.drawable.ic_px_genre_24,
        R.drawable.ic_genre_48 to R.drawable.ic_px_genre_48,
        R.drawable.ic_playlist_24 to R.drawable.ic_px_playlist_24,
        R.drawable.ic_playlist_48 to R.drawable.ic_px_playlist_48,
        R.drawable.ic_playlist_add_24 to R.drawable.ic_px_playlist_add_24,
        R.drawable.ic_queue_24 to R.drawable.ic_px_queue_24,
        R.drawable.ic_queue_add_24 to R.drawable.ic_px_queue_add_24,
        R.drawable.ic_queue_remove_24 to R.drawable.ic_px_queue_remove_24,
        R.drawable.ic_play_next_24 to R.drawable.ic_px_play_next_24,
        R.drawable.ic_folder_24 to R.drawable.ic_px_folder_24,
        R.drawable.ic_star_24 to R.drawable.ic_px_star_24,
        R.drawable.ic_star_filled_24 to R.drawable.ic_px_star_filled_24,
        R.drawable.ic_delete_24 to R.drawable.ic_px_delete_24,
        R.drawable.ic_edit_24 to R.drawable.ic_px_edit_24,
        R.drawable.ic_share_24 to R.drawable.ic_px_share_24,
        R.drawable.ic_sort_24 to R.drawable.ic_px_sort_24,
        R.drawable.ic_filter_24 to R.drawable.ic_px_filter_24,
        R.drawable.ic_timer_24 to R.drawable.ic_px_timer_24,
        R.drawable.ic_time_24 to R.drawable.ic_px_time_24,
        R.drawable.ic_speed_24 to R.drawable.ic_px_speed_24,
        R.drawable.ic_lyrics_24 to R.drawable.ic_px_lyrics_24,
        R.drawable.ic_handle_24 to R.drawable.ic_px_handle_24,
        R.drawable.ic_about_24 to R.drawable.ic_px_about_24,
        R.drawable.ic_details_24 to R.drawable.ic_px_details_24,
        R.drawable.ic_save_24 to R.drawable.ic_px_save_24,
        R.drawable.ic_image_24 to R.drawable.ic_px_image_24,
        R.drawable.ic_normalized_24 to R.drawable.ic_px_normalized_24,
        R.drawable.ic_waveform_24 to R.drawable.ic_px_waveform_24,
        R.drawable.ic_stop_one_24 to R.drawable.ic_px_stop_one_24,
        R.drawable.ic_stop_next_24 to R.drawable.ic_px_stop_next_24,
        R.drawable.ic_arrow_next_24 to R.drawable.ic_px_arrow_next_24,
        R.drawable.ic_repeat_all_next_24 to R.drawable.ic_px_repeat_all_next_24,
        R.drawable.sel_playing_state_24 to R.drawable.px_sel_playing_state_24,
        // Both states look the same, a selector loses the pink tint after its first draw
        R.drawable.sel_shuffle_state_24 to R.drawable.ic_px_shuffle_off_24,
    )

/** Asked before the theme exists, so it reads the setting itself. */
fun isRetroPicked(context: Context, resources: Resources): Boolean =
    PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        .getInt(resources.getString(R.string.set_key_style), 0) ==
        resources.getInteger(R.integer.style_retro)

/**
 * Hands out the pixel version of an icon wherever the normal one is asked for, so no layout or menu
 * has to know about the theme.
 */
@Suppress("DEPRECATION")
class PixelResources(base: Resources) :
    Resources(base.assets, base.displayMetrics, base.configuration) {
    override fun getDrawable(id: Int, theme: Theme?): Drawable {
        val pixel: Int = PIXEL_ICONS[id] ?: return super.getDrawable(id, theme)
        return OutlinedIcon(super.getDrawable(pixel, theme), getColor(R.color.retro_outline, theme))
    }
}
