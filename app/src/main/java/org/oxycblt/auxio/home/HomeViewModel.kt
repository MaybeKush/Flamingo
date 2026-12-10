/*
 * Copyright (c) 2021 Auxio Project
 * HomeViewModel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.oxycblt.auxio.list.ListSettings
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.playback.PlaySong
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.search.songsMatching
import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.StatsRepository
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.util.Event
import org.oxycblt.auxio.util.MutableEvent
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * The ViewModel for managing the tab data and lists of the home view.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@HiltViewModel
class HomeViewModel
@Inject
constructor(
    private val listSettings: ListSettings,
    private val playbackSettings: PlaybackSettings,
    homeGeneratorFactory: HomeGenerator.Factory,
    private val statsRepository: StatsRepository,
    private val homeSettings: HomeSettings,
) : ViewModel(), HomeGenerator.Invalidator, HomeSettings.Listener {
    /** Ratings, play counts and last played times by song key. */
    val stats: StateFlow<Map<String, SongStats>> = statsRepository.stats

    /** A list of [Song]s, sorted by the preferred [Sort], to be shown in the home view. */
    val songList: StateFlow<List<Song>>
        field = MutableStateFlow(listOf<Song>())

    /** Instructions for how to update [songList] in the UI. */
    val songInstructions: Event<UpdateInstructions>
        field = MutableEvent<UpdateInstructions>()

    var songFilter = SongFilter()
        private set

    /** A sort that only the current category uses, never saved. */
    private var __songSortOverride: Sort? = homeSettings.homeCategory?.sort()
    private var __folder: String? = homePlace().folder

    /** The current [Sort] used for [songList]. */
    val songSort: Sort
        get() = __songSortOverride ?: listSettings.songSort

    /** The [PlaySong] instructions to use when playing a [Song]. */
    val playWith: PlaySong
        get() {
            val with: PlaySong = playbackSettings.playInListWith
            // "All songs" means all of the folder in there
            return if (with == PlaySong.FromAll && __folder != null) PlaySong.FromFolder else with
        }

    /** Whether [songList] is sorted or narrowed down in a way only this page knows about. */
    val playsShownList: Boolean
        get() {
            val with: PlaySong = playWith
            if (with != PlaySong.FromAll && with != PlaySong.FromFolder) return false
            return __songSortOverride != null || songFilter.isActive
        }

    /** A list of [Album]s, sorted by the preferred [Sort], to be shown in the home view. */
    val albumList: StateFlow<List<Album>>
        field = MutableStateFlow(listOf<Album>())

    /** Instructions for how to update [albumList] in the UI. */
    val albumInstructions: Event<UpdateInstructions>
        field = MutableEvent<UpdateInstructions>()

    /** The current [Sort] used for [albumList]. */
    val albumSort: Sort
        get() = listSettings.albumSort

    /** Set the rating of a [Song], 0 clears it. */
    fun rate(song: Song, rating: Int) = statsRepository.rate(song.statsKey(), rating)

    /** The rating all [songs] share, 0 if they differ. */
    fun commonRating(songs: List<Song>): Int =
        songs.map { stats.value[it.statsKey()]?.rating ?: 0 }.distinct().singleOrNull() ?: 0

    /** Set the rating of many [Song]s at once, 0 clears it. */
    fun rateAll(songs: List<Song>, rating: Int) =
        statsRepository.rateAll(songs.map { it.statsKey() }, rating)

    private val _artistList = MutableStateFlow(listOf<Artist>())
    /**
     * A list of [Artist]s, sorted by the preferred [Sort], to be shown in the home view. Note that
     * if "Hide collaborators" is on, this list will not include collaborator [Artist]s.
     */
    val artistList: MutableStateFlow<List<Artist>>
        get() = _artistList

    /** Instructions for how to update [artistList] in the UI. */
    val artistInstructions: Event<UpdateInstructions>
        field = MutableEvent<UpdateInstructions>()

    /** The current [Sort] used for [artistList]. */
    val artistSort: Sort
        get() = listSettings.artistSort

    /** A list of [Genre]s, sorted by the preferred [Sort], to be shown in the home view. */
    val genreList: StateFlow<List<Genre>>
        field = MutableStateFlow(listOf<Genre>())

    /** Instructions for how to update [genreList] in the UI. */
    val genreInstructions: Event<UpdateInstructions>
        field = MutableEvent<UpdateInstructions>()

    /** The current [Sort] used for [genreList]. */
    val genreSort: Sort
        get() = listSettings.genreSort

    /** A list of [Playlist]s, sorted by the preferred [Sort], to be shown in the home view. */
    val playlistList: StateFlow<List<Playlist>>
        field = MutableStateFlow(listOf<Playlist>())

    val empty: StateFlow<Boolean>
        field = MutableStateFlow(false)

    /**
     * What the playlist page or folder on screen is filtered by, null while its search is closed.
     */
    val listQuery: StateFlow<String?>
        field = MutableStateFlow<String?>(null)

    fun searchList(query: String?) {
        listQuery.value = query
    }

    /** Instructions for how to update [genreList] in the UI. */
    val playlistInstructions: Event<UpdateInstructions>
        field = MutableEvent<UpdateInstructions>()

    /** The current [Sort] used for [genreList]. */
    val playlistSort: Sort
        get() = listSettings.playlistSort

    private val homeGenerator = homeGeneratorFactory.create(this)

    private val _currentTabType = MutableStateFlow(MusicType.SONGS)
    /** The [MusicType] of the list currently shown. */
    val currentTabType: StateFlow<MusicType> = _currentTabType

    private val _place = MutableStateFlow(homePlace())
    /** What the Home page is showing. */
    val place: StateFlow<HomePlace> = _place

    /** Every folder with songs in it. */
    val folders: StateFlow<List<Folder>>
        field = MutableStateFlow(listOf<Folder>())

    /** Show a category on the Home page, null shows the overview. */
    fun showCategory(category: HomeCategory?) {
        show(HomePlace(category))
    }

    fun showFolder(key: String) {
        show(HomePlace(HomeCategory.FOLDERS, key))
    }

    private fun show(target: HomePlace) {
        if (target == _place.value) return
        val back: Boolean =
            target.category == null || (target.folder == null && _place.value.folder != null)
        RetroSfx.play(if (back) Sfx.TRANSITION_BACK else Sfx.TRANSITION)
        listQuery.value = null
        val sort: Sort? = target.category?.sort()
        if (sort != __songSortOverride || target.folder != __folder) {
            __songSortOverride = sort
            __folder = target.folder
            invalidateMusic(MusicType.SONGS, UpdateInstructions.Replace(0))
        }
        _place.value = target
    }

    /** [songList], narrowed down if the folder on screen is being searched. */
    fun shownSongs(context: Context): List<Song> {
        val query: String? = listQuery.value
        if (query == null || __folder == null) return songList.value
        return songList.value.songsMatching(context, query)
    }

    /** The folder [queue] was made from, null if it isn't exactly one. */
    fun folderOfQueue(queue: List<Song>): String? {
        val key: String = queue.firstOrNull()?.folderKey() ?: return null
        val folder: Folder = folders.value.find { it.key == key } ?: return null
        // With only one folder that's just All songs
        if (folders.value.size == 1 || folder.count != queue.size) return null
        return key.takeIf { queue.all { it.folderKey() == key } }
    }

    private fun homePlace(): HomePlace {
        val category: HomeCategory? = homeSettings.homeCategory
        return HomePlace(
            category,
            homeSettings.homeFolder.takeIf { category == HomeCategory.FOLDERS },
        )
    }

    /** Show whatever the home button is set to. */
    fun showHome() {
        show(homePlace())
    }

    override fun onHomeCategoryChanged() {
        showHome()
    }

    val homeCategory: HomeCategory?
        get() = homeSettings.homeCategory

    val homeFolder: String?
        get() = homeSettings.homeFolder

    fun setHome(category: HomeCategory?, folder: String?) {
        homeSettings.setHome(category, folder)
    }

    /** Asks to switch over to the Playlists page. */
    val playlistsRequest: Event<Unit>
        field = MutableEvent<Unit>()

    fun requestPlaylists() {
        playlistsRequest.put(Unit)
    }

    /** Asks to switch over to the Home page's overview. */
    val libraryRequest: Event<Unit>
        field = MutableEvent<Unit>()

    fun requestLibrary() {
        libraryRequest.put(Unit)
    }

    private val _actionRequest = MutableStateFlow(0)

    val actionRequest: StateFlow<Int> = _actionRequest

    fun requestAction(id: Int) {
        _actionRequest.value = id
    }

    fun consumeAction() {
        _actionRequest.value = 0
    }

    private val _locateRequest = MutableStateFlow(0L)
    /** When the user last asked lists to scroll to the playing song, in elapsedRealtime ms. */
    val locateRequest: StateFlow<Long> = _locateRequest

    /** Whether the last locate request found the song in the page that was open. */
    var locateFound = false
        private set

    fun requestLocate() {
        locateFound = false
        _locateRequest.value = SystemClock.elapsedRealtime()
    }

    fun reportLocated() {
        locateFound = true
    }

    val sourceRequest: Event<SourceTarget>
        field = MutableEvent<SourceTarget>()

    fun requestSource(target: SourceTarget) {
        sourceRequest.put(target)
    }

    /** Show the default list for a type on the Home page. */
    fun requestTab(type: MusicType) {
        showCategory(
            when (type) {
                MusicType.SONGS -> HomeCategory.ALL_SONGS
                MusicType.ALBUMS -> HomeCategory.ALBUMS
                MusicType.ARTISTS -> HomeCategory.ARTISTS
                MusicType.GENRES -> HomeCategory.GENRES
                MusicType.PLAYLISTS -> return
            },
        )
    }

    /** Asks the search page to open the keyboard. */
    val searchFocusRequest: Event<Unit>
        field = MutableEvent<Unit>()

    fun requestSearchFocus() {
        searchFocusRequest.put(Unit)
    }

    private val _isFastScrolling = MutableStateFlow(false)
    /** A marker for whether the user is fast-scrolling in the home view or not. */
    val isFastScrolling: StateFlow<Boolean> = _isFastScrolling

    val showOuter: Event<Outer>
        field = MutableEvent<Outer>()

    val chooseMusicLocations: Event<Unit>
        field = MutableEvent<Unit>()

    init {
        homeGenerator.attach()
        homeSettings.registerListener(this)
        viewModelScope.launch {
            // Plays and ratings come in bursts, re-sort once they settle
            stats.collectLatest {
                delay(STATS_RESORT_DELAY_MS)
                if (songSort.mode.usesStats() || songFilter.minRating > 0)
                    invalidateMusic(MusicType.SONGS, UpdateInstructions.Diff)
                if (albumSort.mode.usesStats())
                    invalidateMusic(MusicType.ALBUMS, UpdateInstructions.Diff)
                if (artistSort.mode.usesStats())
                    invalidateMusic(MusicType.ARTISTS, UpdateInstructions.Diff)
                if (genreSort.mode.usesStats())
                    invalidateMusic(MusicType.GENRES, UpdateInstructions.Diff)
                if (playlistSort.mode.usesStats())
                    invalidateMusic(MusicType.PLAYLISTS, UpdateInstructions.Diff)
            }
        }
    }

    private fun Sort.Mode.usesStats() =
        this is Sort.Mode.ByRating ||
            this is Sort.Mode.ByPlayCount ||
            this is Sort.Mode.ByLastPlayed

    override fun onCleared() {
        homeSettings.unregisterListener(this)
        homeGenerator.release()
    }

    override fun invalidateEmpty() {
        empty.value = homeGenerator.empty()
    }

    override fun invalidateMusic(type: MusicType, instructions: UpdateInstructions) {
        when (type) {
            MusicType.SONGS -> {
                songInstructions.put(instructions)
                val all: List<Song> = homeGenerator.songs()
                folders.value = all.intoFolders()
                val key: String? = __folder
                val sorted: List<Song> =
                    if (key == null) all else all.filter { it.folderKey() == key }
                songList.value =
                    songFilter.apply(
                        __songSortOverride?.songs(sorted) ?: sorted,
                        stats.value,
                        System.currentTimeMillis(),
                    )
            }
            MusicType.ALBUMS -> {
                albumInstructions.put(instructions)
                albumList.value = homeGenerator.albums()
            }
            MusicType.ARTISTS -> {
                artistInstructions.put(instructions)
                _artistList.value = homeGenerator.artists()
            }
            MusicType.GENRES -> {
                genreInstructions.put(instructions)
                genreList.value = homeGenerator.genres()
            }
            MusicType.PLAYLISTS -> {
                playlistInstructions.put(instructions)
                playlistList.value = homeGenerator.playlists()
            }
        }
    }

    override fun invalidateTabs() {}

    /**
     * Apply a new [Sort] to [songList].
     *
     * @param sort The [Sort] to apply.
     */
    fun applySongFilter(filter: SongFilter) {
        songFilter = filter
        invalidateMusic(MusicType.SONGS, UpdateInstructions.Replace(0))
    }

    fun applySongSort(sort: Sort) {
        if (__songSortOverride != null) {
            __songSortOverride = sort
            invalidateMusic(MusicType.SONGS, UpdateInstructions.Replace(0))
            return
        }
        listSettings.songSort = sort
    }

    /**
     * Apply a new [Sort] to [albumList].
     *
     * @param sort The [Sort] to apply.
     */
    fun applyAlbumSort(sort: Sort) {
        listSettings.albumSort = sort
    }

    /**
     * Apply a new [Sort] to [artistList].
     *
     * @param sort The [Sort] to apply.
     */
    fun applyArtistSort(sort: Sort) {
        listSettings.artistSort = sort
    }

    /**
     * Apply a new [Sort] to [genreList].
     *
     * @param sort The [Sort] to apply.
     */
    fun applyGenreSort(sort: Sort) {
        listSettings.genreSort = sort
    }

    /**
     * Apply a new [Sort] to [playlistList].
     *
     * @param sort The [Sort] to apply.
     */
    fun applyPlaylistSort(sort: Sort) {
        listSettings.playlistSort = sort
    }

    /**
     * Update [currentTabType] to reflect the list now shown.
     *
     * @param type The [MusicType] of the shown list.
     */
    fun synchronizeTab(type: MusicType) {
        L.d("Updating current tab to $type")
        _currentTabType.value = type
    }

    /**
     * Update whether the user is fast scrolling or not in the home view.
     *
     * @param isFastScrolling true if the user is currently fast scrolling, false otherwise.
     */
    fun setFastScrolling(isFastScrolling: Boolean) {
        L.d("Updating fast scrolling state: $isFastScrolling")
        _isFastScrolling.value = isFastScrolling
    }

    fun startChooseMusicLocations() {
        chooseMusicLocations.put(Unit)
    }

    fun showSettings() {
        showOuter.put(Outer.Settings)
    }

    fun showAbout() {
        showOuter.put(Outer.About)
    }
}

sealed interface Outer {
    data object Settings : Outer

    data object About : Outer
}

/** Where a tap on the playing song should lead. */
enum class SourceTarget {
    /** The list the queue is playing from. */
    PLAYING_SOURCE,
}

private const val STATS_RESORT_DELAY_MS = 300L
