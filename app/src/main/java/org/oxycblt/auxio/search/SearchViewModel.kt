/*
 * Copyright (c) 2021 Auxio Project
 * SearchViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.oxycblt.auxio.R
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.lyrics.LyricsIndex
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.musikr.Library
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * An [ViewModel] that keeps performs search operations and tracks their results.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class SearchViewModel
@Inject
constructor(
    private val musicRepository: MusicRepository,
    private val searchEngine: SearchEngine,
    private val searchSettings: SearchSettings,
    private val playbackSettings: PlaybackSettings,
    private val lyricsIndex: LyricsIndex,
    @ApplicationContext private val context: Context,
) : ViewModel(), MusicRepository.UpdateListener {
    private var lastQuery: String? = null
    private var currentSearchJob: Job? = null

    /** The results of the last [search] call, if any. */
    val searchResults: StateFlow<SearchResults>
        field = MutableStateFlow(SearchResults())

    /** What was searched for lately, newest first. */
    val recents: StateFlow<List<String>>
        field = MutableStateFlow(searchSettings.recents)

    /** The [PlaySong] instructions to use when playing a [Song]. */
    val playWith
        get() = playbackSettings.playInListWith

    init {
        musicRepository.addUpdateListener(this)
    }

    override fun onCleared() {
        musicRepository.removeUpdateListener(this)
    }

    override fun onMusicChanges(changes: MusicRepository.Changes) {
        if (changes.deviceLibrary || changes.userLibrary) {
            L.d("Music changed, re-searching library")
            search(lastQuery)
        }
    }

    /**
     * Asynchronously search the music library. Results will be pushed to [searchResults]. Will
     * cancel any previous search operations started prior.
     *
     * @param query The query to search the music library for.
     */
    fun search(query: String?) {
        // Cancel the previous background search.
        currentSearchJob?.cancel()
        lastQuery = query

        val library = musicRepository.library
        if (query.isNullOrEmpty() || library == null) {
            L.d("Cannot search for the current query, aborting")
            searchResults.value = SearchResults()
            return
        }

        // Searching is time-consuming, so do it in the background.
        L.d("Searching music library for $query")
        currentSearchJob =
            viewModelScope.launch(Dispatchers.Default) {
                // Typing fast only searches once the keys settle
                delay(SEARCH_DEBOUNCE_MS)
                searchResults.value = searchImpl(library, query).also { yield() }
            }
    }

    private suspend fun searchImpl(library: Library, query: String): SearchResults {
        // Hidden types and options are turned off entirely
        val enabled: Set<MusicType> =
            LayoutArea.SEARCH_TYPES.shown(context).mapTo(mutableSetOf()) {
                MusicType.valueOf(it.uppercase())
            }
        val filters: Set<MusicType> = searchSettings.filters.intersect(enabled).ifEmpty { enabled }
        val options: List<String> = LayoutArea.SEARCH_OPTIONS.shown(context)

        val items =
            SearchEngine.Items(
                songs = if (MusicType.SONGS in filters) library.songs else null,
                albums = if (MusicType.ALBUMS in filters) library.albums else null,
                artists = if (MusicType.ARTISTS in filters) library.artists else null,
                genres = if (MusicType.GENRES in filters) library.genres else null,
                playlists = if (MusicType.PLAYLISTS in filters) library.playlists else null,
            )

        val lyrics: Boolean = searchSettings.lyrics && "lyrics" in options
        if (lyrics) lyricsIndex.start(library.songs)
        val fuzzy: Boolean = searchSettings.fuzzy && "fuzzy" in options
        val results = searchEngine.search(items, query, fuzzy, lyrics)
        val matches: Map<Music, SearchEngine.Match> = results.matches

        val shown: List<Item> = buildList {
            for (key in LayoutArea.SEARCH_RESULTS.shown(context)) {
                val section: Pair<Int, List<Item>?> =
                    when (key) {
                        "artists" ->
                            R.string.lbl_artists to
                                results.artists?.let { SORT.artists(it).closestFirst(matches) }
                        "albums" ->
                            R.string.lbl_albums to
                                results.albums?.let { SORT.albums(it).closestFirst(matches) }
                        "playlists" ->
                            R.string.lbl_playlists to
                                results.playlists?.let { SORT.playlists(it).closestFirst(matches) }
                        "genres" ->
                            R.string.lbl_genres to
                                results.genres?.let { SORT.genres(it).closestFirst(matches) }
                        else ->
                            R.string.lbl_songs to
                                results.songs?.let { SORT.songs(it).closestFirst(matches) }
                    }
                val found: List<Item> = section.second ?: continue
                val header = BasicHeader(section.first)
                if (isNotEmpty()) add(PlainDivider(header))
                add(header)
                addAll(found)
            }
        }
        // Without fuzzy search only the lyrics can be a partial match
        return SearchResults(
            shown,
            if (fuzzy) matches else matches.filterValues { it.where == SearchEngine.Where.LYRICS },
        )
    }

    /** Puts [query] on top of the recent searches. */
    fun addRecent(query: String?) {
        val clean: String = query?.trim().orEmpty()
        if (clean.isEmpty()) return
        setRecents(
            (listOf(clean) + recents.value.filterNot { it.equals(clean, ignoreCase = true) }).take(
                MAX_RECENTS,
            ),
        )
    }

    fun removeRecent(query: String) = setRecents(recents.value - query)

    fun clearRecents() = setRecents(listOf())

    private fun setRecents(recents: List<String>) {
        searchSettings.recents = recents
        this.recents.value = recents
    }

    /** Whether search tolerates typos. */
    val fuzzy: Boolean
        get() = searchSettings.fuzzy

    fun updateFuzzy(fuzzy: Boolean) {
        searchSettings.fuzzy = fuzzy
        search(lastQuery)
    }

    /** Whether songs also match on their lyrics. */
    val lyrics: Boolean
        get() = searchSettings.lyrics

    fun updateLyrics(lyrics: Boolean) {
        searchSettings.lyrics = lyrics
        search(lastQuery)
    }

    /** The current filters used for search. */
    val filters: Set<MusicType>
        get() = searchSettings.filters

    /**
     * Update the filters used by search. Will trigger a research.
     *
     * @param filters The new filters to use.
     */
    fun updateFilters(filters: Set<MusicType>) {
        searchSettings.filters = filters
        search(lastQuery)
    }

    private companion object {
        val SORT = Sort(Sort.Mode.ByName, Sort.Direction.ASCENDING)
    }
}

/** The list to show, and how close the items in it are. */
data class SearchResults(
    val items: List<Item> = listOf(),
    val matches: Map<Music, SearchEngine.Match> = emptyMap(),
)

private const val SEARCH_DEBOUNCE_MS = 100L
private const val MAX_RECENTS = 10
