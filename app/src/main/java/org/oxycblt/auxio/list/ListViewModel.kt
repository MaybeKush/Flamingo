/*
 * Copyright (c) 2023 Auxio Project
 * ListViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list

import androidx.annotation.MenuRes
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.ui.HeroSource
import org.oxycblt.auxio.util.Event
import org.oxycblt.auxio.util.MutableEvent
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewModel] that orchestrates menu dialogs and selection state.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class ListViewModel
@Inject
constructor(private val listSettings: ListSettings, private val musicRepository: MusicRepository) :
    ViewModel(), MusicRepository.UpdateListener {
    /** The currently selected items. These are ordered in earliest selected and latest selected. */
    val selected: StateFlow<List<Music>>
        field = MutableStateFlow(listOf<Music>())

    /** Select mode opened by the button, which stays up with nothing picked. */
    val picking: StateFlow<Boolean>
        field = MutableStateFlow(false)

    /** Whether tapping an item picks it. */
    val isSelecting: Boolean
        get() = picking.value || selected.value.isNotEmpty()

    private val _menu = MutableEvent<Menu>()
    /**
     * A [Menu] command that is awaiting a view capable of responding to it. Null if none currently.
     */
    val menu: Event<Menu> = _menu

    init {
        musicRepository.addUpdateListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        val library = musicRepository.library ?: return
        // Sanitize the selection to remove items that no longer exist and thus
        // won't appear in any list.
        selected.value =
            selected.value.mapNotNull {
                when (it) {
                    is Song -> library.findSong(it.uid)
                    is Album -> library.findAlbum(it.uid)
                    is Artist -> library.findArtist(it.uid)
                    is Genre -> library.findGenre(it.uid)
                    is Playlist -> library.findPlaylist(it.uid)
                }
            }
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
    }

    /**
     * Select a new [Music] item. If this item is already within the selected items, the item will
     * be removed. Otherwise, it will be added.
     *
     * @param music The [Music] item to select.
     */
    fun select(music: Music) {
        if (music is MusicParent && music.songs.isEmpty()) {
            L.d("Cannot select empty parent, ignoring operation")
            return
        }

        val selected = selected.value.toMutableList()
        if (!selected.remove(music)) {
            L.d("Adding $music to selection")
            selected.add(music)
        } else {
            L.d("Removed $music from selection")
        }

        this.selected.value = selected
    }

    /**
     * Long-press range select: everything between the last selected item and [to] gets selected, or
     * unselected if [to] was already selected.
     */
    fun selectRange(items: List<Music>, to: Music) {
        val anchor: Music? = selected.value.lastOrNull()
        val from: Int = items.indexOf(anchor)
        val end: Int = items.indexOf(to)
        if (anchor == null || from == -1 || end == -1) {
            select(to)
            return
        }

        val range: List<Music> =
            items.subList(minOf(from, end), maxOf(from, end) + 1).filter {
                it !is MusicParent || it.songs.isNotEmpty()
            }
        val next: MutableList<Music> = selected.value.toMutableList()
        if (next.contains(to)) next.removeAll(range.toSet())
        else range.forEach { if (!next.contains(it)) next.add(it) }
        selected.value = next
    }

    /** Set by the row that was tapped, picked up by the page it opens. */
    // Redone from how it was right after the hold, so dragging back undoes itself
    fun selectDrag(
        items: List<Music>,
        base: List<Music>,
        held: Music,
        to: Music,
        adding: Boolean,
    ) {
        val from: Int = items.indexOf(held)
        val end: Int = items.indexOf(to)
        if (from == -1 || end == -1) return
        if (from == end) {
            selected.value = base
            return
        }

        val range: List<Music> =
            items.subList(minOf(from, end), maxOf(from, end) + 1).filter {
                it !is MusicParent || it.songs.isNotEmpty()
            }
        val had: Set<Music> = base.toHashSet()
        selected.value =
            when {
                !adding -> base - range.toSet()
                // Stays in list order, they play in the order they're picked
                base.lastOrNull() == held ->
                    base.dropLast(1) + range.filter { it == held || it !in had }
                else -> base + range.filter { it !in had }
            }
    }

    var hero: HeroSource? = null

    /** What the visible list can select all of, set by the list fragment that is on screen. */
    var selectableItems: (() -> List<Music>)? = null

    /** Open select mode without picking anything. */
    fun startSelecting() {
        picking.value = true
    }

    /** Select everything in [items], or clear the selection if it's already full. */
    fun selectAll(items: List<Music>) {
        selected.value = if (selected.value.size == items.size) listOf() else items.toList()
    }

    /** How many items the visible list can select, for the "x / y selected" line. */
    fun selectableCount(): Int =
        selectableItems?.invoke()?.count { it !is MusicParent || it.songs.isNotEmpty() } ?: 0

    /** Select everything on the visible list, or clear if it's already all selected. */
    fun selectAllShown() {
        val items: List<Music> = selectableItems?.invoke() ?: return
        selectAll(items.filter { it !is MusicParent || it.songs.isNotEmpty() })
    }

    /**
     * Clear the current selection and return it.
     *
     * @return A list of [Song]s collated from each item selected.
     */
    fun peekSelection() =
        selected.value.flatMap {
            when (it) {
                is Song -> listOf(it)
                is Album -> listSettings.albumSongSort.songs(it.songs)
                is Artist -> listSettings.artistSongSort.songs(it.songs)
                is Genre -> listSettings.genreSongSort.songs(it.songs)
                is Playlist -> it.songs
            }
        }

    /**
     * Clear the current selection and return it.
     *
     * @return A list of [Song]s collated from each item selected.
     */
    fun takeSelection(): List<Song> {
        L.d("Taking selection")
        return peekSelection().also {
            picking.value = false
            selected.value = listOf()
        }
    }

    /**
     * Clear the current selection.
     *
     * @return true if select mode was on, false otherwise.
     */
    fun dropSelection(): Boolean {
        L.d("Dropping selection [empty=${selected.value.isEmpty()}]")
        return isSelecting.also {
            picking.value = false
            selected.value = listOf()
        }
    }

    /**
     * Open a menu for a [Song]. This is not a popup menu, instead actually a dialog of menu options
     * with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param song The [Song] to show.
     * @param playWith A [PlaySong] command to give context to what "Play" and "Shuffle" actions
     *   should do.
     */
    fun openMenu(@MenuRes menuRes: Int, song: Song, playWith: PlaySong) {
        L.d("Opening menu for $song")
        openImpl(Menu.ForSong(menuRes, song, playWith))
    }

    /**
     * Open a menu for a [Album]. This is not a popup menu, instead actually a dialog of menu
     * options with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param album The [Album] to show.
     */
    fun openMenu(@MenuRes menuRes: Int, album: Album) {
        L.d("Opening menu for $album")
        openImpl(Menu.ForAlbum(menuRes, album))
    }

    /**
     * Open a menu for a [Artist]. This is not a popup menu, instead actually a dialog of menu
     * options with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param artist The [Artist] to show.
     */
    fun openMenu(@MenuRes menuRes: Int, artist: Artist) {
        L.d("Opening menu for $artist")
        openImpl(Menu.ForArtist(menuRes, artist))
    }

    /**
     * Open a menu for a [Genre]. This is not a popup menu, instead actually a dialog of menu
     * options with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param genre The [Genre] to show.
     */
    fun openMenu(@MenuRes menuRes: Int, genre: Genre) {
        L.d("Opening menu for $genre")
        openImpl(Menu.ForGenre(menuRes, genre))
    }

    /**
     * Open a menu for a [Playlist]. This is not a popup menu, instead actually a dialog of menu
     * options with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param playlist The [Playlist] to show.
     */
    fun openMenu(@MenuRes menuRes: Int, playlist: Playlist) {
        L.d("Opening menu for $playlist")
        openImpl(Menu.ForPlaylist(menuRes, playlist))
    }

    /**
     * Open a menu for a [Song] selection. This is not a popup menu, instead actually a dialog of
     * menu options with additional information.
     *
     * @param menuRes The resource of the menu to use.
     * @param songs The [Song] selection to show.
     */
    fun openMenu(@MenuRes menuRes: Int, songs: List<Song>) {
        L.d("Opening menu for ${songs.size} songs")
        openImpl(Menu.ForSelection(menuRes, songs))
    }

    private fun openImpl(menu: Menu) {
        val existing = _menu.flow.value
        if (existing != null) {
            L.w("Already opening $existing, ignoring $menu")
            return
        }
        _menu.put(menu)
    }
}
