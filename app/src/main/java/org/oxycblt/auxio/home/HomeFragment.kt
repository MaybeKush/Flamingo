/*
 * Copyright (c) 2021 Auxio Project
 * HomeFragment.kt is part of Auxio.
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

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.MenuCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.transition.MaterialSharedAxis
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.min
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentHomeBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.Show
import org.oxycblt.auxio.home.list.AlbumListFragment
import org.oxycblt.auxio.home.list.ArtistListFragment
import org.oxycblt.auxio.home.list.GenreListFragment
import org.oxycblt.auxio.home.list.PlaylistListFragment
import org.oxycblt.auxio.home.list.SongListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.SelectionFragment
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.list.recycler.ScrollHook
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.PlaylistDecision
import org.oxycblt.auxio.music.PlaylistMessage
import org.oxycblt.auxio.playback.PlaybackDecision
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.search.ListSearch
import org.oxycblt.auxio.ui.FadingToolbarOffsetListener
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicTheme
import org.oxycblt.auxio.ui.acrylic.AcrylicViewModel
import org.oxycblt.auxio.ui.acrylic.Swatch
import org.oxycblt.auxio.ui.acrylic.acrylicPage
import org.oxycblt.auxio.ui.acrylic.applyAcrylic
import org.oxycblt.auxio.ui.acrylic.applyAcrylicPage
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.acrylic.onPlacesChanged
import org.oxycblt.auxio.ui.acrylic.swatchOver
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.isLiveGlass
import org.oxycblt.auxio.ui.glass.liveGlass
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.getDimenPixels
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.safeLaunch
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.IndexingProgress
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.playlist.m3u.M3U
import timber.log.Timber as L

/**
 * The starting [SelectionFragment] of Auxio. Shows the user's music library and enables navigation
 * to other views.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
open class HomeFragment : SelectionFragment<FragmentHomeBinding>() {
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    private val acrylicModel: AcrylicViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private var storagePermissionLauncher: ActivityResultLauncher<String>? = null
    private var getContentLauncher: ActivityResultLauncher<String>? = null
    private var pendingImportTarget: Playlist? = null
    private var __pageTabs: List<MusicType>? = null
    private var __folderList = false
    private var __spin: ObjectAnimator? = null
    private var __topBars = 0
    private var __headingHeight = 0
    private var __statusTop = 0
    // How far scrolling down has pushed the title and search bar up, in px
    private var __barsHide = 0f
    private val barsScrollHook = ScrollHook { dy, upRoom, onScreen ->
        if (!onScreen) return@ScrollHook
        __barsHide = (__barsHide + dy).coerceIn(0f, __topBars.toFloat())
        // Top of the list always shows them
        __barsHide = min(__barsHide, upRoom.toFloat())
        placeBars()
    }

    /** Whether this page only shows playlists instead of the Home categories. */
    protected open val playlistsOnly: Boolean = false
    private var __search: ListSearch? = null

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

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentHomeBinding.inflate(inflater)

    override fun getSelectionToolbar(binding: FragmentHomeBinding) = binding.homeSelectionToolbar

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindingCreated(binding: FragmentHomeBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        __headingHeight = binding.homeHeading.layoutParams.height
        binding.root.applyAcrylicPage()
        binding.homeAppbar.applyAcrylic()
        // Category heading sits above the list like the other headers
        if (requireContext().isRetro)
            binding.homeHeading.setBackgroundResource(R.drawable.px_header_bg)
        // Glass only raises the library title, not the headers in lists
        if (requireContext().isGlass)
            binding.homeHeading.setBackgroundResource(R.drawable.glass_header_bg)
        if (requireContext().isAcrylic) {
            binding.root.onPlacesChanged({ listOf(binding.homeHeading) }) {
                tintHeading(binding, acrylicModel.palette.value)
            }
            if (AcrylicTheme.following)
                collectImmediately(acrylicModel.palette) { tintHeading(binding, it) }
        }

        // Have to set up the permission launcher before the view is shown
        storagePermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {
                musicModel.refresh()
            }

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
        // Playlists search themselves, so does an open folder
        __search =
            ListSearch(
                binding.homeSearch,
                if (playlistsOnly) R.string.lng_search_playlists else R.string.lng_search_folder,
                homeModel::searchList,
            )
        collectImmediately(homeModel.listQuery, ::updateListSearch)
        collectImmediately(homeModel.place, homeModel.folders, ::updateHeading)
        binding.homeHeadingBack.setOnClickListener {
            listModel.dropSelection()
            if (playlistsOnly) homeModel.requestLibrary() else homeModel.showCategory(null)
        }

        // No top bar anymore, so the pages have to clear the status bar themselves
        // Live glass takes the heading up under the status bar instead, the list scrolls there too
        binding.homeContent.setOnApplyWindowInsetsListener { view, insets ->
            val top: Int = insets.systemBarInsetsCompat.top
            if (requireContext().isLiveGlass) {
                __statusTop = top
                updateTopBars()
            } else {
                view.updatePadding(top = top)
            }
            insets
        }
        // The list scrolls under the bars so they can slide away, live glass also bends it
        binding.homePager.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            padPage(binding)
            placeBars()
        }
        binding.homeContent.setTag(R.id.tag_scroll_hook, barsScrollHook)
        if (requireContext().isLiveGlass) {
            binding.homeHeading.liveGlass(binding.homePager, tint = GlassTint.BAR, header = true)
            binding.homeSearch.root.liveGlass(
                binding.homePager,
                tint = GlassTint.BAR,
                header = true,
            )
        }
        binding.homeAppbar.addOnOffsetChangedListener(
            FadingToolbarOffsetListener(binding.homeToolbar, binding.homeContent),
        )
        binding.homeNormalToolbar.apply {
            setOnMenuItemClickListener(this@HomeFragment)
            MenuCompat.setGroupDividerEnabled(menu, true)
        }

        setupPager(binding)

        // --- VIEWMODEL SETUP ---
        collect(homeModel.chooseMusicLocations.flow, ::handleChooseFolders)
        collectImmediately(homeModel.place, ::updatePlace)
        collectImmediately(homeModel.actionRequest, ::handleActionRequest)
        collect(detailModel.toShow.flow, ::handleShow)
        collect(listModel.menu.flow, ::handleMenu)
        collectImmediately(musicModel.indexingState, ::updateIndexerState)
        collect(musicModel.playlistDecision.flow, ::handlePlaylistDecision)
        collectImmediately(musicModel.playlistMessage.flow, ::handlePlaylistMessage)
        collect(playbackModel.playbackDecision.flow, ::handlePlaybackDecision)
    }

    // Stands out against the blobs behind the heading
    private fun tintHeading(binding: FragmentHomeBinding, songPalette: AcrylicPalette) {
        val (page: View, blobs: AcrylicDrawable) = binding.root.acrylicPage() ?: return
        val palette: AcrylicPalette =
            if (AcrylicTheme.following) songPalette else AcrylicPalette.DEFAULT
        val swatch: Swatch = binding.homeHeading.swatchOver(page, palette, blobs::colorAt)
        binding.homeHeadingBack.imageTintList = ColorStateList.valueOf(swatch.content)
        binding.homeHeadingTitle.setTextColor(swatch.content)
    }

    override fun onDestroyBinding(binding: FragmentHomeBinding) {
        super.onDestroyBinding(binding)
        storagePermissionLauncher = null
        __spin?.cancel()
        __spin = null
        binding.homeNormalToolbar.setOnMenuItemClickListener(null)
        __search?.hideKeyboard()
        __search = null
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (super.onMenuItemClick(item)) {
            return true
        }

        return runAction(item.itemId)
    }

    private fun handleActionRequest(id: Int) {
        if (id == 0) return
        homeModel.consumeAction()
        runAction(id)
    }

    private fun runAction(id: Int): Boolean {
        return when (id) {
            // Handle main actions (Search, Settings, About)
            R.id.action_search -> {
                L.d("Navigating to search")
                findNavController().navigateSafe(HomeFragmentDirections.search())
                true
            }
            R.id.action_settings -> {
                L.d("Navigating to preferences")
                homeModel.showSettings()
                true
            }
            R.id.action_about -> {
                L.d("Navigating to about")
                homeModel.showAbout()
                true
            }

            R.id.action_filter -> {
                SongFilterDialog().show(childFragmentManager, "song_filter")
                true
            }
            R.id.action_recently_added -> {
                homeModel.showCategory(HomeCategory.RECENTLY_ADDED)
                true
            }
            R.id.action_most_played -> {
                homeModel.showCategory(HomeCategory.MOST_PLAYED)
                true
            }

            // Handle sort menu
            R.id.action_sort -> {
                // Junk click event when opening the menu
                val directions =
                    when (homeModel.currentTabType.value) {
                        MusicType.SONGS -> HomeFragmentDirections.sortSongs()
                        MusicType.ALBUMS -> HomeFragmentDirections.sortAlbums()
                        MusicType.ARTISTS -> HomeFragmentDirections.sortArtists()
                        MusicType.GENRES -> HomeFragmentDirections.sortGenres()
                        MusicType.PLAYLISTS -> HomeFragmentDirections.sortPlaylists()
                    }
                findNavController().navigateSafe(directions)
                true
            }
            else -> {
                L.w("Unexpected menu item selected")
                false
            }
        }
    }

    private fun updateListSearch(query: String?) {
        requireBinding().homeSearch.root.isVisible = query != null
        updateTopBars()
        __search?.show(query)
    }

    private fun updateHeading(place: HomePlace, folders: List<Folder>) {
        val binding = requireBinding()
        // The overview is the library itself, it gets none
        val title: String? =
            when {
                playlistsOnly -> getString(R.string.lbl_playlists)
                place.folder != null ->
                    folders
                        .find { it.key == place.folder }
                        ?.let { it.path.name ?: it.path.volume.resolveName(requireContext()) }
                        ?: getString(R.string.lbl_folders)
                else -> place.category?.let { getString(it.titleRes) }
            }
        binding.homeHeading.isVisible = title != null
        binding.homeHeadingTitle.text = title
        updateTopBars()
    }

    // Heading, then the search bar, then the list
    private fun updateTopBars() {
        val binding = requireBinding()
        val bar: View = binding.homeSearch.root
        val under: Boolean = requireContext().isLiveGlass
        val status: Int = if (under) __statusTop else 0
        val shown: Boolean = binding.homeHeading.isVisible
        binding.homeHeading.updateLayoutParams { height = __headingHeight + status }
        binding.homeHeading.updatePadding(top = status)
        val heading: Int = if (shown) __headingHeight + status else status
        val search: Int = if (bar.isVisible) bar.layoutParams.height else 0
        bar.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = heading }
        // With no heading over it the list still stops below the status bar
        __topBars = (if (shown) heading else 0) + search
        binding.homePager.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = if (under && !shown) status else 0
        }
        padPage(binding)
        placeIndexer()
        __barsHide = 0f
        placeBars()
    }

    // Outside live glass the list is cut off under the bars, rows would show through them
    private fun placeBars() {
        val binding = binding ?: return
        val shift: Float = -__barsHide
        binding.homeHeading.translationY = shift
        binding.homeSearch.root.translationY = shift
        binding.homeIndexingContainer.translationY =
            if (binding.homeHeading.isVisible) shift else 0f
        if (requireContext().isLiveGlass) return
        val line: Int = binding.homeContent.paddingTop
        binding.homeHeading.clipAbove(line)
        binding.homeSearch.root.clipAbove(line)
        binding.homeIndexingContainer.clipAbove(line)
        val pager: View = binding.homePager
        pager.clipBounds = Rect(0, (__topBars - __barsHide).toInt(), pager.width, pager.height)
    }

    // Cuts off whatever slid up past line, the status bar
    private fun View.clipAbove(line: Int) {
        val cut: Int = (line - top - translationY).toInt()
        clipBounds = if (cut <= 0) null else Rect(0, cut, width, height)
    }

    // The page's list starts below the bars and scrolls up under them
    private fun padPage(binding: FragmentHomeBinding) {
        val list: RecyclerView = firstList(binding.homePager) ?: return
        if (list.paddingTop != __topBars) list.updatePadding(top = __topBars)
    }

    private fun firstList(view: View): RecyclerView? {
        if (view is RecyclerView) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) firstList(view.getChildAt(i))?.let {
            return it
        }
        return null
    }

    // Right side of the title bar, or the top right when there is no title bar
    private fun placeIndexer() {
        val binding = requireBinding()
        val inHeading: Boolean = binding.homeHeading.isVisible
        val size: Int = requireContext().getDimenPixels(R.dimen.size_touchable_small)
        val medium: Int = requireContext().getDimenPixels(R.dimen.spacing_medium)
        val heading: Int = __headingHeight
        val status: Int = if (requireContext().isLiveGlass) __statusTop else 0
        binding.homeIndexingContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = status + if (inHeading) (heading - size) / 2 else medium
            marginEnd = medium
        }
        // The title stops before it instead of going under it
        val shown: Boolean = inHeading && binding.homeIndexingContainer.isVisible
        binding.homeHeadingTitle.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginEnd = if (shown) size + medium else 0
        }
    }

    private fun spinIndexer(spin: Boolean) {
        val icon: View = requireBinding().homeIndexingIcon
        icon.isInvisible = !spin
        if (!spin) {
            __spin?.cancel()
            __spin = null
            return
        }
        if (__spin != null) return
        __spin =
            ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, 360f).apply {
                duration = 1200L
                interpolator = LinearInterpolator()
                repeatCount = ValueAnimator.INFINITE
                start()
            }
    }

    private fun pageTabs(): List<MusicType> =
        if (playlistsOnly) listOf(MusicType.PLAYLISTS)
        else if (homeModel.place.value.isMenu) listOf()
        else listOfNotNull(homeModel.place.value.category?.type)

    private fun createPage(tabs: List<MusicType>): Fragment =
        when (tabs.firstOrNull()) {
            null -> if (__folderList) FolderListFragment() else HomeOverviewFragment()
            MusicType.SONGS -> SongListFragment()
            MusicType.ALBUMS -> AlbumListFragment()
            MusicType.ARTISTS -> ArtistListFragment()
            MusicType.GENRES -> GenreListFragment()
            MusicType.PLAYLISTS -> PlaylistListFragment()
        }

    private fun liftTarget(type: MusicType?): Int =
        when (type) {
            null -> R.id.home_overview_recycler
            MusicType.SONGS -> R.id.home_song_recycler
            MusicType.ALBUMS -> R.id.home_album_recycler
            MusicType.ARTISTS -> R.id.home_artist_recycler
            MusicType.GENRES -> R.id.home_genre_recycler
            MusicType.PLAYLISTS -> R.id.home_playlist_recycler
        }

    private fun setupPager(binding: FragmentHomeBinding) {
        val tabs: List<MusicType> = pageTabs()
        __pageTabs = tabs
        __folderList = !playlistsOnly && homeModel.place.value.isFolderList

        // Keep the page that is already there so its scroll position survives
        val page: Fragment = createPage(tabs)
        val existing: Fragment? = childFragmentManager.findFragmentById(R.id.home_pager)
        if (existing == null || existing.javaClass != page.javaClass)
            childFragmentManager.beginTransaction().replace(R.id.home_pager, page).commit()

        // Only ever one page shown, so there is no tab strip and nothing to collapse
        val toolbarParams = binding.homeToolbar.layoutParams as AppBarLayout.LayoutParams
        binding.homeTabs.isVisible = false
        binding.homeAppbar.setExpanded(true, false)
        toolbarParams.scrollFlags = 0

        binding.homeAppbar.liftOnScrollTargetViewId = liftTarget(tabs.firstOrNull())
        tabs.firstOrNull()?.let { homeModel.synchronizeTab(it) }
    }

    private fun updatePlace(place: HomePlace) {
        if (playlistsOnly) return
        val binding = requireBinding()
        // The main menu and the folder list have the same (no) tabs
        if (pageTabs() != __pageTabs || place.isFolderList != __folderList) setupPager(binding)
    }

    private fun handleChooseFolders(unit: Unit?) {
        if (unit == null) {
            return
        }
        findNavController().navigateSafe(HomeFragmentDirections.chooseLocations())
        homeModel.chooseMusicLocations.consume()
    }

    private fun updateIndexerState(state: IndexingState?) {
        val binding = requireBinding()
        when (state) {
            is IndexingState.Completed -> {
                spinIndexer(false)
                binding.homeIndexingContainer.isInvisible = state.error == null
                binding.homeIndexingProgress.isInvisible = state.error != null
                binding.homeIndexingError.isInvisible = state.error == null
                if (state.error != null) {
                    binding.homeIndexingContainer.setOnClickListener {
                        findNavController()
                            .navigateSafe(HomeFragmentDirections.reportError(state.error))
                    }
                } else {
                    binding.homeIndexingContainer.setOnClickListener(null)
                }
            }
            is IndexingState.Indexing -> {
                spinIndexer(true)
                binding.homeIndexingContainer.isInvisible = false
                binding.homeIndexingProgress.apply {
                    isInvisible = false
                    when (state.progress) {
                        is IndexingProgress.Songs -> {
                            isIndeterminate = false
                            // Max first, progress gets clamped to the old one otherwise
                            max = state.progress.explored
                            progress = state.progress.loaded
                        }
                        // Songs are done, the last step just builds the library. Switching to a
                        // spinner here looked like a second load, so the ring stays full
                        is IndexingProgress.Indeterminate -> {
                            if (max > 0) {
                                isIndeterminate = false
                                progress = max
                            } else isIndeterminate = true
                        }
                    }
                }
                binding.homeIndexingError.isInvisible = true
            }
            null -> {
                binding.homeIndexingContainer.isInvisible = true
                spinIndexer(false)
            }
        }
        placeIndexer()
    }

    private fun handlePlaylistDecision(decision: PlaylistDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaylistDecision.New -> {
                    L.d("Creating new playlist")
                    HomeFragmentDirections.newPlaylist(
                        decision.songs.map { it.uid }.toTypedArray(),
                        decision.template,
                        decision.reason,
                    )
                }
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
                    HomeFragmentDirections.renamePlaylist(
                        decision.playlist.uid,
                        decision.template,
                        decision.applySongs.map { it.uid }.toTypedArray(),
                        decision.reason,
                    )
                }
                is PlaylistDecision.Export -> {
                    L.d("Exporting ${decision.playlist}")
                    HomeFragmentDirections.exportPlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Delete -> {
                    L.d("Deleting ${decision.playlist}")
                    HomeFragmentDirections.deletePlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Add -> {
                    L.d("Adding ${decision.songs.size} to a playlist")
                    HomeFragmentDirections.addToPlaylist(
                        decision.songs.map { it.uid }.toTypedArray(),
                    )
                }
            }
        findNavController().navigateSafe(directions)
    }

    private fun handlePlaylistMessage(message: PlaylistMessage?) {
        if (message == null) return
        requireContext().showToast(message.stringRes)
        musicModel.playlistMessage.consume()
    }

    private fun handlePlaybackDecision(decision: PlaybackDecision?) {
        when (decision) {
            is PlaybackDecision.PlayFromArtist -> {
                findNavController()
                    .navigateSafe(HomeFragmentDirections.playFromArtist(decision.song.uid))
            }
            is PlaybackDecision.PlayFromGenre -> {
                findNavController()
                    .navigateSafe(HomeFragmentDirections.playFromGenre(decision.song.uid))
            }
            null -> {}
        }
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongDetails -> {
                L.d("Navigating to ${show.song}")
                findNavController().navigateSafe(HomeFragmentDirections.showSong(show.song.uid))
            }
            is Show.SongAlbumDetails -> {
                L.d("Navigating to the album of ${show.song}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showAlbum(show.song.album.uid))
            }
            is Show.AlbumDetails -> {
                L.d("Navigating to ${show.album}")
                findNavController().navigateSafe(HomeFragmentDirections.showAlbum(show.album.uid))
            }
            is Show.ArtistDetails -> {
                L.d("Navigating to ${show.artist}")
                findNavController().navigateSafe(HomeFragmentDirections.showArtist(show.artist.uid))
            }
            is Show.SongArtistDecision -> {
                L.d("Navigating to artist choices for ${show.song}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showArtistChoices(show.song.uid))
            }
            is Show.AlbumArtistDecision -> {
                L.d("Navigating to artist choices for ${show.album}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showArtistChoices(show.album.uid))
            }
            is Show.GenreDetails -> {
                L.d("Navigating to ${show.genre}")
                findNavController().navigateSafe(HomeFragmentDirections.showGenre(show.genre.uid))
            }
            is Show.PlaylistDetails -> {
                L.d("Navigating to ${show.playlist}")
                findNavController()
                    .navigateSafe(HomeFragmentDirections.showPlaylist(show.playlist.uid))
            }
            null -> {}
        }
    }

    private fun handleMenu(menu: Menu?) {
        if (menu == null) return
        val directions =
            when (menu) {
                is Menu.ForSong -> HomeFragmentDirections.openSongMenu(menu.parcel)
                is Menu.ForAlbum -> HomeFragmentDirections.openAlbumMenu(menu.parcel)
                is Menu.ForArtist -> HomeFragmentDirections.openArtistMenu(menu.parcel)
                is Menu.ForGenre -> HomeFragmentDirections.openGenreMenu(menu.parcel)
                is Menu.ForPlaylist -> HomeFragmentDirections.openPlaylistMenu(menu.parcel)
                is Menu.ForSelection -> HomeFragmentDirections.openSelectionMenu(menu.parcel)
            }
        findNavController().navigateSafe(directions)
    }
}
