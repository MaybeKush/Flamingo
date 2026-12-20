/*
 * Copyright (c) 2021 Auxio Project
 * MainFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.navigation.FloatingWindow
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.findNavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.R as MR
import com.google.android.material.bottomsheet.BackportBottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.leinardi.android.speeddial.SpeedDialActionItem
import com.leinardi.android.speeddial.SpeedDialView
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import java.lang.reflect.Method
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import org.oxycblt.auxio.databinding.FragmentMainBinding
import org.oxycblt.auxio.detail.AlbumDetailFragmentArgs
import org.oxycblt.auxio.detail.ArtistDetailFragmentArgs
import org.oxycblt.auxio.detail.CoverSearch
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.GenreDetailFragmentArgs
import org.oxycblt.auxio.detail.PlaylistDetailFragmentArgs
import org.oxycblt.auxio.detail.Show
import org.oxycblt.auxio.detail.TagEditDialog
import org.oxycblt.auxio.detail.coverSearchTerm
import org.oxycblt.auxio.detail.savePlaylistCover
import org.oxycblt.auxio.detail.saveSongCover
import org.oxycblt.auxio.home.HomeCategory
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.Outer
import org.oxycblt.auxio.home.SourceTarget
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.adapter.FlexibleListAdapter
import org.oxycblt.auxio.list.recycler.ScrollHook
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicType
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.OpenPanel
import org.oxycblt.auxio.playback.PagerQueue
import org.oxycblt.auxio.playback.PlaybackBottomSheetBehavior
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.gesture.BackAction
import org.oxycblt.auxio.playback.gesture.GestureSettings
import org.oxycblt.auxio.playback.queue.QueueBottomSheetBehavior
import org.oxycblt.auxio.playback.queue.QueueFragment
import org.oxycblt.auxio.playback.queue.QueueSlotsManager
import org.oxycblt.auxio.playback.queue.pickQueue
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.ui.PlayerMorph
import org.oxycblt.auxio.playback.ui.rateOnHold
import org.oxycblt.auxio.ui.DialogAwareNavigationListener
import org.oxycblt.auxio.ui.EatInsetsFrameLayout
import org.oxycblt.auxio.ui.LaunchMemory
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicTheme
import org.oxycblt.auxio.ui.acrylic.AcrylicViewModel
import org.oxycblt.auxio.ui.acrylic.PaletteAnimator
import org.oxycblt.auxio.ui.acrylic.Swatch
import org.oxycblt.auxio.ui.acrylic.acrylicPage
import org.oxycblt.auxio.ui.acrylic.applyAcrylicPage
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.acrylic.onPlacesChanged
import org.oxycblt.auxio.ui.acrylic.swatchOver
import org.oxycblt.auxio.ui.acrylic.tint
import org.oxycblt.auxio.ui.acrylic.tintPill
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.GlassWall
import org.oxycblt.auxio.ui.glass.allButtons
import org.oxycblt.auxio.ui.glass.glassAccent
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.isLiveGlass
import org.oxycblt.auxio.ui.glass.isSeeThrough
import org.oxycblt.auxio.ui.glass.liveGlass
import org.oxycblt.auxio.ui.glass.popIn
import org.oxycblt.auxio.ui.orShuffled
import org.oxycblt.auxio.ui.retro.NavSfx
import org.oxycblt.auxio.ui.retro.PixelKey
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pinkWhenOn
import org.oxycblt.auxio.ui.retro.pixelFab
import org.oxycblt.auxio.ui.retro.pixelFadeThrough
import org.oxycblt.auxio.ui.retro.pixelKey
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.ui.retro.pixelStrip
import org.oxycblt.auxio.ui.retro.syncPixelStrip
import org.oxycblt.auxio.ui.setShuffleListener
import org.oxycblt.auxio.ui.tintKeys
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.confirmDelete
import org.oxycblt.auxio.util.confirmRemove
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.coordinatorLayoutBehavior
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getDimen
import org.oxycblt.auxio.util.getDimenPixels
import org.oxycblt.auxio.util.lazyReflectedMethod
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.replaceSystemBarInsetsCompat
import org.oxycblt.auxio.util.requestDelete
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.auxio.util.unlikelyToBeNull
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A wrapper around the home fragment that shows the playback fragment and high-level navigation.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class MainFragment :
    ViewBindingFragment<FragmentMainBinding>(),
    ViewTreeObserver.OnPreDrawListener,
    SpeedDialView.OnActionSelectedListener {
    private val musicModel: MusicViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val listModel: ListViewModel by activityViewModels()
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private var sheetBackCallback: SheetBackPressedCallback? = null
    private var __queueSelectionBack: OnBackPressedCallback? = null
    private var detailBackCallback: DetailBackPressedCallback? = null
    private var selectionBackCallback: SelectionBackPressedCallback? = null
    private var speedDialBackCallback: SpeedDialBackPressedCallback? = null
    private var lyricsBackCallback: OnBackPressedCallback? = null
    private var navigationListener: DialogAwareNavigationListener? = null
    private var lastInsets: WindowInsets? = null
    private var navContentHeight = 0
    private var bluetoothPermissionLauncher: ActivityResultLauncher<String>? = null
    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            // Declined or not, the library already dropped them, so make it match what's left
            onFilesDeleted()
        }
    private var locateLift = 0f
    // 0 = normal action row, 1 = selection row, animated so the swap fades
    private var __selectFade = 0f
    private var __selectFadeTarget = 0f
    private var __selectFading = false
    private var __selectFadeAnim: ValueAnimator? = null
    private var __popAnim: ValueAnimator? = null
    private var __selectPopAnim: ValueAnimator? = null
    // A swipe between tabs brings the buttons in already shown
    // How far scrolling down has pushed the nav bar and player off screen, in px
    private var __hideOffset = 0f
    private var __hideDistance = 0f
    private val scrollHook = ScrollHook { dy, upRoom, onScreen ->
        __hideOffset =
            (__hideOffset + dy.coerceIn(-MAX_SCROLL_STEP, MAX_SCROLL_STEP)).coerceAtLeast(0f)
        // Never more to scroll up than there's list left above, or they could stay down
        if (onScreen) __hideOffset = min(__hideOffset, upRoom.toFloat())
    }
    private val swipePages =
        object : EatInsetsFrameLayout.Pages {
            override val current: Int
                get() = __page

            override fun neighbour(direction: Int): Int? = neighbourPage(direction)

            override fun open(page: Int) = swipeTo(page)

            override fun coveredFrom(): Int {
                val binding = requireBinding()
                val sheet = IntArray(2)
                val bar = IntArray(2)
                binding.playbackSheet.getLocationInWindow(sheet)
                binding.mainNavBar.getLocationInWindow(bar)
                return min(sheet[1], bar[1])
            }
        }
    private var __destId = R.id.home_fragment
    private var __navReach = 0
    private var __page = R.id.home_fragment
    private val __navSfx = NavSfx()
    private val navDestinationListener =
        NavController.OnDestinationChangedListener { controller, destination, arguments ->
            __navSfx.onDestinationChanged(controller, destination, arguments)
            __destId = destination.id
            // Menus open over the page, anything else leaves it and its search
            val page: String? = controller.currentBackStackEntry?.id
            if (destination !is FloatingWindow && page != __shownPage) {
                __shownPage = page
                homeModel.searchList(null)
                __hideOffset = 0f
            }
            // Swiping between pages would fight swipes inside detail screens
            binding?.mainExploreContainer?.pages =
                if (destination.id in PAGE_IDS) swipePages else null
            // Going back to a tab can land straight on a playlist, the tab's page isn't reported
            // then
            __page =
                if (destination.id in PAGE_IDS) destination.id
                else
                    PAGE_IDS.lastOrNull {
                        it != R.id.home_fragment &&
                            runCatching { controller.getBackStackEntry(it) }.isSuccess
                    } ?: R.id.home_fragment
            syncNavSelection()
            rootBackCallback?.refresh()
            categoryBackCallback?.refresh()
            updateActionRow()
        }
    private var elevationNormal = 0f
    private var normalCornerSize = 0f
    private var lastCornerSize = Float.NaN
    private var maxScaleXDistance = 0f
    private var sheetRising: Boolean? = null
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var gestureSettings: GestureSettings
    @Inject lateinit var playbackSettings: PlaybackSettings
    private var __queuedDialog: AlertDialog? = null
    @Inject lateinit var launchMemory: LaunchMemory
    @Inject lateinit var slots: QueueSlotsManager
    // Player is opened before the saved song is back, don't hide it until we know there is none
    private var __awaitingRestore = false
    private var __lyricsLockedQueue = false
    private var __queueWasOpen = false
    private var __queueAfterOpen = false
    private var rootBackCallback: RootBackPressedCallback? = null
    private var categoryBackCallback: CategoryBackPressedCallback? = null
    private var __shownPage: String? = null
    private var __playerMorph: PlayerMorph? = null
    private var __retro = false
    private var listSearchBackCallback: OnBackPressedCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterTransition = pixelFadeThrough(requireContext())
        exitTransition = pixelFadeThrough(requireContext())
    }

    private val acrylicModel: AcrylicViewModel by activityViewModels()
    private var __paletteAnimator: PaletteAnimator? = null
    private var __shownPalette: AcrylicPalette? = null

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentMainBinding.inflate(inflater)

    @SuppressLint("PrivateResource")
    override fun onBindingCreated(binding: FragmentMainBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        arrangeButtons(binding)

        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        playbackSheetBehavior.uiSettings = uiSettings
        playbackSheetBehavior.makeBackgroundDrawable(requireContext())
        val queueSheetBehavior =
            binding.queueSheet.coordinatorLayoutBehavior as QueueBottomSheetBehavior?
        queueSheetBehavior?.uiSettings = uiSettings

        // Open straight into the player (before first layout, so no slide), the song restores async
        val firstOpen: Boolean = launchMemory.takeFirstOpen()
        if ((savedInstanceState == null || firstOpen) && launchMemory.hadSong) {
            __awaitingRestore = true
            queueSheetBehavior?.isDraggable = true
            playbackSheetBehavior.apply {
                isDraggable = true
                state = BackportBottomSheetBehavior.STATE_EXPANDED
            }
            // Coz the saved sheet state lands after this and puts it back down
            if (savedInstanceState != null)
                binding.root.post {
                    playbackSheetBehavior.state = BackportBottomSheetBehavior.STATE_EXPANDED
                }
            // Nothing ever restored (cleared data, removed library), give up after a while
            binding.root.postDelayed(::giveUpAwaitingRestore, RESTORE_GIVE_UP_MS)
        }

        elevationNormal = binding.context.getDimen(MR.dimen.m3_sys_elevation_level1)

        // Currently all back press callbacks are handled in MainFragment, as it's not guaranteed
        // that instantiating these callbacks in their respective fragments would result in the
        // correct order.
        sheetBackCallback =
            SheetBackPressedCallback(
                playbackSheetBehavior = playbackSheetBehavior,
                queueSheetBehavior = queueSheetBehavior,
            )
        val detailBackCallback =
            DetailBackPressedCallback(detailModel).also { detailBackCallback = it }
        val selectionBackCallback =
            SelectionBackPressedCallback(listModel).also { selectionBackCallback = it }
        speedDialBackCallback = SpeedDialBackPressedCallback()
        lyricsBackCallback =
            object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    playbackModel.closeLyrics?.invoke()
                }
            }
        rootBackCallback = RootBackPressedCallback()
        categoryBackCallback = CategoryBackPressedCallback()
        __playerMorph =
            PlayerMorph(
                binding.playbackSheet,
                binding.playbackBarFragment,
                binding.playbackPanelFragment,
            )
        listSearchBackCallback =
            object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() = homeModel.searchList(null)
            }
        collectImmediately(homeModel.listQuery) { listSearchBackCallback?.isEnabled = it != null }

        navigationListener = DialogAwareNavigationListener(::onExploreNavigate)

        // --- UI SETUP ---
        val context = requireActivity()

        navContentHeight = context.getDimenPixels(R.dimen.size_nav_bar)
        // Report the nav bar as part of the system bars so the sheets and lists leave room for it.
        binding.root.setOnApplyWindowInsetsListener { _, insets ->
            lastInsets = insets
            val bars = insets.systemBarInsetsCompat
            val bottomInset: Int = bars.bottom
            binding.mainNavBar.apply {
                setPadding(paddingLeft, paddingTop, paddingRight, bottomInset)
            }
            insets.replaceSystemBarInsetsCompat(
                bars.left,
                bars.top,
                bars.right,
                bottomInset + navContentHeight,
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainNavBar) { _, _ ->
            WindowInsetsCompat.CONSUMED
        }
        binding.mainNavBar.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val height = view.height - view.paddingBottom
            if (height > 0 && height != navContentHeight) {
                navContentHeight = height
                binding.root.requestApplyInsets()
            }
        }
        bluetoothPermissionLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
        binding.actionShuffle.setOnClickListener { shuffleShown() }
        binding.actionPlay.setOnClickListener { playbackModel.play(homeModel.songList.value) }
        binding.actionLocate.setOnClickListener { homeModel.requestLocate() }
        binding.actionSearch.setOnClickListener {
            // The playlists page and open folders search themselves
            if (__destId == R.id.playlists_fragment || inFolder()) {
                homeModel.searchList("".takeIf { homeModel.listQuery.value == null })
                return@setOnClickListener
            }
            openPage(R.id.search_fragment, false)
            homeModel.requestSearchFocus()
        }
        setupSelectionRow(binding)
        binding.actionSelect.setOnClickListener { listModel.startSelecting() }
        binding.actionMore.setOnClickListener {
            RetroSfx.play(Sfx.TRANSITION)
            PopupMenu(requireContext(), it).apply {
                val items =
                    mapOf(
                        "sort" to Pair(R.id.action_sort, R.string.lbl_sort),
                        "filter" to Pair(R.id.action_filter, R.string.lbl_filter_songs),
                        "reload" to Pair(R.id.action_reload, R.string.lbl_reload_music),
                        "settings" to Pair(R.id.action_settings, R.string.set_root_title),
                        "about" to Pair(R.id.action_about, R.string.lbl_about),
                    )
                // Only the main lists, not folders, playlists or the recent/most played ones
                val inLibrary: Boolean =
                    __destId == R.id.home_fragment &&
                        homeModel.place.value.category in
                            setOf(
                                HomeCategory.ALL_SONGS,
                                HomeCategory.ALBUMS,
                                HomeCategory.ARTISTS,
                                HomeCategory.GENRES,
                            )
                LayoutArea.HOME_MORE.shown(requireContext()).forEachIndexed { i, key ->
                    if (key == "reload" && !inLibrary) return@forEachIndexed
                    val (id, title) = items.getValue(key)
                    menu.add(0, id, i, title)
                }
                setOnMenuItemClickListener { item ->
                    RetroSfx.play(Sfx.CLICK)
                    when (item.itemId) {
                        R.id.action_settings -> homeModel.showSettings()
                        R.id.action_about -> homeModel.showAbout()
                        R.id.action_reload -> musicModel.refresh()
                        else -> homeModel.requestAction(item.itemId)
                    }
                    true
                }
                show()
            }
        }
        binding.mainExploreContainer.pages = swipePages
        binding.mainNavBar.setOnItemSelectedListener { onNavItemSelected(it.itemId) }
        binding.mainNavBar.setOnItemReselectedListener { onNavItemReselected(it.itemId) }
        (binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior)
            .addBottomSheetCallback(
                object : BackportBottomSheetBehavior.BottomSheetCallback() {
                    override fun onStateChanged(bottomSheet: View, newState: Int) {
                        if (newState == BackportBottomSheetBehavior.STATE_SETTLING) return
                        val wanted: Boolean = __queueAfterOpen
                        __queueAfterOpen = false
                        if (wanted && newState == BackportBottomSheetBehavior.STATE_EXPANDED)
                            tryOpenQueuePanel()
                    }

                    override fun onSlide(bottomSheet: View, slideOffset: Float) {}
                },
            )
        // The tab views aren't there yet. Can be missing, tabs can be hidden
        binding.mainNavBar.post {
            binding.mainNavBar.findViewById<View>(R.id.nav_playlists)?.setOnLongClickListener {
                openQueueFromNav()
                true
            }
        }

        // Send meaningful accessibility events for bottom sheets
        ViewCompat.setAccessibilityPaneTitle(
            binding.playbackSheet,
            context.getString(R.string.lbl_playback),
        )
        ViewCompat.setAccessibilityPaneTitle(
            binding.queueSheet,
            context.getString(R.string.lbl_queue),
        )

        if (queueSheetBehavior != null) {
            // In portrait mode, set up click listeners on the stacked sheets.
            L.d("Configuring stacked bottom sheets")
            unlikelyToBeNull(binding.queueHandleWrapper).setOnClickListener {
                playbackModel.toggleQueue()
            }
        } else {
            // Dual-pane mode, manually style the static queue sheet.
            L.d("Configuring dual-pane bottom sheet")
            binding.queueSheet.apply {
                // Emulate the elevated bottom sheet style.
                background =
                    MaterialShapeDrawable.createWithElevationOverlay(context).apply {
                        shapeAppearanceModel =
                            ShapeAppearanceModel.builder(
                                    context,
                                    MR.style.ShapeAppearance_Material3_Corner_ExtraLarge,
                                    MR.style.ShapeAppearanceOverlay_Material3_Corner_Top,
                                )
                                .build()
                        fillColor = context.getAttrColorCompat(MR.attr.colorSurfaceContainerHigh)
                    }
            }
        }

        normalCornerSize = playbackSheetBehavior.sheetBackgroundDrawable.topLeftCornerResolvedSize
        // The new drawables must be initialized even if the previous view had the same corners.
        lastCornerSize = Float.NaN
        maxScaleXDistance =
            context.getDimen(MR.dimen.m3_back_progress_bottom_container_max_scale_x_distance)

        binding.playbackSheet.elevation = 0f

        binding.mainScrim.setOnClickListener { binding.homeNewPlaylistFab.close() }
        binding.sheetScrim.setOnClickListener { binding.homeNewPlaylistFab.close() }
        binding.homeShuffleFab.setOnClickListener { shuffleShown() }
        binding.homeNewPlaylistFab.apply {
            inflate(R.menu.new_playlist_actions)
            setOnActionSelectedListener(this@MainFragment)
            setChangeListener(::updateSpeedDial)
        }

        forceHideAllFabs()
        updateSpeedDial(false)
        updateFabVisibility(
            binding,
            homeModel.songList.value,
            homeModel.isFastScrolling.value,
            homeModel.currentTabType.value,
        )

        if (context.isAcrylic) setupAcrylic(binding)
        __retro = context.isRetro
        if (__retro) setupRetro(binding)
        if (context.isGlass) setupGlass(binding)
        if (!__retro) highlightTabs(binding)
        if (context.isSeeThrough) reachTabsDown(binding)

        // --- VIEWMODEL SETUP ---
        // This has to be done here instead of the playback panel to make sure that it's prioritized
        // by StateFlow over any detail fragment.
        // FIXME: This is a consequence of sharing events across several consumers. There has to be
        //  a better way of doing this.
        collect(detailModel.toShow.flow, ::handleShow)
        collect(detailModel.toShow.flow, ::leaveSettingsFor)
        collect(listModel.menu.flow, ::leaveSettingsFor)
        collect(musicModel.playlistDecision.flow, ::leaveSettingsFor)
        collectImmediately(detailModel.editedPlaylist, detailBackCallback::invalidateEnabled)
        collectImmediately(homeModel.showOuter.flow, ::handleShowOuter)
        collectImmediately(homeModel.currentTabType, ::updateCurrentTab)
        collectImmediately(homeModel.empty) { updateActionRow() }
        collectImmediately(homeModel.place) {
            categoryBackCallback?.refresh()
            updateActionRow()
        }
        collectImmediately(listModel.selected, listModel.picking) { selected, _ ->
            updateSelectionRow(selected)
        }
        collectImmediately(homeModel.songList, homeModel.isFastScrolling, ::updateFab)
        collectImmediately(musicModel.indexingState, ::updateIndexerState)
        collectImmediately(listModel.selected, listModel.picking) { _, _ ->
            selectionBackCallback.invalidateEnabled()
        }
        collectImmediately(playbackModel.song, ::updateSong)
        collectImmediately(playbackModel.isPlaying) { RetroSfx.musicPlaying = it }
        collectImmediately(playbackModel.pagerQueue, ::updateUpNext)
        collect(homeModel.sourceRequest.flow, ::handleSourceRequest)
        collect(homeModel.playlistsRequest.flow, ::handlePlaylistsRequest)
        collect(homeModel.libraryRequest.flow, ::handleLibraryRequest)
        collectImmediately(playbackModel.openPanel.flow, ::handlePanel)
        collectImmediately(playbackModel.queuedPrompt.flow, ::askAboutQueued)
    }

    override fun onStart() {
        super.onStart()
        val binding = requireBinding()
        // Once we add the destination change callback, we will receive another initialization call,
        // so handle that by resetting the flag.
        requireNotNull(navigationListener) { "NavigationListener was not available" }
            .attach(binding.exploreNavHost.findNavController())
        // Listener could still reasonably fire even if we clear the binding, attach/detach
        // our pre-draw listener our listener in onStart/onStop respectively.
        binding.playbackSheet.viewTreeObserver.addOnPreDrawListener(this@MainFragment)
        binding.root.rootView.setTag(R.id.tag_scroll_hook, scrollHook)
        binding.exploreNavHost
            .findNavController()
            .addOnDestinationChangedListener(navDestinationListener)
    }

    override fun onResume() {
        super.onResume()
        askBluetoothPermission()
        rootBackCallback?.refresh()
        // Override the back pressed listener so we can map back navigation to collapsing
        // navigation, navigation out of detail views, etc. We have to do this here in
        // onResume or otherwise the FragmentManager will have precedence.
        requireActivity().onBackPressedDispatcher.apply {
            // Added first so it only runs when nothing else wants the back press
            addCallback(viewLifecycleOwner, requireNotNull(rootBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(categoryBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(speedDialBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(listSearchBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(selectionBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(detailBackCallback))
            addCallback(viewLifecycleOwner, requireNotNull(sheetBackCallback))
            val queueSelectionBack =
                object : OnBackPressedCallback(false) {
                    override fun handleOnBackPressed() {
                        requireBinding().queueFragment.getFragment<QueueFragment>().dropSelection()
                    }
                }
            // The one from the last resume could be left on and eat a back press
            __queueSelectionBack?.remove()
            __queueSelectionBack = queueSelectionBack
            addCallback(viewLifecycleOwner, queueSelectionBack)
            // Added last so it wins, back leaves the lyrics before anything else
            addCallback(viewLifecycleOwner, requireNotNull(lyricsBackCallback))
        }
    }

    override fun onStop() {
        super.onStop()
        val binding = requireBinding()
        requireNotNull(navigationListener) { "NavigationListener was not available" }
            .release(binding.exploreNavHost.findNavController())
        binding.playbackSheet.viewTreeObserver.removeOnPreDrawListener(this)
        __paletteAnimator?.cancel()
        __paletteAnimator = null
        binding.root.rootView.setTag(R.id.tag_scroll_hook, null)
        binding.exploreNavHost
            .findNavController()
            .removeOnDestinationChangedListener(navDestinationListener)
    }

    override fun onDestroyBinding(binding: FragmentMainBinding) {
        super.onDestroyBinding(binding)
        // Not a cancel, so it's asked again on the new view
        __queuedDialog?.dismiss()
        __queuedDialog = null
        speedDialBackCallback = null
        lyricsBackCallback = null
        rootBackCallback = null
        categoryBackCallback = null
        listSearchBackCallback = null
        __playerMorph?.stop()
        __playerMorph = null
        sheetBackCallback = null
        __queueSelectionBack = null
        detailBackCallback = null
        selectionBackCallback = null
        navigationListener = null
        binding.homeNewPlaylistFab.setChangeListener(null)
        binding.homeNewPlaylistFab.setOnActionSelectedListener(null)
    }

    // Runs every frame, so no new array each time
    private val __pos = IntArray(2)

    // Sits right above the nav bar, or above the mini player when something is playing
    private fun actionRowShift(
        binding: FragmentMainBinding,
        row: View,
        gap: Int = ACTION_ROW_GAP,
    ): Float {
        val pos: IntArray = __pos
        row.getLocationOnScreen(pos)
        val restBottom: Float = pos[1] + row.height - row.translationY
        binding.mainNavBar.getLocationOnScreen(pos)
        var ceiling: Float = pos[1] - binding.mainNavBar.translationY
        if (binding.playbackSheet.isVisible) {
            binding.playbackSheet.getLocationOnScreen(pos)
            if (pos[1] > 0) ceiling = min(ceiling, pos[1] - binding.playbackSheet.translationY)
        }
        return ceiling - restBottom - gap * resources.displayMetrics.density
    }

    private fun setupRetro(binding: FragmentMainBinding) {
        val pink: Int =
            requireContext().getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary).defaultColor
        val white: Int = requireContext().getAttrColorCompat(MR.attr.colorOnSurface).defaultColor
        binding.mainNavBar.apply {
            backgroundTintList = null
            setBackgroundResource(R.drawable.px_panel_top)
            itemIconTintList = ColorStateList.valueOf(white)
            pixelStrip()
        }
        // Select all is an on/off key, no checkmark
        binding.selAll.apply {
            buttonDrawable = null
            buttonIconDrawable = null
            background = PixelKey(context)
            gravity = Gravity.CENTER
            setTextColor(textColors.pinkWhenOn(pink))
            val pad: Int = (12 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
        }
        binding.selClose.pixelKey()
        binding.homeShuffleFab.pixelFab()
        // The grey panel already sets the next song apart, no box needed
        binding.queuePill?.background = null
    }

    private fun setupGlass(binding: FragmentMainBinding) {
        binding.root.applyAcrylicPage()
        binding.mainNavBar.apply {
            backgroundTintList = null
            background = GlassDrawable(GlassTint.PANE, rim = true, anchorBottom = true)
            itemActiveIndicatorColor =
                ColorStateList.valueOf(context.glassAccent(GlassTint.ACCENT_SOFT_ALPHA))
            itemIconTintList = ColorStateList.valueOf(Color.WHITE)
        }
        binding.mainSheetScrim.background = GlassDrawable(GlassTint.PAGE)
        binding.queuePill?.background = null
        if (binding.queueHandleWrapper != null && requireContext().isLiveGlass) {
            glassQueueSlab(binding)
        } else {
            binding.queueFragment.background = GlassDrawable(GlassTint.PLAYER)
            binding.queueHandleWrapper?.let { handle -> darkenQueueHandle(binding, handle) }
        }
        GlassWall.useAccent(
            requireContext()
                .getAttrColorCompat(androidx.appcompat.R.attr.colorPrimary)
                .defaultColor,
        )
        collectImmediately(playbackModel.song, acrylicModel::setWall)

        val list: View = binding.exploreNavHost
        // The page dragged in is drawn on its own, the bars have to see it too
        val peek: View = binding.mainExploreContainer.peek
        val behavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        binding.mainNavBar.liveGlass(
            list,
            peek,
            tint = GlassTint.BAR,
            bar = true,
            // The player covers the list on the way up, so it fades out of the bar with it
            shown = { 1f - behavior.calculateSlideOffset().coerceIn(0f, 1f) },
        )
        binding.playbackBarFragment.liveGlass(
            list,
            peek,
            tint = GlassTint.BAR,
            corner = {
                behavior.sheetBackgroundDrawable.shapeAppearanceModel.topLeftCornerSize
                    .getCornerSize(RectF())
            },
            bar = true,
            // Its hard bottom edge would show on the player coming up under it
            melt = { (behavior.calculateSlideOffset() / 0.35f).coerceIn(0f, 1f) },
        )
        binding.mainActionRow.liveGlass(
            list,
            peek,
            targets = binding.mainActionRow.children.toList(),
        )
        binding.mainSelectScroller.liveGlass(list, peek, tint = GlassTint.BAR, bar = true)
    }

    // Handle, pill and list are one slab of glass over the player, the top edge bends over the pill
    private fun glassQueueSlab(binding: FragmentMainBinding) {
        val sheet: View = binding.queueSheet
        binding.queueFragment.background = null
        // The sheet behavior puts its own background on at the first layout, this goes after it
        sheet.doOnPreDraw {
            val size = RectF(0f, 0f, sheet.width.toFloat(), sheet.height.toFloat())
            val corner: Float =
                (sheet.background as? MaterialShapeDrawable)
                    ?.shapeAppearanceModel
                    ?.topLeftCornerSize
                    ?.getCornerSize(size) ?: 0f
            sheet.liveGlass(
                binding.playbackPanelFragment,
                tint = GlassTint.BAR,
                corner = { corner },
                bar = true,
            )
        }
    }

    // The player's dark glass stops where the handle starts, so the handle gets the same piece of
    // it
    private fun darkenQueueHandle(binding: FragmentMainBinding, handle: View) {
        val pane = GlassDrawable(GlassTint.PLAYER)
        handle.background = pane
        val here = IntArray(2)
        val there = IntArray(2)
        val align = ViewTreeObserver.OnPreDrawListener {
            val content: View? = binding.playbackPanelFragment.findViewById(R.id.playback_content)
            if (content != null && content.height > 0) {
                handle.getLocationInWindow(here)
                content.getLocationInWindow(there)
                pane.place(here[1] - there[1], content.height)
            }
            true
        }
        handle.doOnAttach { handle.viewTreeObserver.addOnPreDrawListener(align) }
        handle.doOnDetach { handle.viewTreeObserver.removeOnPreDrawListener(align) }
    }

    private fun setupAcrylic(binding: FragmentMainBinding) {
        binding.root.applyAcrylicPage()
        binding.root.onPlacesChanged({ homeViews(binding) }) { tintHome(binding) }

        val animator = PaletteAnimator {
            __shownPalette = it
            applyChrome(binding, it)
            if (AcrylicTheme.following) tintHome(binding)
        }
        __paletteAnimator = animator
        collectImmediately(playbackModel.song, acrylicModel::setSong)
        collectImmediately(acrylicModel.palette) {
            if (AcrylicTheme.following) AcrylicTheme.palette = it
            animator.show(it)
        }
        // Some sheet backgrounds only exist once laid out
        binding.root.doOnPreDraw { applyChrome(binding, acrylicModel.palette.value) }
    }

    private fun homeViews(binding: FragmentMainBinding): List<View> =
        listOf(binding.mainActionRow, binding.homeShuffleFab) +
            binding.mainActionRow.children.toList()

    // The library buttons and shuffle take the color that stands out against the page behind them
    private fun tintHome(binding: FragmentMainBinding) {
        val (root: View, blobs: AcrylicDrawable) = binding.root.acrylicPage() ?: return
        val palette: AcrylicPalette =
            if (AcrylicTheme.following) __shownPalette ?: AcrylicPalette.DEFAULT
            else AcrylicPalette.DEFAULT
        for (button in binding.mainActionRow.children.filterIsInstance<MaterialButton>()) {
            val swatch: Swatch = button.swatchOver(root, palette, blobs::colorAt)
            button.tint(swatch)
            button.setTextColor(swatch.content)
        }
        binding.mainSelectScroller.setBackgroundColor(palette.floor)
        binding.mainSelectScroller.tintKeys(palette.primary)
        val fab: Swatch = binding.homeShuffleFab.swatchOver(root, palette, blobs::colorAt)
        binding.homeShuffleFab.backgroundTintList = fab.fillList
        binding.homeShuffleFab.imageTintList = ColorStateList.valueOf(fab.content)
    }

    // Everything around the player follows the playing cover
    private fun applyChrome(binding: FragmentMainBinding, palette: AcrylicPalette) {
        val floor: ColorStateList = ColorStateList.valueOf(palette.floor)
        val behavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        behavior.sheetBackgroundDrawable.fillColor = floor
        val under = (binding.playbackSheet.background as? LayerDrawable)?.getDrawable(0)
        (under as? MaterialShapeDrawable)?.fillColor = floor
        binding.mainSheetScrim.setBackgroundColor(palette.floor)
        binding.queueFragment.setBackgroundColor(palette.floor)
        // Only the side by side layout has a solid queue sheet
        if (binding.queueHandleWrapper == null)
            (binding.queueSheet.background as? MaterialShapeDrawable)?.fillColor = floor
        binding.queuePill?.backgroundTintList = palette.tertiary.fillList
        binding.queueTitle?.tintPill(palette.tertiary)
        binding.queueArtist?.setTextColor(palette.tertiary.content)

        val content: Int = palette.primary.content
        binding.mainNavBar.backgroundTintList =
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(palette.primary.fill, 0xFF))
        binding.mainNavBar.itemIconTintList =
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(content, ColorUtils.setAlphaComponent(content, 0x8C)),
            )
        binding.mainNavBar.itemActiveIndicatorColor =
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(content, 0x33))
        highlightTabs(binding)
    }

    // Tab highlights draw down into the bar's gesture padding, redone when that changes
    private fun reachTabsDown(binding: FragmentMainBinding) {
        binding.mainNavBar.clipChildren = false
        binding.mainNavBar.clipToPadding = false
        (binding.mainNavBar.getChildAt(0) as? ViewGroup)?.clipChildren = false
        binding.mainNavBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (tabReach(binding) != __navReach) highlightTabs(binding)
        }
    }

    // Tabs sit centered in the taller bar, so reach the strip under them plus the gesture padding
    private fun tabReach(binding: FragmentMainBinding): Int {
        val nav = binding.mainNavBar
        val menu: View = nav.getChildAt(0) ?: return nav.paddingBottom
        if (menu.height == 0) return nav.paddingBottom
        return nav.height - menu.bottom
    }

    // The open tab's whole quarter of the bar lights up instead of Material's pill, in its color
    private fun highlightTabs(binding: FragmentMainBinding) {
        val nav = binding.mainNavBar
        val color: Int = nav.itemActiveIndicatorColor?.defaultColor ?: Color.TRANSPARENT
        nav.isItemActiveIndicatorEnabled = false
        val cell = StateListDrawable()
        cell.addState(intArrayOf(android.R.attr.state_checked), ColorDrawable(color))
        val ripple: ColorStateList =
            nav.itemRippleColor ?: ColorStateList.valueOf(Color.TRANSPARENT)
        // Glass and Acrylic light the tab all the way down, through the gesture bar under it
        val reach: Int = if (requireContext().isSeeThrough) tabReach(binding) else 0
        __navReach = reach
        val lit = InsetDrawable(cell, 0, 0, 0, -reach)
        nav.itemBackground = RippleDrawable(ripple, lit, ColorDrawable(Color.WHITE))
    }

    // The full player is opaque and sits under the mini player, gone by 40% of a pull down
    private fun panelFade(ratio: Float): Float = ((ratio - 0.6f) / 0.4f).coerceIn(0f, 1f)

    // Pixel art swaps the mini player for the full one half way, nothing fades
    private fun sheetPanel(ratio: Float): Float =
        if (__retro) 1f - step(1f - ratio) else panelFade(ratio)

    private fun step(alpha: Float): Float = if (!__retro) alpha else if (alpha >= 0.5f) 1f else 0f

    override fun onPreDraw(): Boolean {
        // This is where I shove literally all the UI logic that won't behave any callback
        // or "normal" method I've tried. Surely running this on every frame will actually cause
        // it to work properly!

        // We overload CoordinatorLayout far too much to rely on any of it's typical
        // listener functionality. Just update all transitions before every draw. Should
        // probably be cheap enough.
        val binding = requireBinding()
        if (__retro) binding.mainNavBar.syncPixelStrip()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        val queueSheetBehavior =
            binding.queueSheet.coordinatorLayoutBehavior as QueueBottomSheetBehavior?

        // The mini player has to show the same bit of the blur as the page behind it
        val under = (binding.playbackSheet.background as? LayerDrawable)?.getDrawable(0)
        (under as? GlassDrawable)?.place(binding.playbackSheet.y.toInt(), binding.root.height)

        val playbackRatio = max(playbackSheetBehavior.calculateSlideOffset(), 0f)
        (under as? GlassDrawable)?.shade = playbackSheetBehavior.glassTint(playbackRatio)
        // Stupid hack to prevent you from sliding the sheet up without closing the speed
        // dial. Filtering out ACTION_MOVE events will cause back gestures to close the
        // speed dial, which is super finicky behavior.
        val rising = playbackRatio > 0f
        if (rising != sheetRising) {
            sheetRising = rising
            updateFabVisibility(
                binding,
                homeModel.songList.value,
                homeModel.isFastScrolling.value,
                homeModel.currentTabType.value,
            )
        }

        val playbackOutRatio = 1 - min(playbackRatio * 2, 1f)

        // Scrolling down slides the nav bar and player away, scrolling up brings them back
        val playerShown: Boolean =
            binding.playbackSheet.isVisible && playbackModel.song.value != null
        val hideDistance: Float =
            max(
                (if (playerShown) playbackSheetBehavior.peekHeight else binding.mainNavBar.height)
                    .toFloat(),
                1f,
            )
        // A relayout can nudge a resting sheet for a frame
        if (
            playbackRatio > 0f &&
                playbackSheetBehavior.state != BackportBottomSheetBehavior.STATE_COLLAPSED
        )
            __hideOffset = 0f
        // Fully hidden stays fully hidden when the player shows up under it
        if (__hideOffset > 0f && __hideOffset >= __hideDistance) __hideOffset = hideDistance
        __hideDistance = hideDistance
        __hideOffset = __hideOffset.coerceIn(0f, hideDistance)
        val hideRatio: Float = __hideOffset / hideDistance
        // Selecting pushes the nav bar away until it ends, what sat on it drops into its place
        val navDrop: Float = navContentHeight * __selectFade
        binding.playbackSheet.translationY =
            max(playbackSheetBehavior.peekHeight * hideRatio, navDrop * (1f - playbackRatio))

        binding.mainActionRow.alpha = playbackOutRatio * (1f - __selectFade)
        binding.mainActionRow.translationY =
            actionRowShift(binding, binding.mainActionRow) - locateLift +
                max(hideDistance * hideRatio, navDrop)
        binding.mainSelectScroller.alpha = playbackOutRatio * __selectFade
        binding.mainSelectScroller.translationY =
            actionRowShift(binding, binding.mainSelectScroller, 0) +
                max(hideDistance * hideRatio, navDrop)
        // Lists get more scroll room so the last songs come out from under the selection panel
        val covered: Int =
            if (!listModel.isSelecting) 0
            else
                resources.getDimensionPixelSize(R.dimen.size_select_panel) +
                    resources.getDimensionPixelSize(R.dimen.spacing_select_gap)
        if (binding.mainExploreContainer.paddingBottom != covered) {
            binding.mainExploreContainer.updatePadding(bottom = covered)
        }
        // Same nav bar stays put over the player, it only hides on scroll
        binding.mainNavBar.translationY = binding.mainNavBar.height * max(hideRatio, __selectFade)
        val playbackInRatio = min(playbackRatio * 3f, 1f)

        val playbackMaxXScaleDelta = maxScaleXDistance / binding.playbackSheet.width
        val playbackEdgeRatio = max(playbackRatio - 0.9f, 0f) / 0.1f
        val playbackBackRatio =
            max(1 - ((1 - binding.playbackSheet.scaleX) / playbackMaxXScaleDelta), 0f)
        val playbackLastStretchRatio = min(playbackEdgeRatio * playbackBackRatio, 1f)
        binding.mainSheetScrim.alpha = playbackLastStretchRatio

        val sheetCornerSize = normalCornerSize * (1 - playbackLastStretchRatio)
        // MaterialShapeDrawable rebuilds its shape and invalidates even for an unchanged size.
        // Keep reading sheet and back-gesture progress every frame, but only apply new shapes.
        if (sheetCornerSize != lastCornerSize) {
            playbackSheetBehavior.sheetBackgroundDrawable.setCornerSize(sheetCornerSize)
            if (queueSheetBehavior == null) {
                (binding.queueSheet.background as MaterialShapeDrawable).shapeAppearanceModel =
                    ShapeAppearanceModel.builder()
                        .setTopLeftCornerSize(normalCornerSize)
                        .setTopRightCornerSize(sheetCornerSize)
                        .build()
            }
            lastCornerSize = sheetCornerSize
        }
        binding.exploreNavHost.isInvisible = playbackLastStretchRatio == 1f
        binding.playbackSheet.translationZ = (1 - playbackLastStretchRatio) * elevationNormal

        if (queueSheetBehavior != null) {
            val queueRatio = max(queueSheetBehavior.calculateSlideOffset(), 0f)
            val queueInRatio = min(queueRatio * 3f, 1f)

            val queueMaxXScaleDelta = maxScaleXDistance / binding.queueSheet.width
            val queueBackRatio =
                max(1 - ((1 - binding.queueSheet.scaleX) / queueMaxXScaleDelta), 0f)

            val queueEdgeRatio = max(queueRatio - 0.9f, 0f) / 0.1f

            val queueBarEdgeRatio = max(queueEdgeRatio - 0.5f, 0f) * 2
            val queueBarBackRatio = max(queueBackRatio - 0.5f, 0f) * 2
            val queueBarRatio = min(queueBarEdgeRatio * queueBarBackRatio, 1f)

            val queuePanelEdgeRatio = min(queueEdgeRatio * 2, 1f)
            val queuePanelBackRatio = min(queueBackRatio * 2, 1f)
            val queuePanelRatio = 1 - min(queuePanelEdgeRatio * queuePanelBackRatio, 1f)

            binding.playbackBarFragment.alpha = step(max(1f - playbackRatio, queueBarRatio))
            // Keeps the mini player out from under the status bar with the queue open
            binding.playbackBarFragment.translationY =
                if (queueRatio > 0f) playbackSheetBehavior.topShift.toFloat() else 0f
            binding.playbackPanelFragment.alpha =
                step(min(sheetPanel(playbackRatio), queuePanelRatio))
            binding.queueFragment.alpha = step(queueInRatio)

            // Closing the queue puts it back on the playing song for next time
            val queueOpen: Boolean =
                queueSheetBehavior.state != BackportBottomSheetBehavior.STATE_COLLAPSED
            if (__queueWasOpen && !queueOpen)
                binding.queueFragment.getFragment<QueueFragment>().showPlaying()
            __queueWasOpen = queueOpen

            if (playbackModel.song.value != null) {
                // Playback sheet intercepts queue sheet touch events, prevent that from
                // occurring by disabling dragging whenever the queue sheet is expanded.
                playbackSheetBehavior.isDraggable =
                    queueSheetBehavior.state == BackportBottomSheetBehavior.STATE_COLLAPSED
            }
        } else {
            // No queue sheet, fade normally based on the playback sheet
            binding.playbackBarFragment.alpha = step(1f - playbackRatio)
            binding.playbackPanelFragment.alpha = sheetPanel(playbackRatio)
        }
        // Fade out the playback bar as the panel expands.
        binding.playbackBarFragment.apply {
            // Prevent interactions when the playback bar fully fades out.
            isInvisible = alpha == 0f
        }

        // Prevent interactions when the playback panel fully fades out.
        binding.playbackPanelFragment.isInvisible = binding.playbackPanelFragment.alpha == 0f

        // Full size lyrics have no queue, it fades away as they open
        val lyricsRatio: Float = playbackModel.lyricsProgress
        // Lyrics rearrange the player themselves
        __playerMorph?.update(if (lyricsRatio > 0f) 0f else playbackRatio)
        lyricsBackCallback?.isEnabled = lyricsRatio > 0f && playbackInRatio > 0.9f
        __queueSelectionBack?.isEnabled =
            playbackSheetBehavior.state == BackportBottomSheetBehavior.STATE_EXPANDED &&
                queueSheetBehavior?.targetState != BackportBottomSheetBehavior.STATE_COLLAPSED &&
                binding.queueFragment.getFragment<QueueFragment>().hasSelection
        if (lyricsRatio > 0f) {
            queueSheetBehavior?.isDraggable = false
            __lyricsLockedQueue = true
        } else if (__lyricsLockedQueue) {
            queueSheetBehavior?.isDraggable = true
            __lyricsLockedQueue = false
        }

        binding.queueSheet.apply {
            // Queue sheet (not queue content) should fade out with the playback panel.
            alpha = playbackInRatio * (1f - lyricsRatio)
            // Prevent interactions when the queue sheet fully fades out.
            binding.queueSheet.isInvisible = alpha == 0f
        }

        // Prevent interactions when the queue content fully fades out.
        binding.queueFragment.isInvisible = binding.queueFragment.alpha == 0f

        if (playbackModel.song.value == null && !__awaitingRestore) {
            // Sometimes lingering drags can un-hide the playback sheet even when we intend to
            // hide it, make sure we keep it hidden.
            tryHideAllSheets()
        }

        // Since the navigation listener is also reliant on the bottom sheets, we must also update
        // it every frame.
        requireNotNull(sheetBackCallback) { "SheetBackPressedCallback was not available" }
            .invalidateEnabled()

        // Stop the FrameLayout containing the fabs from eating touch events elsewhere
        binding.mainFabContainer.isVisible =
            binding.homeNewPlaylistFab.mainFab.isVisible || binding.homeShuffleFab.isVisible

        return true
    }

    override fun onActionSelected(actionItem: SpeedDialActionItem): Boolean {
        when (actionItem.id) {
            R.id.action_new_playlist -> {
                L.d("Creating playlist")
                musicModel.createPlaylist()
            }
            R.id.action_import_playlist -> {
                L.d("Importing playlist")
                musicModel.importPlaylist()
            }
            else -> {}
        }
        // Returning false to close the speed dial results in no animation, manually close instead.
        // Adapted from Material Files: https://github.com/zhanghai/MaterialFiles
        requireBinding().homeNewPlaylistFab.close()
        return true
    }

    private fun askBluetoothPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // Asked once every time the setting gets turned on, the answer resumes us again
        val asked = File(requireContext().noBackupFilesDir, "asked_bluetooth")
        val permission = Manifest.permission.BLUETOOTH_CONNECT
        if (!playbackSettings.headsetAutoplay) {
            asked.delete()
            return
        }
        if (
            ContextCompat.checkSelfPermission(requireContext(), permission) ==
                PackageManager.PERMISSION_GRANTED
        )
            return
        if (asked.exists()) return
        asked.createNewFile()
        bluetoothPermissionLauncher?.launch(permission)
    }

    private fun handleSourceRequest(target: SourceTarget?) {
        if (target == null) return
        homeModel.sourceRequest.consume()
        playbackModel.openMain()
        when (target) {
            SourceTarget.PLAYING_SOURCE -> showPlayingSource()
        }
    }

    private fun showPlayingSource() {
        if (playbackModel.song.value == null) return
        when (val parent = playbackModel.parent.value) {
            is Album ->
                openSource(
                    R.id.album_detail_fragment,
                    AlbumDetailFragmentArgs(parent.uid).toBundle(),
                    detailModel.currentAlbum.value?.uid == parent.uid,
                )
            is Artist ->
                openSource(
                    R.id.artist_detail_fragment,
                    ArtistDetailFragmentArgs(parent.uid).toBundle(),
                    detailModel.currentArtist.value?.uid == parent.uid,
                )
            is Genre ->
                openSource(
                    R.id.genre_detail_fragment,
                    GenreDetailFragmentArgs(parent.uid).toBundle(),
                    detailModel.currentGenre.value?.uid == parent.uid,
                )
            is Playlist ->
                openSource(
                    R.id.playlist_detail_fragment,
                    PlaylistDetailFragmentArgs(parent.uid).toBundle(),
                    detailModel.currentPlaylist.value?.uid == parent.uid,
                )
            else -> {
                openPage(R.id.home_fragment, true)
                val folder: String? = homeModel.folderOfQueue(playbackModel.pagerQueue.value.queue)
                if (folder != null) homeModel.showFolder(folder)
                else homeModel.requestTab(MusicType.SONGS)
            }
        }
        // Page it opens scrolls straight to the song
        homeModel.requestLocate()
    }

    private fun inFolder(): Boolean =
        __destId == R.id.home_fragment && homeModel.place.value.folder != null

    private fun shuffleShown() {
        if (!inFolder()) {
            playbackModel.shuffleAll()
            return
        }
        val songs: List<Song> = homeModel.songList.value
        if (songs.isNotEmpty()) playbackModel.shuffle(songs)
    }

    private fun handlePlaylistsRequest(request: Unit?) {
        if (request == null) return
        homeModel.playlistsRequest.consume()
        openPage(R.id.playlists_fragment, true)
    }

    private fun handleLibraryRequest(request: Unit?) {
        if (request == null) return
        homeModel.libraryRequest.consume()
        homeModel.showCategory(null)
        openPage(R.id.home_fragment, true)
    }

    // Goes there directly, some detail pages crash if asked to show another kind of list
    private fun openSource(destId: Int, args: Bundle, loaded: Boolean) {
        val nav: NavController = requireBinding().exploreNavHost.findNavController()
        // Already on it, only needs the scroll
        if (loaded && nav.currentDestination?.id == destId) return
        nav.navigate(destId, args)
    }

    /** Back from a Home category shows the category overview. */
    private inner class CategoryBackPressedCallback : OnBackPressedCallback(false) {
        fun refresh() {
            isEnabled = __destId == R.id.home_fragment && homeModel.place.value.category != null
        }

        override fun handleOnBackPressed() {
            // Out of a folder is back to the folder list first
            homeModel.showCategory(
                HomeCategory.FOLDERS.takeIf { homeModel.place.value.folder != null },
            )
        }
    }

    /** Runs the configured back action once there is nothing left to close or pop. */
    private inner class RootBackPressedCallback : OnBackPressedCallback(false) {
        fun refresh() {
            val atTop = binding?.exploreNavHost?.findNavController()?.previousBackStackEntry == null
            isEnabled = atTop && gestureSettings.backAction() != BackAction.DEFAULT
        }

        override fun handleOnBackPressed() {
            when (gestureSettings.backAction()) {
                BackAction.OPEN_PLAYER ->
                    if (playbackModel.song.value != null) playbackModel.openPlayback()
                    else passThrough()
                BackAction.GO_TO_PLAYING ->
                    if (playbackModel.song.value != null) showPlayingSource() else passThrough()
                BackAction.DO_NOTHING,
                BackAction.DEFAULT -> {}
            }
        }

        private fun passThrough() {
            isEnabled = false
            requireActivity().onBackPressedDispatcher.onBackPressed()
            isEnabled = true
        }
    }

    private fun onNavItemSelected(itemId: Int): Boolean {
        closePlayerForNav()
        requireBinding().mainExploreContainer.dropCover()
        when (itemId) {
            R.id.nav_home -> openPage(R.id.home_fragment, false)
            R.id.nav_search -> {
                openPage(R.id.search_fragment, false)
                // Keyboard comes up on the first tap too
                homeModel.requestSearchFocus()
            }
            R.id.nav_playlists -> openPage(R.id.playlists_fragment, false)
            R.id.nav_settings -> openPage(R.id.settings_page, false)
        }
        return true
    }

    // Clicking the current page again takes the user to what it shows by default
    private fun onNavItemReselected(itemId: Int) {
        // With the player up, tapping the current page just brings that page back
        if (closePlayerForNav()) return
        when (itemId) {
            R.id.nav_home -> {
                openPage(R.id.home_fragment, true)
                homeModel.showHome()
            }
            R.id.nav_search -> {
                openPage(R.id.search_fragment, true)
                homeModel.requestSearchFocus()
            }
            R.id.nav_playlists -> openPage(R.id.playlists_fragment, true)
        }
    }

    private fun closePlayerForNav(): Boolean {
        val behavior = requireBinding().playbackSheet.coordinatorLayoutBehavior
        val sheet: PlaybackBottomSheetBehavior<*> =
            behavior as? PlaybackBottomSheetBehavior<*> ?: return false
        if (
            sheet.targetState == BackportBottomSheetBehavior.STATE_COLLAPSED ||
                sheet.targetState == BackportBottomSheetBehavior.STATE_HIDDEN
        )
            return false
        playbackModel.openMain()
        return true
    }

    // The Settings tab can't open pages, menus or playlist dialogs asked for by the player,
    // so Home goes underneath and picks them up
    private fun leaveSettingsFor(pending: Any?) {
        if (pending != null && __destId == R.id.settings_page) openPage(R.id.home_fragment, false)
    }

    // Swiping follows the order of the nav bar
    private fun neighbourPage(direction: Int): Int? {
        val pages: List<Int> = LayoutArea.NAV.shown(requireContext()).mapNotNull { PAGES[it] }
        val current: Int = pages.indexOf(__page)
        // On a page whose tab is hidden
        if (current < 0) return R.id.home_fragment
        return pages.getOrNull(current + direction)
    }

    // The swipe already was the animation, a page transition on top of it flashes black
    private fun swipeTo(page: Int) {
        val binding = requireBinding()
        val host: FragmentManager =
            binding.exploreNavHost.getFragment<NavHostFragment>().childFragmentManager
        val stilled = mutableMapOf<Fragment, () -> Unit>()
        val stillNew =
            object : FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentViewCreated(
                    fm: FragmentManager,
                    f: Fragment,
                    v: View,
                    savedInstanceState: Bundle?,
                ) {
                    stilled.getOrPut(f) { f.stillTransitions() }
                }
            }
        host.fragments.forEach { stilled.getOrPut(it) { it.stillTransitions() } }
        host.registerFragmentLifecycleCallbacks(stillNew, true)
        openPage(page, false)
        host.executePendingTransactions()
        host.unregisterFragmentLifecycleCallbacks(stillNew)
        // Normal navigation animates as before
        binding.root.post { stilled.values.forEach { it() } }
    }

    /** Turns the page transitions off, run the result to get them back. */
    private fun Fragment.stillTransitions(): () -> Unit {
        val enter: Any? = enterTransition
        val exit: Any? = exitTransition
        val back: Any? = returnTransition
        val reenter: Any? = reenterTransition
        enterTransition = null
        exitTransition = null
        returnTransition = null
        reenterTransition = null
        return {
            enterTransition = enter
            exitTransition = exit
            returnTransition = back
            reenterTransition = reenter
        }
    }

    // Every page keeps its own back stack, so going back to one restores where it was left
    private fun openPage(destId: Int, reset: Boolean) {
        val nav: NavController = requireBinding().exploreNavHost.findNavController()
        if (__page != destId) {
            requireBinding().mainExploreContainer.snapshot()
            val options: NavOptions =
                NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .setRestoreState(!reset)
                    .setPopUpTo(R.id.home_fragment, false, true)
                    .build()
            nav.navigate(destId, null, options)
        }
        if (reset) nav.popBackStack(destId, false)
    }

    private fun syncNavSelection() {
        val binding = binding ?: return
        val itemId =
            when (binding.exploreNavHost.findNavController().currentDestination?.id) {
                R.id.search_fragment -> R.id.nav_search
                R.id.playlists_fragment -> R.id.nav_playlists
                R.id.home_fragment -> R.id.nav_home
                R.id.settings_page -> R.id.nav_settings
                else -> return
            }
        binding.mainNavBar.menu.findItem(itemId)?.isChecked = true
    }

    private fun onExploreNavigate() {
        listModel.dropSelection()
        updateFabVisibility(
            requireBinding(),
            homeModel.songList.value,
            homeModel.isFastScrolling.value,
            homeModel.currentTabType.value,
        )
    }

    private fun updateCurrentTab(tabType: MusicType) {
        val binding = requireBinding()
        syncNavSelection()
        updateFabVisibility(
            binding,
            homeModel.songList.value,
            homeModel.isFastScrolling.value,
            tabType,
        )
    }

    private fun updateIndexerState(state: IndexingState?) {
        if (state is IndexingState.Completed && state.error == null) {
            L.d("Received ok response")
            val binding = requireBinding()
            // Library is in, if the saved song still isn't back shortly it never will be
            if (__awaitingRestore) binding.root.postDelayed(::giveUpAwaitingRestore, 2500L)
            updateFabVisibility(
                binding,
                homeModel.songList.value,
                homeModel.isFastScrolling.value,
                homeModel.currentTabType.value,
            )
        }
    }

    private fun updateFab(songs: List<Song>, isFastScrolling: Boolean) {
        val binding = requireBinding()
        updateFabVisibility(binding, songs, isFastScrolling, homeModel.currentTabType.value)
    }

    // No point in any of these buttons with an empty library
    private fun updateActionRow() {
        val binding = binding ?: return
        val selecting: Boolean = listModel.isSelecting
        val onPage: Boolean = __destId == R.id.home_fragment
        val overview: Boolean = __destId == R.id.home_fragment && homeModel.place.value.isMenu
        val rowAllowed: Boolean = onPage && !overview && !homeModel.empty.value
        val rowWasShown: Boolean = binding.mainActionRow.isVisible
        // Both rows stay up while they cross-fade
        binding.mainActionRow.isVisible = rowAllowed && (!selecting || __selectFading)
        binding.mainSelectScroller.isVisible = selecting || __selectFading
        val target: Float = if (selecting) 1f else 0f
        // Cross-fades already ease in, only a row that just shows up gets the pop
        if (target == __selectFadeTarget && !rowWasShown && binding.mainActionRow.isVisible)
            if (requireContext().isGlass) {
                __popAnim?.cancel()
                __popAnim = popIn(binding.mainActionRow.children.toList())
            }
        if (target == __selectFadeTarget) return
        // The bar fades in, its buttons also grow
        if (target == 1f && requireContext().isGlass) {
            __selectPopAnim?.cancel()
            __selectPopAnim = popIn(binding.mainSelectScroller.allButtons())
        }
        __selectFadeTarget = target
        __selectFadeAnim?.cancel()
        __selectFading = true
        binding.mainActionRow.isVisible = rowAllowed
        binding.mainSelectScroller.isVisible = true
        __selectFadeAnim =
            ValueAnimator.ofFloat(__selectFade, target).apply {
                duration = 220
                pixelSteps(requireContext())
                addUpdateListener {
                    __selectFade = it.animatedValue as Float
                    // Pre-draw applies the alphas, make sure a frame happens
                    binding.mainSelectScroller.invalidate()
                }
                doOnEnd {
                    // A newer fade took over (this one got cancelled)
                    if (__selectFadeTarget != target) return@doOnEnd
                    __selectFade = target
                    __selectFading = false
                    updateActionRow()
                }
                start()
            }
    }

    // The user picks the order and what's shown for all of these
    private fun arrangeButtons(binding: FragmentMainBinding) {
        val context = requireContext()
        val menu = binding.mainNavBar.menu
        val ids =
            mapOf(
                "home" to R.id.nav_home,
                "search" to R.id.nav_search,
                "playlists" to R.id.nav_playlists,
                "settings" to R.id.nav_settings,
            )
        val tabs = ids.mapValues { (_, id) -> menu.findItem(id).let { Pair(it.title, it.icon) } }
        menu.clear()
        for (key in LayoutArea.NAV.shown(context)) {
            val (title, icon) = tabs.getValue(key)
            menu.add(0, ids.getValue(key), 0, title).icon = icon
        }

        LayoutArea.ACTION_ROW.arrange(
            context,
            mapOf(
                "shuffle" to binding.actionShuffle,
                "play" to binding.actionPlay,
                "locate" to binding.actionLocate,
                "search" to binding.actionSearch,
                "select" to binding.actionSelect,
                "more" to binding.actionMore,
            ),
            binding.mainActionRow,
        )

        val top = binding.selPlaylistAdd.parent as ViewGroup
        val bottom = binding.selAlbumArt.parent as ViewGroup
        LayoutArea.SELECTION.arrange(
            context,
            mapOf(
                "playlist" to binding.selPlaylistAdd,
                "add_queue" to binding.selQueuePick,
                "queue" to binding.selQueueAdd,
                "next" to binding.selPlayNext,
                "mix" to binding.selMix,
                "delete" to binding.selDelete,
                "art" to binding.selAlbumArt,
                "tags" to binding.selEditTags,
                "rate" to binding.selRate,
                "more" to binding.selMore,
            ),
            top,
            bottom,
        )
    }

    private fun setupSelectionRow(binding: FragmentMainBinding) {
        binding.selPlayNext.setShuffleListener { shuffled ->
            playbackModel.playNext(listModel.takeSelection().orShuffled(shuffled))
            requireContext().showToast(R.string.lng_play_next)
        }
        binding.selQueueAdd.setShuffleListener { shuffled ->
            playbackModel.addToQueue(listModel.takeSelection().orShuffled(shuffled))
            requireContext().showToast(R.string.lng_queue_added)
        }
        binding.selQueuePick.setShuffleListener { shuffled ->
            pickQueue(slots, listModel.peekSelection().orShuffled(shuffled)) {
                listModel.dropSelection()
            }
        }
        binding.selMix.setOnClickListener {
            playbackModel.mixIntoQueue(listModel.takeSelection())
            requireContext().showToast(R.string.lng_queue_added)
        }
        binding.selPlaylistAdd.setOnClickListener {
            musicModel.addToPlaylist(listModel.takeSelection())
        }
        binding.selRate.setOnClickListener {
            val songs: List<Song> = listModel.peekSelection()
            val labels: Array<String> =
                arrayOf(getString(R.string.lbl_rating_none)) + (1..5).map { "★ $it" }.toTypedArray()
            SfxDialogBuilder(requireContext())
                .setTitle(R.string.lbl_rate_selection)
                .setItems(labels) { _, rating -> homeModel.rateAll(songs, rating) }
                .show()
        }
        binding.selRate.rateOnHold(
            requireActivity().onBackPressedDispatcher,
            { homeModel.commonRating(listModel.peekSelection()) },
        ) { rating ->
            homeModel.rateAll(listModel.peekSelection(), rating)
        }
        binding.selEditTags.setOnClickListener {
            val song: Song = singleSelectedSong() ?: return@setOnClickListener
            TagEditDialog.newInstance(song)
                .show(requireActivity().supportFragmentManager, "tag_edit")
        }
        binding.selMore.setOnClickListener {
            val song: Song? = singleSelectedSong()
            if (song != null) listModel.openMenu(R.menu.song, song, homeModel.playWith)
            else listModel.openMenu(R.menu.selection, listModel.peekSelection())
        }
        binding.selAll.setOnClickListener { listModel.selectAllShown() }
        binding.selClose.setOnClickListener { listModel.dropSelection() }
        binding.selDelete.setOnClickListener { deleteSelection() }
        binding.selAlbumArt.setOnClickListener {
            val activity = requireActivity()
            val playlist: Playlist? = listModel.selected.value.singleOrNull() as? Playlist
            if (playlist != null) {
                CoverSearch(activity).show(playlist.name.resolve(activity)) { bytes ->
                    savePlaylistCover(activity.applicationContext, playlist, bytes)
                }
                return@setOnClickListener
            }
            val song: Song = singleSelectedSong() ?: return@setOnClickListener
            CoverSearch(activity).show(coverSearchTerm(activity, song)) { bytes ->
                saveSongCover(activity.applicationContext, song, bytes)
            }
        }
    }

    private fun deleteSelection() {
        val songs: List<Song> = listModel.selected.value.filterIsInstance<Song>()
        if (songs.isEmpty()) return
        val playlist: Playlist? =
            detailModel.currentPlaylist.value.takeIf { __destId == R.id.playlist_detail_fragment }
        // Everywhere else is the library, where delete means the file
        if (playlist == null) {
            requireContext().confirmDelete(songs.size) { deleteSongs(songs) }
            return
        }
        requireContext()
            .confirmRemove(
                R.string.lng_remove_from_playlist,
                songs.size,
                onRemove = {
                    musicModel.removeFromPlaylist(playlist, songs)
                    listModel.dropSelection()
                },
                onDeleteFiles = { deleteSongs(songs) },
            )
    }

    // Gone from the lists right away, the files and the reload follow in the background
    private fun deleteSongs(songs: List<Song>) {
        RetroSfx.play(Sfx.DELETE)
        listModel.dropSelection()
        hideNow(songs)
        musicModel.deleteSongs(songs) { refused ->
            // What the app can't delete itself, the system asks about
            val host: Context? = if (isAdded) context else null
            if (host == null) musicModel.reloadQuietly()
            else deleteLauncher.requestDelete(host, refused, ::onFilesDeleted)
        }
    }

    // Out of every list on screen at once, the library and the queue catch up behind
    private fun hideNow(songs: List<Song>) {
        val uids: Set<Music.UID> = songs.mapTo(HashSet()) { it.uid }
        hideIn(requireActivity().window.decorView, uids)
    }

    private fun hideIn(view: View, uids: Set<Music.UID>) {
        if (view is RecyclerView) {
            // The cover pager moves the playing song when its pages shift
            if (view.parent is ViewPager2) return
            val adapter: RecyclerView.Adapter<*>? = view.adapter
            val adapters: List<RecyclerView.Adapter<*>> =
                if (adapter is ConcatAdapter) adapter.adapters else listOfNotNull(adapter)
            for (each: RecyclerView.Adapter<*> in adapters) (each as? FlexibleListAdapter<*, *>)
                ?.removeNow { it is Song && it.uid in uids }
            return
        }
        if (view !is ViewGroup) return
        for (at: Int in 0 until view.childCount) hideIn(view.getChildAt(at), uids)
    }

    private fun onFilesDeleted() {
        musicModel.reloadQuietly()
    }

    private fun singleSelectedSong(): Song? = listModel.selected.value.singleOrNull() as? Song

    // Actions that only make sense for one song are disabled on multiple selections
    private fun updateSelectionRow(selected: List<Music>) {
        val binding = binding ?: return
        updateActionRow()
        // Leaves the bar as it was while it fades out
        if (!listModel.isSelecting) return
        val total: Int = maxOf(listModel.selectableCount(), selected.size)
        binding.selCount.text = getString(R.string.fmt_selected_of, selected.size, total)
        binding.selAll.isChecked = total > 0 && selected.size == total
        val single: Boolean = selected.singleOrNull() is Song
        binding.selEditTags.isEnabled = single
        binding.selEditTags.alpha = if (single) 1f else 0.38f
        val artOk: Boolean = selected.singleOrNull().let { it is Song || it is Playlist }
        binding.selAlbumArt.isEnabled = artOk
        binding.selAlbumArt.alpha = if (artOk) 1f else 0.38f
        val any: Boolean = selected.isNotEmpty()
        for (button in
            listOf(
                binding.selPlaylistAdd,
                binding.selQueuePick,
                binding.selQueueAdd,
                binding.selPlayNext,
                binding.selMix,
                binding.selRate,
                binding.selMore,
            )) {
            button.isEnabled = any
            button.alpha = if (any) 1f else 0.38f
        }
        val onlySongs: Boolean = any && selected.all { it is Song }
        binding.selDelete.isEnabled = onlySongs
        binding.selDelete.alpha = if (onlySongs) 1f else 0.38f
    }

    private fun updateFabVisibility(
        binding: FragmentMainBinding,
        songs: List<Song>,
        isFastScrolling: Boolean,
        tabType: MusicType,
    ) {
        // If there are no songs, it's likely that the library has not been loaded, so
        // displaying the shuffle FAB makes no sense. We also don't want the fast scroll
        // popup to overlap with the FAB, so we hide the FAB when fast scrolling too.
        if (shouldHideAllFabs(binding, songs, isFastScrolling)) {
            L.d("Hiding fab: [empty: ${songs.isEmpty()} scrolling: $isFastScrolling]")
            forceHideAllFabs()
        } else {
            if (tabType != MusicType.PLAYLISTS) {
                if (binding.homeShuffleFab.isOrWillBeShown) {
                    return
                }

                if (binding.homeNewPlaylistFab.mainFab.isOrWillBeShown) {
                    L.d("Animating transition")
                    binding.homeNewPlaylistFab.hide(
                        object : FloatingActionButton.OnVisibilityChangedListener() {
                            override fun onHidden(fab: FloatingActionButton) {
                                super.onHidden(fab)
                                if (
                                    shouldHideAllFabs(
                                        binding,
                                        homeModel.songList.value,
                                        homeModel.isFastScrolling.value,
                                    )
                                ) {
                                    return
                                }
                                // Shuffle lives in the action row now
                            }
                        },
                    )
                } else {
                    L.d("Showing immediately")
                    // Shuffle lives in the action row now
                }
            } else {
                L.d("Showing playlist button")
                if (binding.homeNewPlaylistFab.mainFab.isOrWillBeShown) {
                    return
                }

                if (binding.homeShuffleFab.isOrWillBeShown) {
                    L.d("Animating transition")
                    binding.homeShuffleFab.hide(
                        object : FloatingActionButton.OnVisibilityChangedListener() {
                            override fun onHidden(fab: FloatingActionButton) {
                                super.onHidden(fab)
                                if (
                                    shouldHideAllFabs(
                                        binding,
                                        homeModel.songList.value,
                                        homeModel.isFastScrolling.value,
                                    )
                                ) {
                                    return
                                }
                                binding.homeNewPlaylistFab.show()
                            }
                        },
                    )
                } else {
                    L.d("Showing immediately")
                    binding.homeNewPlaylistFab.show()
                }
            }
        }
    }

    private fun shouldHideAllFabs(
        binding: FragmentMainBinding,
        songs: List<Song>,
        isFastScrolling: Boolean,
    ) =
        binding.exploreNavHost.findNavController().currentDestination?.id !=
            R.id.playlists_fragment || sheetRising == true || songs.isEmpty() || isFastScrolling

    private fun forceHideAllFabs() {
        val binding = requireBinding()
        if (binding.homeShuffleFab.isOrWillBeShown) {
            FAB_HIDE_FROM_USER_FIELD.invoke(binding.homeShuffleFab, null, false)
        }
        if (binding.homeNewPlaylistFab.isOpen) {
            binding.homeNewPlaylistFab.close()
        }
        if (binding.homeNewPlaylistFab.mainFab.isOrWillBeShown) {
            FAB_HIDE_FROM_USER_FIELD.invoke(binding.homeNewPlaylistFab.mainFab, null, false)
        }
    }

    private fun updateSpeedDial(open: Boolean) {
        requireNotNull(speedDialBackCallback) { "SpeedDialBackPressedCallback was not available" }
            .invalidateEnabled(open)
        val binding = requireBinding()
        binding.mainScrim.isInvisible = !open
        binding.sheetScrim.isInvisible = !open
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongAlbumDetails,
            is Show.ArtistDetails,
            is Show.AlbumDetails -> playbackModel.openMain()
            is Show.SongDetails,
            is Show.SongArtistDecision,
            is Show.AlbumArtistDecision,
            is Show.GenreDetails,
            is Show.PlaylistDetails,
            null -> {}
        }
    }

    private fun handleShowOuter(outer: Outer?) {
        when (outer) {
            is Outer.Settings -> openPage(R.id.settings_page, false)
            is Outer.About -> findNavController().navigateSafe(MainFragmentDirections.about())
            null -> return
        }
        homeModel.showOuter.consume()
    }

    private fun updateUpNext(pager: PagerQueue) {
        val next: Song? = pager.queue.getOrNull(pager.index + 1)
        val context: Context = requireContext()
        val binding = requireBinding()
        binding.queueTitle?.text = next?.name?.resolve(context) ?: getString(R.string.lbl_queue)
        binding.queueArtist?.isVisible = next != null
        binding.queueArtist?.text = next?.artists?.resolveNames(context)
    }

    private fun updateSong(song: Song?) {
        if (song != null) {
            __awaitingRestore = false
            launchMemory.hadSong = true
            tryShowSheets()
        } else if (!__awaitingRestore) {
            tryHideAllSheets()
        }
    }

    private fun giveUpAwaitingRestore() {
        if (!__awaitingRestore) return
        __awaitingRestore = false
        if (binding != null && playbackModel.song.value == null) {
            launchMemory.hadSong = false
            tryHideAllSheets()
        }
    }

    private fun askAboutQueued(command: PlaybackCommand?) {
        if (command == null || __queuedDialog?.isShowing == true) return
        val context = requireContext()
        val makeDefault = MaterialCheckBox(context)
        makeDefault.setText(R.string.lbl_queued_default)
        val box = FrameLayout(context)
        val side: Int = (20 * resources.displayMetrics.density).toInt()
        box.setPadding(side, 0, side, 0)
        box.addView(makeDefault)
        __queuedDialog =
            SfxDialogBuilder(context)
                .setTitle(R.string.lbl_queued_title)
                .setView(box)
                .setPositiveButton(R.string.lbl_queued_keep) { _, _ ->
                    playbackModel.playQueued(true, makeDefault.isChecked)
                }
                .setNegativeButton(R.string.lbl_queued_fresh) { _, _ ->
                    playbackModel.playQueued(false, makeDefault.isChecked)
                }
                .setOnCancelListener { playbackModel.queuedPrompt.consume() }
                .show()
    }

    private fun handlePanel(panel: OpenPanel?) {
        if (panel == null) return
        L.d("Trying to update panel to $panel")
        when (panel) {
            OpenPanel.MAIN -> tryClosePlaybackPanel()
            OpenPanel.PLAYBACK -> tryOpenPlaybackPanel()
            OpenPanel.QUEUE -> tryOpenQueuePanel()
            OpenPanel.QUEUE_TOGGLE -> tryToggleQueuePanel()
        }
        playbackModel.openPanel.consume()
    }

    private fun tryOpenPlaybackPanel() {
        val binding = requireBinding()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior

        if (playbackSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_COLLAPSED) {
            // Playback sheet is not expanded and not hidden, we can expand it.
            L.d("Expanding playback sheet")
            playbackSheetBehavior.state = BackportBottomSheetBehavior.STATE_EXPANDED
            return
        }

        val queueSheetBehavior =
            (binding.queueSheet.coordinatorLayoutBehavior ?: return) as QueueBottomSheetBehavior
        if (
            playbackSheetBehavior.state == BackportBottomSheetBehavior.STATE_EXPANDED &&
                queueSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_EXPANDED
        ) {
            // Queue sheet and playback sheet is expanded, close the queue sheet so the
            // playback panel can shown.
            L.d("Collapsing queue sheet")
            queueSheetBehavior.state = BackportBottomSheetBehavior.STATE_COLLAPSED
        }
    }

    private fun tryClosePlaybackPanel() {
        val binding = requireBinding()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        if (playbackSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_EXPANDED) {
            // Playback sheet (and possibly queue) needs to be collapsed.
            L.d("Collapsing playback and queue sheets")
            val queueSheetBehavior =
                binding.queueSheet.coordinatorLayoutBehavior as QueueBottomSheetBehavior?
            playbackSheetBehavior.state = BackportBottomSheetBehavior.STATE_COLLAPSED
            queueSheetBehavior?.state = BackportBottomSheetBehavior.STATE_COLLAPSED
        }
    }

    private fun tryOpenQueuePanel() {
        val binding = requireBinding()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        val queueSheetBehavior =
            (binding.queueSheet.coordinatorLayoutBehavior ?: return) as QueueBottomSheetBehavior
        if (
            playbackSheetBehavior.state == BackportBottomSheetBehavior.STATE_EXPANDED &&
                queueSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_COLLAPSED
        ) {
            // Playback sheet is expanded and queue sheet is collapsed, we can expand it.
            queueSheetBehavior.state = BackportBottomSheetBehavior.STATE_EXPANDED
        }
    }

    private fun tryToggleQueuePanel() {
        val queueSheetBehavior =
            binding?.queueSheet?.coordinatorLayoutBehavior as QueueBottomSheetBehavior? ?: return
        if (queueSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_EXPANDED)
            queueSheetBehavior.state = BackportBottomSheetBehavior.STATE_COLLAPSED
        else tryOpenQueuePanel()
    }

    private fun openQueueFromNav() {
        val binding = binding ?: return
        val player = binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        // Nothing playing, so no queue either
        if (player.targetState == BackportBottomSheetBehavior.STATE_HIDDEN) return
        if (player.state == BackportBottomSheetBehavior.STATE_EXPANDED) {
            tryOpenQueuePanel()
            return
        }
        // The queue can only open once the player is all the way up
        __queueAfterOpen = true
        player.state = BackportBottomSheetBehavior.STATE_EXPANDED
    }

    private fun tryShowSheets() {
        val binding = requireBinding()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        if (playbackSheetBehavior.targetState == BackportBottomSheetBehavior.STATE_HIDDEN) {
            L.d("Unhiding and enabling playback sheet")
            val queueSheetBehavior =
                binding.queueSheet.coordinatorLayoutBehavior as QueueBottomSheetBehavior?
            // Queue sheet behavior is either collapsed or expanded, no hiding needed
            queueSheetBehavior?.isDraggable = true
            playbackSheetBehavior.apply {
                // Make sure the view is draggable, at least until the draw checks kick in.
                isDraggable = true
                state = BackportBottomSheetBehavior.STATE_COLLAPSED
            }
        }
    }

    private fun tryHideAllSheets() {
        val binding = requireBinding()
        val playbackSheetBehavior =
            binding.playbackSheet.coordinatorLayoutBehavior as PlaybackBottomSheetBehavior
        if (playbackSheetBehavior.targetState != BackportBottomSheetBehavior.STATE_HIDDEN) {
            val queueSheetBehavior =
                binding.queueSheet.coordinatorLayoutBehavior as QueueBottomSheetBehavior?

            L.d("Hiding and disabling playback and queue sheets")

            // Make both bottom sheets non-draggable so the user can't halt the hiding event.
            queueSheetBehavior?.apply {
                isDraggable = false
                state = BackportBottomSheetBehavior.STATE_COLLAPSED
            }

            playbackSheetBehavior.apply {
                isDraggable = false
                state = BackportBottomSheetBehavior.STATE_HIDDEN
            }
        }
    }

    private class SheetBackPressedCallback(
        private val playbackSheetBehavior: PlaybackBottomSheetBehavior<*>,
        private val queueSheetBehavior: QueueBottomSheetBehavior<*>?,
    ) : OnBackPressedCallback(false) {
        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            if (queueSheetShown()) {
                unlikelyToBeNull(queueSheetBehavior).startBackProgress(backEvent)
            }

            if (playbackSheetShown()) {
                playbackSheetBehavior.startBackProgress(backEvent)
                return
            }
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (queueSheetShown()) {
                unlikelyToBeNull(queueSheetBehavior).updateBackProgress(backEvent)
                return
            }

            if (playbackSheetShown()) {
                playbackSheetBehavior.updateBackProgress(backEvent)
                return
            }
        }

        override fun handleOnBackPressed() {
            if (queueSheetShown()) {
                unlikelyToBeNull(queueSheetBehavior).handleBackInvoked()
                return
            }

            if (playbackSheetShown()) {
                playbackSheetBehavior.handleBackInvoked()
                return
            }
        }

        override fun handleOnBackCancelled() {
            if (queueSheetShown()) {
                unlikelyToBeNull(queueSheetBehavior).cancelBackProgress()
                return
            }

            if (playbackSheetShown()) {
                playbackSheetBehavior.cancelBackProgress()
                return
            }
        }

        fun invalidateEnabled() {
            isEnabled = queueSheetShown() || playbackSheetShown()
        }

        private fun playbackSheetShown() =
            playbackSheetBehavior.targetState != BackportBottomSheetBehavior.STATE_COLLAPSED &&
                playbackSheetBehavior.targetState != BackportBottomSheetBehavior.STATE_HIDDEN

        private fun queueSheetShown() =
            queueSheetBehavior != null &&
                playbackSheetBehavior.state == BackportBottomSheetBehavior.STATE_EXPANDED &&
                queueSheetBehavior.targetState != BackportBottomSheetBehavior.STATE_COLLAPSED
    }

    private class DetailBackPressedCallback(private val detailModel: DetailViewModel) :
        OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (detailModel.dropPlaylistEdit()) {
                L.d("Dropped playlist edits")
            }
        }

        fun invalidateEnabled(playlistEdit: List<Song>?) {
            isEnabled = playlistEdit != null
        }
    }

    private class SelectionBackPressedCallback(private val listModel: ListViewModel) :
        OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (listModel.dropSelection()) {
                L.d("Dropped selection")
            }
        }

        fun invalidateEnabled() {
            isEnabled = listModel.isSelecting
        }
    }

    private inner class SpeedDialBackPressedCallback : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val binding = requireBinding()
            if (binding.homeNewPlaylistFab.isOpen) {
                binding.homeNewPlaylistFab.close()
            }
        }

        fun invalidateEnabled(open: Boolean) {
            isEnabled = open
        }
    }

    private companion object {
        val PAGES: Map<String, Int> =
            mapOf(
                "home" to R.id.home_fragment,
                "playlists" to R.id.playlists_fragment,
                "search" to R.id.search_fragment,
                "settings" to R.id.settings_page,
            )
        val PAGE_IDS: Set<Int> = PAGES.values.toSet()
        const val ACTION_ROW_GAP = 8
        const val RESTORE_GIVE_UP_MS = 15000L
        const val MAX_SCROLL_STEP = 150

        val FAB_HIDE_FROM_USER_FIELD: Method by
            lazyReflectedMethod(
                FloatingActionButton::class,
                "hide",
                FloatingActionButton.OnVisibilityChangedListener::class,
                Boolean::class,
            )
    }
}
