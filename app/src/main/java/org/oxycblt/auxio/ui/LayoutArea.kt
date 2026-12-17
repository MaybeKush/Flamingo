/*
 * Copyright (c) 2026 Auxio Project
 * LayoutArea.kt is part of Auxio.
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
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import kotlin.math.min
import org.oxycblt.auxio.R

/** One thing in a customizable group, [section] is where it sits by default. */
class Choice(
    val key: String,
    @StringRes val labelRes: Int,
    val section: Int = 0,
    val locked: Boolean = false,
)

/**
 * Every group of buttons or options the user can reorder and hide. [sections] are the places a
 * choice can go, hidden ones go in one extra section after them.
 */
enum class LayoutArea(
    @StringRes val titleRes: Int,
    val sections: List<Int>,
    val choices: List<Choice>,
    val canHide: Boolean = true,
) {
    NAV(
        R.string.layout_nav,
        listOf(R.string.layout_shown),
        listOf(
            Choice("home", R.string.nav_home, locked = true),
            Choice("playlists", R.string.nav_playlists),
            Choice("search", R.string.nav_search),
            Choice("settings", R.string.nav_settings, locked = true),
        ),
    ),
    PLAYER(
        R.string.layout_player,
        listOf(
            R.string.layout_cover_left,
            R.string.layout_cover_right,
            R.string.layout_upper_left,
            R.string.layout_upper_right,
            R.string.layout_lower_left,
            R.string.layout_lower_right,
        ),
        listOf(
            Choice("rate", R.string.desc_rate),
            Choice("more", R.string.lbl_more, 1),
            Choice("eq", R.string.lbl_equalizer, 2),
            Choice("sleep", R.string.lbl_sleep_timer, 2),
            Choice("repeat", R.string.desc_change_repeat, 3),
            Choice("shuffle", R.string.desc_shuffle, 3),
            Choice("edit", R.string.lbl_edit_tags, 4),
            Choice("playlist", R.string.lbl_playlist_add, 4),
            Choice("lyrics", R.string.lbl_lyrics, 5),
            Choice("queue", R.string.lbl_queue, 5),
            // Past the last section, so it starts out hidden
            Choice("speed", R.string.lbl_speed, 6),
        ),
    ),
    SELECTION(
        R.string.layout_selection,
        listOf(R.string.layout_row_top, R.string.layout_row_bottom),
        listOf(
            Choice("playlist", R.string.lbl_playlist_add),
            Choice("add_queue", R.string.lbl_queue_pick),
            Choice("queue", R.string.lbl_queue_add),
            Choice("next", R.string.lbl_play_next),
            Choice("mix", R.string.lbl_mix_queue),
            Choice("art", R.string.lbl_set_cover, 1),
            Choice("tags", R.string.lbl_edit_tags, 1),
            Choice("rate", R.string.lbl_rate_selection, 1),
            Choice("delete", R.string.lbl_delete, 1),
            Choice("more", R.string.lbl_more, 1),
        ),
    ),
    QUEUE_SELECTION(
        R.string.layout_queue_selection,
        listOf(R.string.layout_shown),
        listOf(
            Choice("playlist", R.string.lbl_playlist_add),
            Choice("queue", R.string.lbl_queue_short),
            Choice("add", R.string.lbl_queue_add),
            Choice("next", R.string.lbl_play_next),
            Choice("remove", R.string.lbl_remove),
            Choice("shuffle", R.string.lbl_shuffle_selected),
        ),
    ),
    ACTION_ROW(
        R.string.layout_action_row,
        listOf(R.string.layout_shown),
        listOf(
            Choice("shuffle", R.string.desc_action_shuffle),
            Choice("play", R.string.desc_action_play),
            Choice("locate", R.string.desc_locate),
            Choice("search", R.string.desc_action_search),
            Choice("select", R.string.lbl_action_select),
            Choice("more", R.string.desc_action_more),
        ),
    ),
    HOME_MORE(
        R.string.layout_home_more,
        listOf(R.string.layout_shown),
        listOf(
            Choice("sort", R.string.lbl_sort),
            Choice("filter", R.string.lbl_filter_songs),
            Choice("reload", R.string.lbl_reload_music),
            Choice("settings", R.string.set_root_title, locked = true),
            Choice("about", R.string.lbl_about),
        ),
    ),
    HOME_CATEGORIES(
        R.string.layout_home_categories,
        listOf(R.string.layout_shown),
        listOf(
            Choice("ALL_SONGS", R.string.lbl_all_songs, locked = true),
            Choice("PLAYLISTS", R.string.lbl_playlists),
            Choice("FOLDERS", R.string.lbl_folders),
            Choice("MOST_PLAYED", R.string.lbl_most_played),
            Choice("RECENTLY_PLAYED", R.string.lbl_recently_played),
            Choice("RECENTLY_ADDED", R.string.lbl_recently_added),
            Choice("ALBUMS", R.string.lbl_albums),
            Choice("ARTISTS", R.string.lbl_artists),
            Choice("GENRES", R.string.lbl_genres),
        ),
    ),
    DETAIL(
        R.string.layout_detail,
        listOf(R.string.layout_left, R.string.layout_right),
        listOf(
            Choice("shuffle", R.string.lbl_shuffle),
            Choice("play", R.string.lbl_play),
            Choice("locate", R.string.desc_locate),
            Choice("search", R.string.layout_detail_search),
            Choice("more", R.string.lbl_more, 1),
        ),
    ),
    ARTIST_PAGE(
        R.string.layout_artist_page,
        listOf(R.string.layout_shown),
        // Section 1 is past the only section, so it starts out hidden
        listOf(Choice("albums", R.string.lbl_albums, 1)),
    ),
    LYRICS(
        R.string.layout_lyrics,
        listOf(R.string.layout_shown),
        listOf(
            Choice("search", R.string.lbl_lyrics_in_text),
            Choice("find", R.string.lbl_lyrics_manual),
            Choice("romanize", R.string.lbl_lyrics_romanize),
            Choice("offset", R.string.lbl_lyrics_offset),
            Choice("edit", R.string.lbl_lyrics_edit),
            Choice("browser", R.string.lbl_lyrics_browser),
        ),
    ),
    SEARCH_TYPES(
        R.string.layout_search_types,
        listOf(R.string.layout_shown),
        listOf(
            Choice("songs", R.string.lbl_songs, locked = true),
            Choice("albums", R.string.lbl_albums),
            Choice("artists", R.string.lbl_artists),
            Choice("genres", R.string.lbl_genres),
            Choice("playlists", R.string.lbl_playlists),
        ),
    ),
    SEARCH_OPTIONS(
        R.string.layout_search_options,
        listOf(R.string.layout_shown),
        listOf(
            Choice("fuzzy", R.string.lbl_fuzzy_search),
            Choice("lyrics", R.string.lbl_lyrics_search),
        ),
    ),
    SEARCH_RESULTS(
        R.string.layout_search_results,
        listOf(R.string.layout_shown),
        listOf(
            Choice("artists", R.string.lbl_artists),
            Choice("albums", R.string.lbl_albums),
            Choice("playlists", R.string.lbl_playlists),
            Choice("genres", R.string.lbl_genres),
            Choice("songs", R.string.lbl_songs),
        ),
        canHide = false,
    ),
    SONG_MENU(
        R.string.layout_song_menu,
        listOf(R.string.layout_shown),
        listOf(
            Choice("action_play_next", R.string.lbl_play_next),
            Choice("action_queue_add", R.string.lbl_queue_add),
            Choice("action_playlist_add", R.string.lbl_playlist_add),
            Choice("action_artist_details", R.string.lbl_artist_details),
            Choice("action_album_details", R.string.lbl_album_details),
            Choice("action_edit_tags", R.string.lbl_edit_tags),
            Choice("action_album_art", R.string.lbl_album_art),
        ),
    ),
    ALBUM_MENU(
        R.string.layout_album_menu,
        listOf(R.string.layout_shown),
        listOf(
            Choice("action_play", R.string.lbl_play),
            Choice("action_shuffle", R.string.lbl_shuffle),
            Choice("action_detail", R.string.lbl_parent_detail),
            Choice("action_play_next", R.string.lbl_play_next),
            Choice("action_queue_add", R.string.lbl_queue_add),
            Choice("action_playlist_add", R.string.lbl_playlist_add),
            Choice("action_artist_details", R.string.lbl_artist_details),
            Choice("action_share", R.string.lbl_share),
        ),
    ),
    PARENT_MENU(
        R.string.layout_parent_menu,
        listOf(R.string.layout_shown),
        listOf(
            Choice("action_play", R.string.lbl_play),
            Choice("action_shuffle", R.string.lbl_shuffle),
            Choice("action_detail", R.string.lbl_parent_detail),
            Choice("action_play_next", R.string.lbl_play_next),
            Choice("action_queue_add", R.string.lbl_queue_add),
            Choice("action_playlist_add", R.string.lbl_playlist_add),
            Choice("action_share", R.string.lbl_share),
        ),
    ),
    PLAYLIST_MENU(
        R.string.layout_playlist_menu,
        listOf(R.string.layout_shown),
        listOf(
            Choice("action_play", R.string.lbl_play),
            Choice("action_shuffle", R.string.lbl_shuffle),
            Choice("action_detail", R.string.lbl_parent_detail),
            Choice("action_play_next", R.string.lbl_play_next),
            Choice("action_queue_add", R.string.lbl_queue_add),
            Choice("action_rename", R.string.lbl_rename),
            Choice("action_import", R.string.lbl_import),
            Choice("action_export", R.string.lbl_export),
            Choice("action_delete", R.string.lbl_delete),
            Choice("action_album_art", R.string.lbl_album_art),
            Choice("action_share", R.string.lbl_share),
        ),
    ),
    SELECTION_MENU(
        R.string.layout_selection_menu,
        listOf(R.string.layout_shown),
        listOf(
            Choice("action_play", R.string.lbl_play),
            Choice("action_shuffle", R.string.lbl_shuffle),
            Choice("action_play_next", R.string.lbl_play_next),
            Choice("action_queue_add", R.string.lbl_queue_add),
            Choice("action_playlist_add", R.string.lbl_playlist_add),
            Choice("action_rate_selection", R.string.lbl_rate_selection),
            Choice("action_share", R.string.lbl_share),
        ),
    );

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("flamingo_layout", Context.MODE_PRIVATE)

    /** Keys per section, the last list holds the hidden ones. */
    fun load(context: Context): List<List<String>> {
        val result: List<MutableList<String>> = List(sections.size + 1) { mutableListOf() }
        val saved: List<String> = prefs(context).getString(name, null)?.split("|") ?: listOf()
        if (saved.size == result.size) {
            saved.forEachIndexed { i, keys ->
                keys.split(",").filterTo(result[i]) { key -> choices.any { it.key == key } }
            }
        }
        // Anything not saved yet goes where it is by default
        choices.forEachIndexed { order, choice ->
            if (result.any { choice.key in it }) return@forEachIndexed
            val section: MutableList<String> = result[choice.section]
            // Slots in ahead of whatever comes after it by default
            val next: Int = section.indexOfFirst { key ->
                choices.indexOfFirst { it.key == key } > order
            }
            section.add(if (next < 0) section.size else next, choice.key)
        }
        return result
    }

    fun save(context: Context, layout: List<List<String>>) {
        val value: String = layout.joinToString("|") { it.joinToString(",") }
        prefs(context).edit().putString(name, value).apply()
    }

    /** [first] and [second] trade places, hidden or not. */
    fun swap(context: Context, first: String, second: String) =
        save(
            context,
            load(context).map { keys ->
                keys.map {
                    when (it) {
                        first -> second
                        second -> first
                        else -> it
                    }
                }
            },
        )

    fun reset(context: Context) = prefs(context).edit().remove(name).apply()

    /** Everything that isn't hidden, in order. */
    fun shown(context: Context): List<String> = load(context).dropLast(1).flatten()

    /** [items] without the hidden ones, in the user's order. Unknown ones stay at the end. */
    fun <T> order(context: Context, items: List<T>, key: (T) -> String): List<T> {
        val layout: List<List<String>> = load(context)
        val shown: List<String> = layout.dropLast(1).flatten()
        return items
            .filter { key(it) !in layout.last() }
            .sortedBy {
                val index: Int = shown.indexOf(key(it))
                if (index < 0) shown.size else index
            }
    }

    /** Moves the views into their rows, one row per section. Hidden ones are left out. */
    fun arrange(context: Context, views: Map<String, View>, vararg rows: ViewGroup) {
        val layout: List<List<String>> = load(context)
        views.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        rows.forEachIndexed { i, row ->
            layout[i].forEach { key -> views[key]?.let { row.addView(it) } }
        }
    }
}

/** Narrows the buttons of a crowded line so none of them fall off the screen. */
fun fitButtons(widthDp: Int, spareDp: Int, vararg rows: ViewGroup) {
    val count: Int = rows.sumOf { it.childCount }
    if (count == 0) return
    val resources = rows[0].resources
    val dp: Float = resources.displayMetrics.density
    val room: Int = ((resources.configuration.screenWidthDp - spareDp) * dp / count).toInt()
    for (row in rows) {
        for (child in row.children) {
            child.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                width = min((widthDp * dp).toInt(), room - marginStart - marginEnd)
            }
        }
    }
}
