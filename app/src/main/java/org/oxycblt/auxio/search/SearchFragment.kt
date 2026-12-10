/*
 * Copyright (c) 2021 Auxio Project
 * SearchFragment.kt is part of Auxio.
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
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.postDelayed
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentSearchBinding
import org.oxycblt.auxio.databinding.ItemRecentSearchBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.Show
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.PlainHeader
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PinchZoomListener
import org.oxycblt.auxio.list.recycler.ZoomController
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.PlaylistDecision
import org.oxycblt.auxio.music.PlaylistMessage
import org.oxycblt.auxio.playback.PlaybackDecision
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.FadingToolbarOffsetListener
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.acrylic.applyAcrylic
import org.oxycblt.auxio.ui.acrylic.applyAcrylicPage
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.glassAccent
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.liveGlass
import org.oxycblt.auxio.ui.retro.PixelField
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.ui.retro.pixelateTree
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.safeLaunch
import org.oxycblt.auxio.util.setFullWidthLookup
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.playlist.m3u.M3U
import timber.log.Timber as L

/**
 * The [ListFragment] providing search functionality for the music library.
 *
 * @author Alexander Capehart (OxygenCobalt)
 *
 * TODO: Better keyboard management
 */
@AndroidEntryPoint
class SearchFragment : ListFragment<Music, FragmentSearchBinding>() {
    private val searchModel: SearchViewModel by viewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    override val listModel: ListViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private var __lastLocate = 0L
    private val searchAdapter = SearchAdapter(this)
    private val searchZoom by lazy {
        ZoomController(requireContext(), "list_zoom_search", ListZoom.GRID_FROM - 1) {
            searchAdapter.zoom = it
        }
    }
    private var getContentLauncher: ActivityResultLauncher<String>? = null
    private var pendingImportTarget: Playlist? = null
    private var imm: InputMethodManager? = null
    private var launchedKeyboard = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, true).pixelSteps(requireContext())
        returnTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, false).pixelSteps(requireContext())
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true).pixelSteps(requireContext())
        reenterTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, false).pixelSteps(requireContext())
    }

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentSearchBinding.inflate(inflater)

    override fun getSelectionToolbar(binding: FragmentSearchBinding) =
        binding.searchSelectionToolbar

    override fun onBindingCreated(binding: FragmentSearchBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        binding.root.applyAcrylicPage()
        binding.searchAppbar.applyAcrylic()

        imm = binding.context.getSystemServiceCompat(InputMethodManager::class)

        getContentLauncher =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) {
                    L.w("No URI returned from file picker")
                    return@registerForActivityResult
                }

                L.d("Received playlist URI $uri")
                musicModel.importPlaylist(uri, pendingImportTarget)
            }

        // --- UI SETUP ---

        binding.searchAppbar.addOnOffsetChangedListener(
            FadingToolbarOffsetListener(binding.searchToolbar, binding.searchContent),
        )

        binding.searchNormalToolbar.apply {
            // Initialize the current filtering mode.
            setNavigationOnClickListener {
                // Keyboard is no longer needed.
                hideKeyboard()
                findNavController().navigateUp()
            }

            setOnMenuItemClickListener(this@SearchFragment)
        }

        binding.searchEditText.apply {
            addTextChangedListener { text ->
                // Run the search with the updated text as the query
                searchModel.search(text?.toString()?.trim())
                updateRecents()
            }

            // Hitting search keeps it, the keyboard goes the way it always did
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) searchModel.addRecent(text?.toString())
                false
            }

            // A tap that brings the keyboard up selects everything, taps while typing don't
            var selectOnRelease = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        selectOnRelease =
                            !view.hasFocus() ||
                                ViewCompat.getRootWindowInsets(view)
                                    ?.isVisible(WindowInsetsCompat.Type.ime()) != true
                    // Posted so it lands after the tap has placed the cursor
                    MotionEvent.ACTION_UP -> if (selectOnRelease) view.post { selectAll() }
                }
                false
            }
        }

        val filters = searchModel.filters
        LayoutArea.SEARCH_TYPES.arrange(
            requireContext(),
            mapOf(
                "songs" to binding.searchFilterSongs,
                "albums" to binding.searchFilterAlbums,
                "artists" to binding.searchFilterArtists,
                "genres" to binding.searchFilterGenres,
                "playlists" to binding.searchFilterPlaylists,
            ),
            binding.searchFilters,
        )
        LayoutArea.SEARCH_OPTIONS.arrange(
            requireContext(),
            mapOf("fuzzy" to binding.searchOptionFuzzy, "lyrics" to binding.searchOptionLyrics),
            binding.searchOptions,
        )
        binding.searchFilterSongs.isChecked = MusicType.SONGS in filters
        binding.searchFilterAlbums.isChecked = MusicType.ALBUMS in filters
        binding.searchFilterArtists.isChecked = MusicType.ARTISTS in filters
        binding.searchFilterGenres.isChecked = MusicType.GENRES in filters
        binding.searchFilterPlaylists.isChecked = MusicType.PLAYLISTS in filters
        if (requireContext().isRetro) {
            binding.searchFilters.pixelateTree()
            binding.searchOptions.pixelateTree()
            // The typing area is its own box so it doesn't read as part of the list
            val dp: Float = resources.displayMetrics.density
            binding.searchEditText.apply {
                // Match parent only wraps the text line here, the box needs its own height
                updateLayoutParams { height = (44 * dp).toInt() }
                background = InsetDrawable(PixelField(context), 0, 0, (8 * dp).toInt(), 0)
                setPaddingRelative((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
            }
        }
        if (requireContext().isGlass) setupGlass(binding)
        binding.searchFilters.apply {
            setOnCheckedStateChangeListener { _, ids ->
                val filters =
                    ids.mapNotNullTo(mutableSetOf()) {
                        when (it) {
                            R.id.search_filter_songs -> MusicType.SONGS
                            R.id.search_filter_albums -> MusicType.ALBUMS
                            R.id.search_filter_artists -> MusicType.ARTISTS
                            R.id.search_filter_genres -> MusicType.GENRES
                            R.id.search_filter_playlists -> MusicType.PLAYLISTS
                            else -> null
                        }
                    }
                searchModel.updateFilters(filters)
            }
        }

        binding.searchOptionFuzzy.isChecked = searchModel.fuzzy
        binding.searchOptionFuzzy.setOnCheckedChangeListener { _, checked ->
            searchModel.updateFuzzy(checked)
        }
        binding.searchOptionLyrics.isChecked = searchModel.lyrics
        binding.searchOptionLyrics.setOnCheckedChangeListener { _, checked ->
            searchModel.updateLyrics(checked)
        }

        setupRecents(binding)

        searchAdapter.zoom = searchZoom.level
        binding.searchRecycler.apply {
            adapter = searchAdapter
            addOnItemTouchListener(PinchZoomListener(context) { searchZoom.step(it) })
            (layoutManager as GridLayoutManager).setFullWidthLookup {
                val item =
                    searchModel.searchResults.value.items.getOrElse(it) {
                        return@setFullWidthLookup false
                    }
                item is PlainDivider || item is PlainHeader
            }
        }

        // --- VIEWMODEL SETUP ---

        collectImmediately(searchModel.searchResults, ::updateSearchResults)
        collectImmediately(homeModel.stats) { searchAdapter.refreshStats() }
        collectImmediately(homeModel.locateRequest, ::handleLocate)
        collect(homeModel.searchFocusRequest.flow, ::handleFocusRequest)
        collectImmediately(listModel.selected, ::updateSelection)
        collect(listModel.menu.flow, ::handleMenu)
        collect(musicModel.playlistDecision.flow, ::handlePlaylistDecision)
        collect(musicModel.playlistMessage.flow, ::handlePlaylistMessage)
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
        collect(playbackModel.playbackDecision.flow, ::handlePlaybackDecision)
        collect(detailModel.toShow.flow, ::handleShow)
    }

    override fun onDestroyBinding(binding: FragmentSearchBinding) {
        super.onDestroyBinding(binding)
        binding.searchNormalToolbar.setOnMenuItemClickListener(null)
        binding.searchRecycler.adapter = null
    }

    override fun onRealClick(item: Music) {
        // Opening a result is what makes the search worth keeping
        searchModel.addRecent(requireBinding().searchEditText.text?.toString())
        when (item) {
            is Song -> playbackModel.play(item, searchModel.playWith)
            is Album -> detailModel.showAlbum(item)
            is Artist -> detailModel.showArtist(item)
            is Genre -> detailModel.showGenre(item)
            is Playlist -> detailModel.showPlaylist(item)
        }
    }

    override fun displayedItems(): List<Music> =
        searchModel.searchResults.value.items.filterIsInstance<Music>()

    override fun onOpenMenu(item: Music) {
        when (item) {
            is Song -> listModel.openMenu(R.menu.song, item, searchModel.playWith)
            is Album -> listModel.openMenu(R.menu.album, item)
            is Artist -> listModel.openMenu(R.menu.parent, item)
            is Genre -> listModel.openMenu(R.menu.parent, item)
            is Playlist -> listModel.openMenu(R.menu.playlist, item)
        }
    }

    private fun setupRecents(binding: FragmentSearchBinding) {
        // Same bottom room as the results list
        binding.searchRecents.setOnApplyWindowInsetsListener { view, insets ->
            view.updatePadding(bottom = insets.systemBarInsetsCompat.bottom)
            insets
        }
        binding.searchRecentsClear.setOnClickListener { searchModel.clearRecents() }
        if (requireContext().isRetro) binding.searchRecentsClear.pixelateTree()
        collectImmediately(searchModel.recents) { updateRecents() }
    }

    // Only while nothing is typed, the rows are plain text with an X, tapping one searches it
    private fun updateRecents() {
        val binding = binding ?: return
        val recents: List<String> = searchModel.recents.value
        // Invisible, not gone, the content frame fades things that come and go
        binding.searchRecents.isInvisible =
            recents.isEmpty() || !binding.searchEditText.text.isNullOrBlank()
        val list = binding.searchRecentsList
        list.removeAllViews()
        val retro: Boolean = requireContext().isRetro
        for (recent in recents) {
            val row = ItemRecentSearchBinding.inflate(layoutInflater, list, false)
            row.recentText.text = recent
            row.recentText.setOnClickListener {
                binding.searchEditText.setText(recent)
                binding.searchEditText.setSelection(recent.length)
                searchModel.addRecent(recent)
            }
            row.recentRemove.setOnClickListener { searchModel.removeRecent(recent) }
            if (retro) row.recentRemove.pixelateTree()
            else row.recentText.setBackgroundResource(selectableBackground())
            list.addView(row.root)
        }
    }

    private fun selectableBackground(): Int {
        val value = android.util.TypedValue()
        requireContext()
            .theme
            .resolveAttribute(android.R.attr.selectableItemBackground, value, true)
        return value.resourceId
    }

    private fun setupGlass(binding: FragmentSearchBinding) {
        val ctx: Context = requireContext()
        // Before Android 12 there's no real glass, so those get a flat tint
        val live: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val fill =
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(
                    ctx.glassAccent(GlassTint.ACCENT_SOFT_ALPHA),
                    if (live) Color.TRANSPARENT
                    else ctx.getAttrColorCompat(R.attr.flamingoButton).defaultColor,
                ),
            )
        for (group in listOf(binding.searchFilters, binding.searchOptions)) {
            for (chip in group.children.filterIsInstance<Chip>()) {
                chip.chipBackgroundColor = fill
                chip.chipStrokeColor = ColorStateList.valueOf(GlassTint.RIM)
                chip.chipStrokeWidth = if (live) 0f else resources.displayMetrics.density
            }
            group.liveGlass(targets = group.children.toList())
        }
    }

    private fun handleLocate(request: Long) {
        if (request == 0L || request == __lastLocate) return
        __lastLocate = request
        // Old requests are stale, only act on fresh ones
        if (SystemClock.elapsedRealtime() - request > 1500) return
        val song: Song = playbackModel.song.value ?: return
        val pos: Int = searchModel.searchResults.value.items.indexOf(song)
        if (pos == -1) return
        val recycler = requireBinding().searchRecycler
        (recycler.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(
            pos,
            recycler.height / 3,
        )
        homeModel.reportLocated()
    }

    private fun updateSearchResults(searchResults: SearchResults) {
        val binding = requireBinding()
        val results: List<Item> = searchResults.items
        // Don't show the RecyclerView (and it's stray overscroll effects) when there
        // are no results.
        binding.searchRecycler.isInvisible = results.isEmpty()
        searchAdapter.update(results.toMutableList(), null) {
            // I would make it so that the position is only scrolled back to the top when
            // the query actually changes instead of once every re-creation event, but sadly
            // that doesn't seem possible.
            L.d("Update finished, scrolling to top")
            searchAdapter.matches = searchResults.matches
            binding.searchRecycler.scrollToPosition(0)
            if (results.isEmpty()) {
                // Expand the appbar when we no longer have results.
                // This way the user can't softlock themselves by scrolling then
                // switching to an empty-result query.
                binding.searchAppbar.expandWithScrollingRecycler()
            }
        }
    }

    // Search is only a page now, the keyboard comes up whenever the search tab is tapped
    private fun handleFocusRequest(request: Unit?) {
        if (request == null) return
        homeModel.searchFocusRequest.consume()
        showKeyboard(requireBinding().searchEditText)
        requireBinding().searchEditText.selectAll()
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongDetails -> {
                L.d("Navigating to ${show.song}")
                findNavController().navigateSafe(SearchFragmentDirections.showSong(show.song.uid))
            }
            is Show.SongAlbumDetails -> {
                L.d("Navigating to the album of ${show.song}")
                findNavController()
                    .navigateSafe(SearchFragmentDirections.showAlbum(show.song.album.uid))
            }
            is Show.AlbumDetails -> {
                L.d("Navigating to ${show.album}")
                findNavController().navigateSafe(SearchFragmentDirections.showAlbum(show.album.uid))
            }
            is Show.ArtistDetails -> {
                L.d("Navigating to ${show.artist}")
                findNavController()
                    .navigateSafe(SearchFragmentDirections.showArtist(show.artist.uid))
            }
            is Show.SongArtistDecision -> {
                L.d("Navigating to artist choices for ${show.song}")
                findNavController()
                    .navigateSafe(SearchFragmentDirections.showArtistChoices(show.song.uid))
            }
            is Show.AlbumArtistDecision -> {
                L.d("Navigating to artist choices for ${show.album}")
                findNavController()
                    .navigateSafe(SearchFragmentDirections.showArtistChoices(show.album.uid))
            }
            is Show.GenreDetails -> {
                L.d("Navigating to ${show.genre}")
                findNavController().navigateSafe(SearchFragmentDirections.showGenre(show.genre.uid))
            }
            is Show.PlaylistDetails -> {
                L.d("Navigating to ${show.playlist}")
                findNavController()
                    .navigateSafe(SearchFragmentDirections.showPlaylist(show.playlist.uid))
            }
            null -> {}
        }

        // Keyboard is no longer needed.
        hideKeyboard()
    }

    private fun handleMenu(menu: Menu?) {
        if (menu == null) return
        val directions =
            when (menu) {
                is Menu.ForSong -> SearchFragmentDirections.openSongMenu(menu.parcel)
                is Menu.ForAlbum -> SearchFragmentDirections.openAlbumMenu(menu.parcel)
                is Menu.ForArtist -> SearchFragmentDirections.openArtistMenu(menu.parcel)
                is Menu.ForGenre -> SearchFragmentDirections.openGenreMenu(menu.parcel)
                is Menu.ForPlaylist -> SearchFragmentDirections.openPlaylistMenu(menu.parcel)
                is Menu.ForSelection -> SearchFragmentDirections.openSelectionMenu(menu.parcel)
            }
        findNavController().navigateSafe(directions)
        // Keyboard is no longer needed.
        hideKeyboard()
    }

    private fun updateSelection(selected: List<Music>) {
        searchAdapter.setSelected(selected.toSet())
        if (selected.isNotEmpty()) hideKeyboard()
    }

    private fun handlePlaylistDecision(decision: PlaylistDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaylistDecision.Import -> {
                    L.d("Importing playlist")
                    pendingImportTarget = decision.target
                    requireNotNull(getContentLauncher) {
                            "Content picker launcher was not available"
                        }
                        .safeLaunch(requireContext(), M3U.MIME_TYPE)
                    musicModel.playlistDecision.consume()
                    return
                }
                is PlaylistDecision.Rename -> {
                    L.d("Renaming ${decision.playlist}")
                    SearchFragmentDirections.renamePlaylist(
                        decision.playlist.uid,
                        decision.template,
                        decision.applySongs.map { it.uid }.toTypedArray(),
                        decision.reason,
                    )
                }
                is PlaylistDecision.Delete -> {
                    L.d("Deleting ${decision.playlist}")
                    SearchFragmentDirections.deletePlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Export -> {
                    L.d("Exporting ${decision.playlist}")
                    SearchFragmentDirections.exportPlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Add -> {
                    L.d("Adding ${decision.songs.size} to a playlist")
                    SearchFragmentDirections.addToPlaylist(
                        decision.songs.map { it.uid }.toTypedArray(),
                    )
                }
                is PlaylistDecision.New -> {
                    error("Unexpected decision $decision")
                }
            }
        findNavController().navigateSafe(directions)
    }

    private fun handlePlaylistMessage(message: PlaylistMessage?) {
        if (message == null) return
        requireContext().showToast(message.stringRes)
        musicModel.playlistMessage.consume()
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        searchAdapter.setPlaying(parent ?: song, isPlaying)
    }

    private fun handlePlaybackDecision(decision: PlaybackDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaybackDecision.PlayFromArtist -> {
                    L.d("Launching play from artist dialog for $decision")
                    SearchFragmentDirections.playFromArtist(decision.song.uid)
                }
                is PlaybackDecision.PlayFromGenre -> {
                    L.d("Launching play from artist dialog for $decision")
                    SearchFragmentDirections.playFromGenre(decision.song.uid)
                }
            }
        findNavController().navigateSafe(directions)
    }

    /**
     * Safely focus the keyboard on a particular [View].
     *
     * @param view The [View] to focus the keyboard on.
     */
    private fun showKeyboard(view: View) {
        L.d("Launching keyboard")
        view.apply {
            requestFocus()
            postDelayed(200) {
                requireNotNull(imm) { "InputMethodManager was not available" }
                    .showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    /** Safely hide the keyboard from this view. */
    private fun hideKeyboard() {
        L.d("Hiding keyboard")
        requireNotNull(imm) { "InputMethodManager was not available" }
            .hideSoftInputFromWindow(requireView().windowToken, InputMethodManager.HIDE_NOT_ALWAYS)
    }
}
