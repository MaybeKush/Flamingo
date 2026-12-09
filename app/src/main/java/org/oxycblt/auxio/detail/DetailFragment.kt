/*
 * Copyright (c) 2024 Auxio Project
 * DetailFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.detail

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.transition.MaterialSharedAxis
import java.io.File
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.oxycblt.auxio.BuildConfig
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentDetailBinding
import org.oxycblt.auxio.detail.list.AlbumDetailListAdapter
import org.oxycblt.auxio.detail.list.ArtistDetailListAdapter
import org.oxycblt.auxio.detail.list.DetailListAdapter
import org.oxycblt.auxio.detail.list.GenreDetailListAdapter
import org.oxycblt.auxio.detail.list.PlaylistDetailListAdapter
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PinchZoomListener
import org.oxycblt.auxio.list.recycler.ZoomController
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.ui.Ghost
import org.oxycblt.auxio.ui.HeroSource
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.acrylic.AcrylicColors
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.AcrylicHeader
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.acrylicPage
import org.oxycblt.auxio.ui.acrylic.applyAcrylic
import org.oxycblt.auxio.ui.acrylic.boundsIn
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.acrylic.onPlacesChanged
import org.oxycblt.auxio.ui.acrylic.swatchOver
import org.oxycblt.auxio.ui.acrylic.tintButtonsOver
import org.oxycblt.auxio.ui.acrylic.tintPill
import org.oxycblt.auxio.ui.coverGhost
import org.oxycblt.auxio.ui.fly
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.liveGlass
import org.oxycblt.auxio.ui.glass.popIn
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.ui.spotOf
import org.oxycblt.auxio.ui.textGhost
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.getDimenPixels
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

abstract class DetailFragment<P : MusicParent, C : Music> :
    ListFragment<C, FragmentDetailBinding>(),
    DetailListAdapter.Listener<C>,
    AppBarLayout.OnOffsetChangedListener {
    protected val detailModel: DetailViewModel by activityViewModels()
    protected val homeModel: HomeViewModel by activityViewModels()
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()

    private var spacingSmall = 0
    private var spacingTop = 0
    private var lastHadDualPane = false
    private var lastWasScrolled = false
    private var __scrollRatio = 0f
    private var __hero: HeroSource? = null
    private var __backListener: NavController.OnDestinationChangedListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastHadDualPane = savedInstanceState?.getBoolean(KEY_DUAL_PANE) ?: false
        lastWasScrolled = savedInstanceState?.getBoolean(KEY_SCROLLED) ?: false
        // Detail transitions are always on the X axis. Shared element transitions are more
        // semantically correct, but are also too buggy to be sensible.
        enterTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, true).pixelSteps(requireContext())
        returnTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, false).pixelSteps(requireContext())
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true).pixelSteps(requireContext())
        reenterTransition =
            MaterialSharedAxis(MaterialSharedAxis.Z, false).pixelSteps(requireContext())
    }

    override fun onCreateBinding(inflater: LayoutInflater) = FragmentDetailBinding.inflate(inflater)

    abstract fun getDetailListAdapter(): DetailListAdapter

    abstract fun getToolbarParent(): P?

    /** The rows of this screen in display order, used to find the playing song. */
    protected abstract fun getLocateItems(): List<Item>

    private var __lastLocate = 0L
    private var __pendingLocateAt = 0L

    private fun locatePlaying(): Boolean {
        val song: Song = playbackModel.song.value ?: return false
        val pos: Int = getLocateItems().indexOf(song)
        if (pos == -1) return false
        val binding = requireBinding()
        binding.detailAppbar?.setExpanded(false, false)
        // No smooth scrolling, jumps straight there
        (binding.detailRecycler.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(
            pos,
            binding.detailRecycler.height / 3,
        )
        return true
    }

    private fun handleLocateRequest(request: Long) {
        if (request == 0L || request == __lastLocate) return
        __lastLocate = request
        if (SystemClock.elapsedRealtime() - request > 1500) return
        __pendingLocateAt = request
        tryPendingLocate()
    }

    // The list can still be loading when the request arrives, so retry as it fills
    private fun tryPendingLocate() {
        if (__pendingLocateAt == 0L) return
        if (SystemClock.elapsedRealtime() - __pendingLocateAt > 1500) {
            __pendingLocateAt = 0L
            return
        }
        if (!locatePlaying()) return
        __pendingLocateAt = 0L
        homeModel.reportLocated()
    }

    override fun getSelectionToolbar(binding: FragmentDetailBinding) =
        binding.detailSelectionToolbar

    @Inject lateinit var acrylicColors: AcrylicColors
    private var __backdrop: AcrylicHeader? = null
    private var __glass: GlassDrawable? = null
    private var __popAnim: ValueAnimator? = null
    private var __retro = false
    private var __glassFades: List<Pair<View, GlassDrawable>> = listOf()
    private var __paletteJob: Job? = null
    private var __palette: AcrylicPalette? = null
    private var __listScroll = 0
    private var __barScroll = 0

    override fun onBindingCreated(binding: FragmentDetailBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)
        // The straightforward "lets save the instance state from the view state"
        // method won't work due to android lifecycle restrictions. Populate in-memory
        // state as a backup for the saved instance state bundle.
        saveStateInMemory(binding)

        // --- UI SETUP ---
        binding.detailAppbar?.addOnOffsetChangedListener(this)

        val pane = binding.detailPane
        if (pane != null) {
            // 2-pane layout, re-adjust toolbar and pane to insets but not recycler,
            // it applies its own insets
            binding.detailToolbar.setOnApplyWindowInsetsListener { view, insets ->
                view.updatePadding(top = insets.systemBarInsetsCompat.top)
                insets
            }
            // prevents duplicate titles
            // not needed for buttons since they are not in the dual-pane layout
            binding.detailNormalToolbar.titleContainer.alpha = 0f
            pane.setOnApplyWindowInsetsListener { view, insets ->
                // todo: rtl awareness
                view.updatePadding(bottom = insets.systemBarInsetsCompat.bottom)
                insets
            }
        }
        val appbar = binding.detailAppbar
        if (appbar != null && savedInstanceState != null) {
            // single-pane, we need to make sure restore the lost collapsing toolbar state
            val panes = savedInstanceState.getBoolean(KEY_DUAL_PANE)
            val scrolled = savedInstanceState.getBoolean(KEY_SCROLLED)
            if (panes && scrolled) {
                appbar.setExpanded(false)
            }
        }

        binding.detailHeader?.let { header ->
            // Cover runs under the status bar, so only push the up pill down
            header.setOnApplyWindowInsetsListener { _, insets ->
                binding.detailType.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    topMargin = spacingTop + insets.systemBarInsetsCompat.top
                }
                insets
            }
            binding.detailType.setOnClickListener { findNavController().navigateUp() }
            arrangeHeaderButtons(binding)
            binding.detailLocateButton?.setOnClickListener { locatePlaying() }
            binding.detailMoreButton?.setOnClickListener { onOpenParentMenu() }
            binding.detailToolbar.onVisibleChanged = { fadeToolbar() }
        }

        binding.detailNormalToolbar.apply {
            setNavigationOnClickListener { findNavController().navigateUp() }
            setOnMenuItemClickListener(this@DetailFragment)
            setOnOverflowMenuClick { onOpenParentMenu() }
        }

        binding.detailRecycler.apply { adapter = getDetailListAdapter() }
        val detailZoom =
            ZoomController(requireContext(), detailZoomKey(), ListZoom.GRID_FROM - 1) {
                getDetailListAdapter().zoom = it
            }
        getDetailListAdapter().zoom = detailZoom.level
        binding.detailRecycler.addOnItemTouchListener(
            PinchZoomListener(requireContext()) { detailZoom.step(it) },
        )
        getDetailListAdapter()
            .registerAdapterDataObserver(
                object : RecyclerView.AdapterDataObserver() {
                    override fun onChanged() = tryPendingLocate()

                    override fun onItemRangeInserted(positionStart: Int, itemCount: Int) =
                        tryPendingLocate()
                },
            )
        collectImmediately(homeModel.locateRequest, ::handleLocateRequest)
        collectImmediately(homeModel.stats) { getDetailListAdapter().refreshStats() }

        spacingSmall = requireContext().getDimenPixels(R.dimen.spacing_small)
        spacingTop = (8 * resources.displayMetrics.density).toInt()

        if (requireContext().isAcrylic) setupAcrylic(binding)
        if (requireContext().isGlass) setupGlass(binding)
        __retro = requireContext().isRetro
        if (__retro) {
            // Cover ends on a hard ledge, nothing fades into the list
            binding.detailScrim?.background = null
            binding.detailBackdrop?.foreground = null
            binding.detailHeader?.foreground =
                ContextCompat.getDrawable(requireContext(), R.drawable.px_cover_ledge)
        }
        setupHero(binding)
    }

    private fun setupAcrylic(binding: FragmentDetailBinding) {
        val backdrop = AcrylicHeader()
        (binding.root as ViewGroup).getChildAt(0).background = backdrop
        __backdrop = backdrop
        __listScroll = 0
        __barScroll = 0
        binding.detailAppbar?.applyAcrylic()
        binding.root.onPlacesChanged({ placedViews(binding) }) {
            __palette?.let { tintByPlace(binding, it) }
        }
        binding.detailCollapsingToolbar?.contentScrim = null
        binding.detailCollapsingToolbar?.statusBarScrim = null
        binding.detailRecycler.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    // The computed offset jumps around with mixed row heights, so count it
                    __listScroll =
                        if (recyclerView.canScrollVertically(-1)) __listScroll + dy else 0
                    shiftBackdrop()
                }
            },
        )
    }

    private fun setupGlass(binding: FragmentDetailBinding) {
        val page = GlassDrawable(GlassTint.PAGE)
        (binding.root as ViewGroup).getChildAt(0).background = page
        __glass = page
        binding.detailAppbar?.applyAcrylic()
        binding.root.onPlacesChanged({ placedViews(binding) }) {
            __palette?.let { tintByPlace(binding, it) }
        }
        binding.detailCollapsingToolbar?.contentScrim = null
        binding.detailCollapsingToolbar?.statusBarScrim = null
        // The art melts into the page, so these have to line up with it
        val scrim = GlassDrawable(GlassTint.PAGE, fade = true)
        val backdrop = GlassDrawable(GlassTint.PAGE, fade = true)
        binding.detailScrim?.background = scrim
        binding.detailBackdrop?.foreground = backdrop
        __glassFades =
            listOfNotNull(
                binding.detailScrim?.let { it to scrim },
                binding.detailBackdrop?.let { it to backdrop },
            )
        for (row in listOfNotNull(binding.detailActionsStart, binding.detailActionsEnd)) {
            row.liveGlass(
                binding.detailBackdrop,
                binding.detailCover,
                binding.detailScrim,
                targets = row.children.toList(),
            )
        }
        // The buttons are the page's own, they grow as it opens
        __popAnim?.cancel()
        __popAnim =
            popIn(
                listOfNotNull(binding.detailActionsStart, binding.detailActionsEnd).flatMap {
                    it.children.toList()
                },
                delay = 120,
            )
        for ((view, _) in __glassFades) {
            view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeGlassFades() }
        }
    }

    private fun placeGlassFades() {
        if (__glassFades.isEmpty()) return
        val page: View = (binding?.root as? ViewGroup)?.getChildAt(0) ?: return
        val origin = IntArray(2)
        val at = IntArray(2)
        page.getLocationInWindow(origin)
        for ((view, fade) in __glassFades) {
            view.getLocationInWindow(at)
            fade.place(at[1] - origin[1], page.height)
        }
    }

    private fun shiftBackdrop() {
        __backdrop?.setShift((__barScroll + __listScroll).toFloat())
        placeGlassFades()
    }

    protected open fun pickedArt(): File? = null

    /** Colors the top of the page and its buttons after the art of [songs]. */
    protected fun showAcrylicColors(songs: Collection<Song>) {
        __glass?.let {
            showGlassArt(it, pickedArt() ?: acrylicColors.artOf(songs))
            return
        }
        if (__backdrop == null) return
        val art: Any? = pickedArt() ?: acrylicColors.artOf(songs)
        __paletteJob?.cancel()
        __paletteJob =
            viewLifecycleOwner.lifecycleScope.launch { applyPalette(acrylicColors.of(art)) }
    }

    private fun showGlassArt(page: GlassDrawable, art: Any?) {
        __paletteJob?.cancel()
        __paletteJob =
            viewLifecycleOwner.lifecycleScope.launch {
                val wall: Bitmap? = acrylicColors.wallOf(art)
                page.art = wall
                for ((_, fade) in __glassFades) fade.art = wall
            }
    }

    private fun applyPalette(palette: AcrylicPalette) {
        val binding = binding ?: return
        val backdrop: AcrylicHeader = __backdrop ?: return
        val fade =
            intArrayOf(0, 0x4D, 0xFF).also {
                for (i in it.indices) it[i] = ColorUtils.setAlphaComponent(palette.edge, it[i])
            }
        // The art has to fade into the same color the page has under it
        binding.detailBackdrop?.foreground =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fade)
        binding.detailScrim?.background =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fade)
        val seam: Int =
            if (binding.detailHeader == null) 0
            else headerArt(binding).layoutParams.height.coerceAtLeast(0)
        backdrop.setHeader(palette, seam.toFloat())
        __palette = palette
        tintByPlace(binding, palette)
    }

    // Each pill and button takes the color that stands out against what's behind it
    private fun tintByPlace(binding: FragmentDetailBinding, palette: AcrylicPalette) {
        val root: View = (binding.root as ViewGroup).getChildAt(0)
        val behind = { x: Float, y: Float -> colorBehind(binding, palette, root, x, y) }
        for (pill in
            listOfNotNull(
                binding.detailType,
                binding.detailName,
                binding.detailSubhead,
                binding.detailInfo,
            )) {
            pill.tintPill(pill.swatchOver(root, palette, behind))
        }
        binding.detailActionsStart?.tintButtonsOver(root, palette, behind)
        binding.detailActionsEnd?.tintButtonsOver(root, palette, behind)
    }

    private fun placedViews(binding: FragmentDetailBinding): List<View> {
        val rows: List<ViewGroup> =
            listOfNotNull(binding.detailActionsStart, binding.detailActionsEnd)
        return rows +
            rows.flatMap { it.children.toList() } +
            listOfNotNull(
                headerArt(binding),
                binding.detailScrim,
                binding.detailType,
                binding.detailName,
                binding.detailSubhead,
                binding.detailInfo,
            )
    }

    // The art (and the fades over it) where there is art, the page everywhere else
    private fun colorBehind(
        binding: FragmentDetailBinding,
        palette: AcrylicPalette,
        root: View,
        x: Float,
        y: Float,
    ): Int {
        // The app's blobs, with this page's header colors over them
        var color: Int = palette.edge
        root.acrylicPage()?.let { (page: View, blobs: AcrylicDrawable) ->
            val offset: RectF = root.boundsIn(page)
            color = blobs.colorAt(x + offset.left, y + offset.top)
        }
        __backdrop?.let { color = it.colorOver(color, x, y) }
        val art: RectF = headerArt(binding).boundsIn(root)
        if (art.contains(x, y) && !art.isEmpty) {
            // Cropped to fill, so a square cover runs past the short side
            val side: Float = maxOf(art.width(), art.height())
            color =
                palette.coverAt(
                    (x - art.left + (side - art.width()) / 2f) / side,
                    (y - art.top + (side - art.height()) / 2f) / side,
                )
            if (binding.detailBackdrop?.foreground != null)
                color = fadeOver(color, palette, (y - art.top) / art.height())
        }
        val scrim: View? = binding.detailScrim?.takeIf { it.background != null }
        if (scrim != null) {
            val wash: RectF = scrim.boundsIn(root)
            if (wash.contains(x, y) && !wash.isEmpty)
                color = fadeOver(color, palette, (y - wash.top) / wash.height())
        }
        return color
    }

    // Same 0, 0x4D, 0xFF fade applyPalette puts over the art
    private fun fadeOver(color: Int, palette: AcrylicPalette, at: Float): Int {
        val alpha: Float = if (at < 0.5f) at / 0.5f * 0x4D else 0x4D + (at - 0.5f) / 0.5f * 0xB2
        return ColorUtils.blendARGB(color, palette.edge, alpha.coerceIn(0f, 255f) / 255f)
    }

    private fun setupHero(binding: FragmentDetailBinding) {
        // Wide layouts have no big header to travel to
        if (binding.detailHeader == null) return
        listModel.hero?.let { source ->
            listModel.hero = null
            binding.root.doOnPreDraw { land(binding, source) }
        }
        val listEntry: String = findNavController().previousBackStackEntry?.id ?: return
        val listener = NavController.OnDestinationChangedListener { controller, _, _ ->
            if (controller.currentBackStackEntry?.id == listEntry) flyBack()
        }
        __backListener = listener
        findNavController().addOnDestinationChangedListener(listener)
    }

    private fun land(binding: FragmentDetailBinding, source: HeroSource) {
        if (source.uid != getToolbarParent()?.uid) return
        __hero = source
        val root: ViewGroup = requireActivity().findViewById(android.R.id.content)
        val art: View = headerArt(binding)
        val ghosts =
            mutableListOf(
                Ghost(source.name, source.nameSpot, root.spotOf(binding.detailName)),
            )
        val hidden = mutableListOf<View>(binding.detailName)
        source.cover?.let {
            ghosts.add(Ghost(it, source.coverSpot, root.spotOf(art)))
            hidden.add(art)
        }
        root.fly(ghosts, hidden)
    }

    private fun flyBack() {
        val binding = binding ?: return
        val source: HeroSource = __hero ?: return
        __hero = null
        // Nothing to send back once the header is scrolled away
        if (__scrollRatio > 0.5f) return
        val root: ViewGroup = requireActivity().findViewById(android.R.id.content)
        val art: View = headerArt(binding)
        val name = textGhost(binding.detailName)
        val ghosts =
            mutableListOf(
                Ghost(name, root.spotOf(binding.detailName), source.nameSpot),
            )
        val hidden = mutableListOf<View>(binding.detailName)
        coverGhost(art)?.let {
            ghosts.add(Ghost(it, root.spotOf(art), source.coverSpot))
            hidden.add(art)
        }
        root.fly(ghosts, hidden)
    }

    // Playlists show their art behind the header instead
    private fun headerArt(binding: FragmentDetailBinding): View =
        binding.detailBackdrop?.takeIf { it.isVisible } ?: binding.detailCover

    // Each kind of page remembers its own row size
    private fun detailZoomKey(): String =
        when (getDetailListAdapter()) {
            is AlbumDetailListAdapter -> "list_zoom_album"
            is ArtistDetailListAdapter -> "list_zoom_artist"
            is GenreDetailListAdapter -> "list_zoom_genre"
            is PlaylistDetailListAdapter -> "list_zoom_playlist"
            else -> "list_zoom_detail"
        }

    // Wide layouts don't have these rows, their buttons stay put
    private fun arrangeHeaderButtons(binding: FragmentDetailBinding) {
        val start: ViewGroup = binding.detailActionsStart ?: return
        val end: ViewGroup = binding.detailActionsEnd ?: return
        val buttons =
            listOf(
                    "shuffle" to binding.detailShuffleButton,
                    "play" to binding.detailPlayButton,
                    "locate" to binding.detailLocateButton,
                    "search" to binding.detailSearchButton,
                    "more" to binding.detailMoreButton,
                )
                .mapNotNull { (key, button) -> button?.let { key to it } }
                .toMap()
        LayoutArea.DETAIL.arrange(requireContext(), buttons, start, end)
    }

    override fun onDestroyBinding(binding: FragmentDetailBinding) {
        // see onBindingCreated
        saveStateInMemory(binding)
        super.onDestroyBinding(binding)
        __backListener?.let { findNavController().removeOnDestinationChangedListener(it) }
        __backListener = null
        __paletteJob?.cancel()
        __backdrop = null
        __glass = null
        __popAnim?.cancel()
        __popAnim = null
        __glassFades = listOf()
        binding.detailRecycler.clearOnScrollListeners()
        binding.detailAppbar?.removeOnOffsetChangedListener(this)
        binding.detailNormalToolbar.setOnMenuItemClickListener(null)
        binding.detailRecycler.adapter = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Update in-memory saved state if we can (binding may be null) and then
        // save the instance state from that
        binding?.let(::saveStateInMemory)
        outState.putBoolean(KEY_DUAL_PANE, lastHadDualPane)
        outState.putBoolean(KEY_SCROLLED, lastWasScrolled)
    }

    override fun onOffsetChanged(appBarLayout: AppBarLayout, verticalOffset: Int) {
        val binding = requireBinding()
        val range = appBarLayout.totalScrollRange
        val ratio = abs(verticalOffset.toFloat()) / range.toFloat()

        val outRatio = min(ratio * 2, 1f)
        val detailHeader = binding.detailHeader
        if (detailHeader != null) {
            detailHeader.scaleX = 1 - 0.2f * outRatio / (5f / 3f)
            detailHeader.scaleY = 1 - 0.2f * outRatio / (5f / 3f)
            detailHeader.alpha = if (!__retro) 1 - outRatio else if (outRatio < 0.5f) 1f else 0f
        }

        // Art behind the header leaves with it
        binding.detailBackdrop?.let {
            it.translationY = verticalOffset.toFloat()
            it.alpha = if (!__retro) 1 - ratio else if (ratio < 0.5f) 1f else 0f
        }

        __scrollRatio = ratio
        __barScroll = -verticalOffset
        shiftBackdrop()
        val inRatio = max(ratio - 0.5f, 0f) * 2
        animateToolbarView(binding.detailNormalToolbar.titleContainer, inRatio)
        animateToolbarActionButton(
            binding.detailNormalToolbar.getMenuButton(R.id.action_play),
            inRatio,
        )
        animateToolbarActionButton(
            binding.detailNormalToolbar.getMenuButton(R.id.action_shuffle),
            inRatio,
        )

        fadeToolbar()

        // Enable fast scrolling once fully collapsed
        binding.detailRecycler.fastScrollingEnabled = ratio == 1f
    }

    // Normal toolbar would sit on top of the cover pills, so it only shows once collapsed
    private fun fadeToolbar() {
        val binding = binding ?: return
        if (binding.detailHeader == null) return
        val normal = binding.detailToolbar.visibleId == R.id.detail_normal_toolbar
        val alpha = if (normal) max(__scrollRatio - 0.5f, 0f) * 2 else 1f
        binding.detailToolbar.alpha = alpha
        binding.detailToolbar.visibility = if (alpha <= 0f) View.INVISIBLE else View.VISIBLE
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (super.onMenuItemClick(item)) {
            return true
        }

        if (item.itemId == R.id.action_locate) {
            locatePlaying()
            return true
        }

        val parent = getToolbarParent() ?: return false
        return when (item.itemId) {
            R.id.action_play -> {
                onPlayParent(parent)
                true
            }
            R.id.action_shuffle -> {
                onShuffleParent(parent)
                true
            }
            else -> false
        }
    }

    protected fun setToolbarPlaybackButtonsEnabled(
        playEnabled: Boolean,
        shuffleEnabled: Boolean = playEnabled,
    ) {
        binding?.detailNormalToolbar?.apply {
            setMenuItemEnabled(R.id.action_play, playEnabled)
            setMenuItemEnabled(R.id.action_shuffle, shuffleEnabled)
        }
    }

    private fun animateToolbarView(view: View?, ratio: Float) {
        if (view == null) {
            return
        }
        view.alpha = ratio
        view.translationY = spacingSmall * (1 - ratio)
    }

    private fun animateToolbarActionButton(view: View?, ratio: Float) {
        if (view == null) {
            return
        }

        if (ratio <= 0f) {
            view.alpha = 0f
            view.translationY = spacingSmall.toFloat()
            view.visibility = View.GONE
            return
        }

        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
        }
        view.alpha = ratio
        view.translationY = spacingSmall * (1 - ratio)
    }

    private fun saveStateInMemory(binding: FragmentDetailBinding) {
        lastHadDualPane = binding.detailPane != null
        lastWasScrolled = binding.detailRecycler.computeVerticalScrollOffset() > 0f
    }

    protected abstract fun onPlayParent(parent: P)

    protected abstract fun onShuffleParent(parent: P)

    abstract fun onOpenParentMenu()

    private companion object {
        const val KEY_DUAL_PANE = BuildConfig.APPLICATION_ID + ".detail.DUAL_PANE"
        const val KEY_SCROLLED = BuildConfig.APPLICATION_ID + ".detail.SCROLLED"
    }
}
