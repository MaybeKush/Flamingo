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

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.navigation.NavController
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.transition.MaterialSharedAxis
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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
import org.oxycblt.auxio.ui.coverGhost
import org.oxycblt.auxio.ui.fadeIn
import org.oxycblt.auxio.ui.fly
import org.oxycblt.auxio.ui.popIn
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
        enterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        returnTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
        exitTransition = MaterialSharedAxis(MaterialSharedAxis.Z, true)
        reenterTransition = MaterialSharedAxis(MaterialSharedAxis.Z, false)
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
            // Header settles in piece by piece instead of all at once
            listOf(
                    binding.detailType,
                    binding.detailName,
                    binding.detailSubhead,
                    binding.detailInfo,
                )
                .forEachIndexed { i, pill -> pill.fadeIn(80L + i * 50L) }
            listOf(
                    binding.detailShuffleButton,
                    binding.detailPlayButton,
                    binding.detailLocateButton,
                    binding.detailSearchButton,
                    binding.detailMoreButton,
                )
                .forEachIndexed { i, button -> button?.popIn(200L + i * 60L) }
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

        setupHero(binding)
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
            detailHeader.alpha = 1 - outRatio
        }

        // Art behind the header leaves with it
        binding.detailBackdrop?.let {
            it.translationY = verticalOffset.toFloat()
            it.alpha = 1 - ratio
        }

        __scrollRatio = ratio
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
