/*
 * Copyright (c) 2021 Auxio Project
 * PlaybackPanelFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as MR
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentPlaybackPanelBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.detail.TagEditDialog
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.SourceTarget
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.artistLine
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.eq.EqualizerDialog
import org.oxycblt.auxio.playback.gesture.GestureAction
import org.oxycblt.auxio.playback.gesture.GestureSettings
import org.oxycblt.auxio.playback.gesture.SwipeDirection
import org.oxycblt.auxio.playback.lyrics.Lyrics
import org.oxycblt.auxio.playback.lyrics.LyricsActions
import org.oxycblt.auxio.playback.lyrics.LyricsPanel
import org.oxycblt.auxio.playback.lyrics.LyricsRepository
import org.oxycblt.auxio.playback.normalize.LoudnessRepository
import org.oxycblt.auxio.playback.queue.QueueViewModel
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.ui.RatingSliderView
import org.oxycblt.auxio.playback.ui.StyledSeekBar
import org.oxycblt.auxio.playback.ui.SwipeTouchListener
import org.oxycblt.auxio.playback.ui.stepper.Direction
import org.oxycblt.auxio.playback.ui.stepper.StepperOverlay
import org.oxycblt.auxio.playback.ui.swiper.CarouselTransformer
import org.oxycblt.auxio.playback.ui.swiper.CoverPagerAdapter
import org.oxycblt.auxio.playback.ui.swiper.UserAwarePagerCallback
import org.oxycblt.auxio.playback.waveform.WaveformRepository
import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.auxio.ui.LaunchMemory
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.edgeToEdgeCover
import org.oxycblt.auxio.ui.fadeIn
import org.oxycblt.auxio.ui.fitButtons
import org.oxycblt.auxio.ui.shake
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.coordinatorLayoutBehavior
import org.oxycblt.auxio.util.dampen
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.recycler
import org.oxycblt.auxio.util.smoothScrollByPageTo
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingFragment] more information about the currently playing song, alongside all
 * available controls.
 *
 * @author Alexander Capehart (OxygenCobalt)
 *
 * TODO: Improve flickering situation on play button
 */
@AndroidEntryPoint
class PlaybackPanelFragment :
    ViewBindingFragment<FragmentPlaybackPanelBinding>(),
    StyledSeekBar.Listener,
    StepperOverlay.Listener,
    PlaybackSettings.Listener {
    @Inject lateinit var gestureSettings: GestureSettings
    @Inject lateinit var playbackSettings: PlaybackSettings
    private val coverPagerAdapter = CoverPagerAdapter(this)
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val musicModel: MusicViewModel by activityViewModels()
    @Inject lateinit var launchMemory: LaunchMemory
    @Inject lateinit var sleepTimer: SleepTimer
    @Inject lateinit var lyricsRepository: LyricsRepository
    @Inject lateinit var waveformRepository: WaveformRepository
    private var lyricsPanel: LyricsPanel? = null
    private var __lyricsJob: Job? = null
    private var __waveformJob: Job? = null
    private var __waveformToken = 0
    @Inject lateinit var uiSettings: UISettings
    private var __barsBottom = 0
    private var __queuePad = 0
    private var __fullCover = false
    @Inject lateinit var loudnessRepository: LoudnessRepository
    private var __speedSlot = 0
    private var __rating = 0
    private var __rateWidth = 0
    private val listModel: ListViewModel by activityViewModels()
    private val queueModel: QueueViewModel by viewModels()
    private var equalizerLauncher: ActivityResultLauncher<Intent>? = null
    private var userAwarePagerCallback: UserAwarePagerCallback? = null

    private enum class Follow {
        PAGER,
        LYRICS,
        CLOSE,
        FIRE,
    }

    private var __follow = Follow.FIRE
    private var __appliedDx = 0f
    private var __sheetStartTop = 0
    private val coverSwipeListener: SwipeTouchListener by lazy {
        SwipeTouchListener(requireContext(), false, swipeHandler)
    }
    private val swipeHandler =
        object : SwipeTouchListener.Handler {
            override fun onStart(direction: SwipeDirection): Boolean {
                val binding: FragmentPlaybackPanelBinding = binding ?: return false
                val action: GestureAction = gestureSettings.actionFor(direction)
                if (action == GestureAction.NONE) return false
                // The sheet doesn't pick up drags while expanded, so we move it ourselves
                if (direction == SwipeDirection.DOWN && action == GestureAction.CLOSE_PLAYER) {
                    val sheet: View = playerSheet() ?: return false
                    __follow = Follow.CLOSE
                    __sheetStartTop = sheet.top
                    return true
                }
                val pager = binding.playbackPager
                val step: Int =
                    when {
                        direction == SwipeDirection.LEFT && action == GestureAction.NEXT -> 1
                        direction == SwipeDirection.RIGHT && action == GestureAction.PREVIOUS -> -1
                        else -> 0
                    }
                __follow =
                    when {
                        step != 0 &&
                            pager != null &&
                            pager.currentItem + step in 0 until (pager.adapter?.itemCount ?: 0) &&
                            pager.beginFakeDrag() -> Follow.PAGER
                        direction == SwipeDirection.UP && action == GestureAction.OPEN_LYRICS ->
                            Follow.LYRICS
                        else -> Follow.FIRE
                    }
                __appliedDx = 0f
                if (__follow == Follow.LYRICS) {
                    loadLyrics(playbackModel.song.value, true)
                    lyricsPanel?.beginOpenDrag()
                }
                return true
            }

            override fun onDrag(direction: SwipeDirection, dx: Float, dy: Float) {
                val binding: FragmentPlaybackPanelBinding = binding ?: return
                when (__follow) {
                    Follow.PAGER -> {
                        binding.playbackPager?.fakeDragBy(dx - __appliedDx)
                        __appliedDx = dx
                        followTexts(binding, dx)
                    }
                    Follow.LYRICS ->
                        lyricsPanel?.setProgress(-dy / (binding.playbackContent.height * 0.4f))
                    Follow.CLOSE -> {
                        val sheet: View = playerSheet() ?: return
                        sheetBehavior(sheet)
                            ?.dragSheetBy(sheet, dy.toInt() - (sheet.top - __sheetStartTop))
                    }
                    Follow.FIRE -> {}
                }
            }

            override fun onEnd(
                direction: SwipeDirection,
                dx: Float,
                dy: Float,
                vx: Float,
                vy: Float,
                cancelled: Boolean,
            ) {
                val binding: FragmentPlaybackPanelBinding? = binding
                when (__follow) {
                    Follow.PAGER -> {
                        val pager = binding?.playbackPager
                        if (pager?.isFakeDragging == true) pager.endFakeDrag()
                        val committed: Boolean =
                            !cancelled && (abs(dx) > (pager?.width ?: 0) * 0.3f || abs(vx) > 900f)
                        if (binding != null) {
                            // Titles stay faded until the new song swaps in
                            if (committed) binding.playbackSong.postDelayed({ resetTexts() }, 700)
                            else resetTexts()
                        }
                    }
                    Follow.LYRICS -> {
                        val panel: LyricsPanel? = lyricsPanel
                        panel?.settle(!cancelled && (panel.progress > 0.35f || -vy > 1000f))
                    }
                    Follow.CLOSE -> {
                        val sheet: View = playerSheet() ?: return
                        sheetBehavior(sheet)?.releaseSheet(sheet, vy, cancelled)
                    }
                    Follow.FIRE -> {
                        val far: Float =
                            ViewConfiguration.get(requireContext()).scaledTouchSlop * 6f
                        if (!cancelled && maxOf(abs(dx), abs(dy)) > far) fire(direction)
                    }
                }
            }
        }

    override fun swipeFollower(): SwipeTouchListener = coverSwipeListener

    private fun playerSheet(): View? = binding?.root?.rootView?.findViewById(R.id.playback_sheet)

    private fun sheetBehavior(sheet: View): PlaybackBottomSheetBehavior<*>? =
        sheet.coordinatorLayoutBehavior as? PlaybackBottomSheetBehavior<*>

    private fun followTexts(binding: FragmentPlaybackPanelBinding, dx: Float) {
        val fade: Float = (abs(dx) / (binding.playbackContent.width * 0.5f)).coerceAtMost(1f)
        for (view in listOf(binding.playbackSong, binding.playbackArtist)) {
            view.animate().cancel()
            view.translationX = dx * 0.35f
            view.alpha = 1f - fade
        }
    }

    private fun resetTexts() {
        val binding: FragmentPlaybackPanelBinding = binding ?: return
        for (view in listOf(binding.playbackSong, binding.playbackArtist)) view
            .animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(180)
            .start()
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentPlaybackPanelBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentPlaybackPanelBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)
        setupLyrics(binding)

        // AudioEffect expects you to use startActivityForResult with the panel intent. There is no
        // contract analogue for this intent, so the generic contract is used instead.
        equalizerLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                // Nothing to do
            }

        // --- UI SETUP ---
        // Show last session's titles until the real song is restored
        if (playbackModel.song.value == null) {
            binding.playbackSong.text = launchMemory.lastTitle
            binding.playbackArtist.text = launchMemory.lastArtist
        }
        setupCoverStyle(binding)
        binding.playbackNormalized.setOnClickListener {
            Toast.makeText(requireContext(), R.string.lng_normalized, Toast.LENGTH_LONG).show()
        }

        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.systemBarInsetsCompat
            // bars.bottom already holds the main nav bar, plus room for the next-track pill if the
            // queue is a bottom sheet in this layout
            val hasQueuePill: Boolean =
                view.rootView.findViewById<View>(R.id.queue_handle_wrapper) != null
            __barsBottom = bars.bottom
            __queuePad =
                if (hasQueuePill) resources.getDimensionPixelSize(R.dimen.size_queue_bar) else 0
            applyBottomPad(playbackModel.lyricsProgress)
            if (__fullCover) applyStatusBar(binding, bars.top)
            insets
        }

        binding.playbackPager?.apply {
            // intentional LTR override since thepager is a chronological element
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            adapter = coverPagerAdapter
            userAwarePagerCallback =
                UserAwarePagerCallback(this) {
                        // Posting the queue goto command prevents the seekbar pos from desyncing
                        // from the song's duration, which creates a visual flicker in the seekbar.
                        post { queueModel.goto(it) }
                    }
                    .also { it.attach() }
            setPageTransformer(CarouselTransformer())
            // Swipes are handled by the cover overlay so every direction can be configured.
            isUserInputEnabled = false
            recycler().apply {
                // Make it possible to collapse the bottom sheet from the ViewPager's touch area.
                isNestedScrollingEnabled = false
                // Visual effect consistency
                // TODO: Custom overscroll?
                overScrollMode = View.OVER_SCROLL_NEVER
            }
            // Make it easier to collapse the bottom sheet
            dampen()
            offscreenPageLimit = 1
        }

        // Set up fast seek overlay
        binding.playbackSong.apply {
            isSelected = true
            setOnClickListener { locateInOpenPage() }
            setOnLongClickListener {
                homeModel.requestSource(SourceTarget.PLAYING_SOURCE)
                true
            }
        }
        binding.playbackArtist.apply {
            isSelected = true
            setOnClickListener { navigateToCurrentArtist() }
            setOnLongClickListener {
                navigateToCurrentAlbum()
                true
            }
        }

        binding.playbackSeekBar?.listener = this
        // The whole row, single buttons have their own visibility
        binding.playbackSeekBar?.onScrubbing = { scrubbing ->
            binding.playbackTransport
                .animate()
                .alpha(if (scrubbing) 0f else 1f)
                // A quick tap to jump shouldn't blink them
                .setStartDelay(if (scrubbing) 100 else 0)
                .setDuration(100)
        }

        // Swipes work anywhere on the player, not just the cover
        val ctx = requireContext()
        binding.playbackSong.setOnTouchListener(coverSwipeListener)
        binding.playbackArtist.setOnTouchListener(coverSwipeListener)
        binding.playbackContent.setOnTouchListener(SwipeTouchListener(ctx, true, swipeHandler))

        // Set up actions
        // TODO: Add better playback button accessibility
        binding.playbackRepeat.setOnClickListener { playbackModel.toggleRepeatMode() }
        binding.playbackRepeat.setOnLongClickListener {
            requireContext()
                .showRepeatModes(playbackModel.repeatMode.value, playbackModel::setRepeatMode)
            true
        }
        binding.playbackSkipPrev.setOnClickListener { playbackModel.prev() }
        binding.playbackPlayPause.setOnClickListener { playbackModel.togglePlaying() }
        binding.playbackSkipNext.setOnClickListener { playbackModel.next() }
        binding.playbackShuffle.setOnClickListener { playbackModel.toggleShuffled() }
        binding.playbackSeekBack.setOnClickListener { playbackModel.stepBackwards() }
        binding.playbackSeekForward.setOnClickListener { playbackModel.stepForward() }
        binding.playbackMore.setOnClickListener {
            playbackModel.song.value?.let {
                listModel.openMenu(R.menu.playback_song, it, PlaySong.ByItself)
            }
        }
        setupRating(binding)
        arrangeButtons(binding)
        binding.playbackLyrics.setOnClickListener { toggleLyrics() }
        binding.playbackSlotQueue.setOnClickListener { playbackModel.openQueue() }
        binding.playbackSlotEq.setOnClickListener {
            EqualizerDialog().show(childFragmentManager, "equalizer")
        }
        binding.playbackSlotSleep.setOnClickListener {
            SleepTimerDialog().show(childFragmentManager, "sleep_timer")
        }
        binding.playbackSlotEdit.setOnClickListener {
            playbackModel.song.value?.let {
                TagEditDialog.newInstance(it)
                    .show(requireActivity().supportFragmentManager, "tag_edit")
            }
        }
        binding.playbackSlotPlaylist.setOnClickListener {
            playbackModel.song.value?.let { musicModel.addToPlaylist(it) }
        }
        binding.playbackSpeed.setOnClickListener {
            // The click toggles it, but checked means "not at 1x"
            updateSpeed(binding)
            SpeedDialog().show(childFragmentManager, "speed")
        }
        updateSpeed(binding)
        playbackSettings.registerListener(this)
        updateSeekButtons(binding)

        // --- VIEWMODEL SETUP --
        collectImmediately(playbackModel.song, ::updateSong)
        collectImmediately(playbackModel.song, loudnessRepository.changes) { song, _ ->
            binding.playbackNormalized.isVisible =
                song != null && loudnessRepository.isNormalized(song)
        }
        collectImmediately(playbackModel.song, homeModel.stats, ::updateRating)
        collectImmediately(sleepTimer.remainingMs, ::updateSleep)
        collectImmediately(playbackModel.positionDs, ::updatePosition)
        collectImmediately(playbackModel.repeatMode, ::updateRepeat)
        collectImmediately(playbackModel.isPlaying, ::updatePlaying)
        collectImmediately(playbackModel.isShuffled, ::updateShuffled)
        collectImmediately(playbackModel.pagerQueue, ::updatePager)
    }

    // FIXME: Old code!! Maybe not necessary anymore?
    //    override fun onStart() {
    //        super.onStart()
    //        playbackModel.song.value?.let { requireBinding().playbackCover.bind(it) }
    //        requireBinding().root.viewTreeObserver.addOnGlobalLayoutListener(this)
    //    }

    //    override fun onStop() {
    //        super.onStop()
    //        requireBinding().root.viewTreeObserver.removeOnGlobalLayoutListener(this)
    //    }

    //    override fun onGlobalLayout() {
    //        if (binding == null || lastCoverWidth < 0) {
    //            return
    //        }
    // Hacky workaround for cover radius not being preserved in between sizing changes
    // (i.e split screen or landscape mode)
    // For some reason ConstraintLayout does several passes on 1:1 elements that causes their
    // size to radically change, so we wait until it stabilizes and then force an image
    // reload if needed. Optimistically this is a no-op from coil caching, but when the cover
    // did accidentally load the wrong image (with weird corner radius intended for bigger
    // covers) we can force it to reload.
    // If this breaks, it's fine since we also started a load as we normally did w/state
    // updates, so the cover will not break.
    //        val binding = requireBinding()
    //        val coverWidth = binding.playbackCover.width
    //        if (lastCoverWidth != coverWidth) {
    //            lastCoverWidth = coverWidth
    //        } else {
    //            playbackModel.song.value?.let { binding.playbackCover.bind(it) }
    //            lastCoverWidth = -1
    //        }
    //    }

    // The queue pill fades out under full lyrics, so its room goes with it. barsBottom holds that
    // room once already, hence the 2x
    // Cover runs under the status bar and fades out at both ends
    private fun setupCoverStyle(binding: FragmentPlaybackPanelBinding) {
        __fullCover = uiSettings.edgeToEdgeCover(resources)
        if (!__fullCover) return
        binding.playbackPager.updateLayoutParams<ConstraintLayout.LayoutParams> {
            setMargins(0, 0, 0, 0)
            marginStart = 0
            marginEnd = 0
            bottomToTop = ConstraintLayout.LayoutParams.UNSET
            matchConstraintMaxHeight = 0
            dimensionRatio = "1:1"
        }
        // Title can come up over the cover on shorter screens, so these sit on the title
        for (row in listOf(binding.playbackCoverStart, binding.playbackCoverEnd)) {
            row.updateLayoutParams<ConstraintLayout.LayoutParams> {
                bottomToBottom = ConstraintLayout.LayoutParams.UNSET
                bottomToTop = R.id.playback_song
            }
        }
        binding.playbackFadeTop.background =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x66000000, 0x40000000, Color.TRANSPARENT),
            )
        binding.playbackFadeTop.isVisible = true
        // Has to end on the sheet's own color, or there's a visible band
        val surface: Int =
            requireContext().getAttrColorCompat(MR.attr.colorSurfaceContainerLow).defaultColor
        binding.playbackFadeBottom.background =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0, 0x38, 0xB0, 0xFF)
                    .map { ColorUtils.setAlphaComponent(surface, it) }
                    .toIntArray(),
            )
        binding.playbackFadeBottom.isVisible = true
    }

    private fun applyStatusBar(binding: FragmentPlaybackPanelBinding, top: Int) {
        val height: Int = top + (24 * resources.displayMetrics.density).toInt()
        if (binding.playbackFadeTop.layoutParams.height != height) {
            binding.playbackFadeTop.updateLayoutParams { this.height = height }
            binding.playbackNormalized.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = top + (8 * resources.displayMetrics.density).toInt()
            }
        }
        // Inner view, so the lyrics background still reaches the top
        lyricsPanel?.getChildAt(0)?.updatePadding(top = top)
    }

    private fun applyBottomPad(lyricsProgress: Float) {
        val root: View = binding?.root ?: return
        val bottom: Int = __barsBottom + (__queuePad * (1f - 2f * lyricsProgress)).toInt()
        if (root.paddingBottom != bottom) root.updatePadding(bottom = bottom)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupLyrics(binding: FragmentPlaybackPanelBinding) {
        val panel = LyricsPanel(requireContext()) { ms -> playbackModel.seekTo(ms / 100) }
        panel.onClose = { toggleLyrics(false) }
        // Back leaves the search first
        playbackModel.closeLyrics = {
            if (panel.isSearching) panel.endSearch() else toggleLyrics(false)
        }
        panel.onPlayPause = { playbackModel.togglePlaying() }
        panel.onProgress = {
            playbackModel.lyricsProgress = it
            applyBottomPad(it)
        }
        panel.onOpenChanged = { binding.playbackLyrics.isChecked = it }
        val actions =
            LyricsActions(requireContext(), lyricsRepository, viewLifecycleOwner.lifecycleScope)
        panel.onFind = {
            playbackModel.song.value?.let { song -> actions.find(song) { loadLyrics(song, true) } }
        }
        panel.onEdit = {
            playbackModel.song.value?.let { song -> actions.edit(song) { loadLyrics(song, true) } }
        }
        panel.onOffset = {
            playbackModel.song.value?.let { song ->
                actions.offset(song) {
                    if (playbackModel.song.value != song) return@offset
                    panel.lyricsView.offsetMs = it
                }
            }
        }
        panel.onBrowser = { romanized ->
            playbackModel.song.value?.let { searchLyricsOnBrowser(it, romanized) }
        }
        val params = ConstraintLayout.LayoutParams(0, 0)
        params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
        params.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
        params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
        params.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
        binding.playbackContent.addView(panel, params)
        lyricsPanel = panel
    }

    // Hold the star, drag right for more stars, the rating is whatever you let go on
    @SuppressLint("ClickableViewAccessibility")
    private fun arrangeButtons(binding: FragmentPlaybackPanelBinding) {
        val views: MutableMap<String, View> =
            mutableMapOf(
                "rate" to binding.playbackRate,
                "more" to binding.playbackMore,
                "eq" to binding.playbackSlotEq,
                "sleep" to binding.playbackSlotSleep,
                "repeat" to binding.playbackRepeat,
                "shuffle" to binding.playbackShuffle,
                "edit" to binding.playbackSlotEdit,
                "playlist" to binding.playbackSlotPlaylist,
                "queue" to binding.playbackSlotQueue,
                "lyrics" to binding.playbackLyrics,
            )
        // The speed button takes over another one's spot
        (binding.playbackSpeed.parent as? ViewGroup)?.removeView(binding.playbackSpeed)
        __speedSlot = playbackSettings.speedSlot
        SPEED_SLOTS.getOrNull(__speedSlot - 1)?.let { key ->
            views[key]?.let { (it.parent as? ViewGroup)?.removeView(it) }
            views[key] = binding.playbackSpeed
        }
        LayoutArea.PLAYER.arrange(
            requireContext(),
            views,
            binding.playbackCoverStart,
            binding.playbackCoverEnd,
            binding.playbackUpperStart,
            binding.playbackUpperEnd,
            binding.playbackLowerStart,
            binding.playbackLowerEnd,
        )
        fitButtons(42, 40, binding.playbackCoverStart, binding.playbackCoverEnd)
        fitButtons(68, 104, binding.playbackUpperStart, binding.playbackUpperEnd)
        fitButtons(68, 28, binding.playbackLowerStart, binding.playbackLowerEnd)
        // That just reset the width, the stars may need more
        __rateWidth = binding.playbackRate.layoutParams.width
        applyRating(binding)
    }

    private fun setupRating(binding: FragmentPlaybackPanelBinding) {
        val slider = RatingSliderView(requireContext())
        slider.visibility = View.INVISIBLE
        val params =
            ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
            )
        params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
        params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
        // Added last so it draws over the cover, lyrics and the other buttons
        binding.playbackContent.addView(slider, params)
        var moved = false
        var dragging = false
        var downX = 0f
        // The rate button can be anywhere, so the touch gets mapped into the slider
        var offset = 0f
        val slop: Int = ViewConfiguration.get(requireContext()).scaledTouchSlop
        binding.playbackRate.setOnTouchListener { view, event ->
            val song: Song = playbackModel.song.value ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    moved = false
                    dragging = false
                    downX = event.x
                    val area = Rect(0, 0, view.width, view.height)
                    binding.playbackContent.offsetDescendantRectToMyCoords(view, area)
                    val room: Int = maxOf(0, binding.playbackContent.width - slider.width)
                    slider.x = area.left.coerceIn(0, room).toFloat()
                    slider.y = (area.bottom - slider.height).toFloat()
                    offset = area.left - slider.x
                    slider.show()
                    slider.setRating(1)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(event.x - downX) < slop) return@setOnTouchListener true
                    dragging = true
                    val before: Int = slider.rating
                    slider.setRating(slider.ratingAt(event.x + offset))
                    if (slider.rating != before) {
                        moved = true
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val current: Int = homeModel.stats.value[song.statsKey()]?.rating ?: 0
                    // Plain tap on the one star it already has takes it off
                    val result: Int = if (!moved && current == slider.rating) 0 else slider.rating
                    homeModel.rate(song, result)
                    slider.hide()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    slider.hide()
                    true
                }
                else -> false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateSeekButtons(requireBinding())
        if (__speedSlot != playbackSettings.speedSlot) arrangeButtons(requireBinding())
        updateSpeed(requireBinding())
    }

    override fun onSpeedChanged() {
        updateSpeed(binding ?: return)
    }

    private fun updateSpeed(binding: FragmentPlaybackPanelBinding) {
        binding.playbackSpeed.isChecked = playbackSettings.speedTicks != SPEED_TICKS_NORMAL
        binding.playbackSpeed.contentDescription =
            getString(R.string.fmt_speed, playbackSettings.speed)
    }

    private fun updateSeekButtons(binding: FragmentPlaybackPanelBinding) {
        val visibility: Int = if (playbackSettings.showSeekButtons) View.VISIBLE else View.GONE
        binding.playbackSeekBack.visibility = visibility
        binding.playbackSeekForward.visibility = visibility
    }

    private fun toggleLyrics(open: Boolean = lyricsPanel?.isOpen != true) {
        val panel = lyricsPanel ?: return
        if (open) {
            loadLyrics(playbackModel.song.value, true)
            panel.open()
        } else panel.close()
    }

    private fun loadWaveform(song: Song) {
        val seekBar = requireBinding().playbackSeekBar ?: return
        __waveformJob?.cancel()
        seekBar.setWaveform(null)
        val token: Int = ++__waveformToken
        __waveformJob =
            viewLifecycleOwner.lifecycleScope.launch {
                val peaks: FloatArray? =
                    waveformRepository.get(song) { part ->
                        // Partial result while it's still decoding
                        seekBar.post { if (token == __waveformToken) seekBar.setWaveform(part) }
                    }
                if (token == __waveformToken) seekBar.setWaveform(peaks)
                // Next one is decoded now so skipping to it shows the waveform right away
                val pager: PagerQueue = playbackModel.pagerQueue.value
                pager.queue.getOrNull(pager.index + 1)?.let { waveformRepository.prefetch(it) }
            }
    }

    private fun searchLyricsOnBrowser(song: Song, romanized: Boolean) {
        val query: String =
            listOf(lyricsRepository.searchTitle(song), lyricsRepository.searchArtist(song))
                .filter { it.isNotBlank() }
                .joinToString(" - ") + " lyrics" + if (romanized) " romanized" else ""
        val uri: Uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
    }

    private fun loadLyrics(song: Song?, force: Boolean = false) {
        val panel = lyricsPanel ?: return
        val view = panel.lyricsView
        __lyricsJob?.cancel()
        if (song == null || (!force && !panel.isOpen)) return
        panel.setLyrics(null)
        view.showMessage(getString(R.string.lbl_lyrics_loading))
        panel.showEmptyActions(false)
        __lyricsJob =
            viewLifecycleOwner.lifecycleScope.launch {
                var lyrics: Lyrics? = lyricsRepository.load(song)
                // Nothing local, try online once for this song
                if (lyrics == null && lyricsRepository.canAutoFetch(song))
                    lyrics = lyricsRepository.fetchOnline(song)
                if (lyrics != null) {
                    view.showMessage(null)
                    panel.setLyrics(lyrics, lyricsRepository.offsetMs(song))
                    return@launch
                }
                panel.showEmptyActions(true)
                if (lyricsRepository.hasAllFilesAccess) {
                    view.showMessage(getString(R.string.lbl_no_lyrics))
                } else {
                    view.showMessage(getString(R.string.lbl_no_lyrics_access)) {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + requireContext().packageName),
                            ),
                        )
                    }
                }
            }
    }

    override fun onDestroyBinding(binding: FragmentPlaybackPanelBinding) {
        playbackSettings.unregisterListener(this)
        playbackModel.lyricsProgress = 0f
        playbackModel.closeLyrics = null
        lyricsPanel = null
        __lyricsJob?.cancel()
        equalizerLauncher = null
        binding.playbackSong.isSelected = false
        binding.playbackArtist.isSelected = false
        userAwarePagerCallback?.release()
        binding.playbackPager?.adapter = null
    }

    override fun onSeekConfirmed(positionDs: Long) {
        playbackModel.seekTo(positionDs)
    }

    private fun updateSong(song: Song?) {
        if (song == null) {
            // Nothing to do.
            return
        }

        val binding = requireBinding()
        val context = requireContext()
        L.d("Updating song display: $song")
        val songName: String = song.name.resolve(context)
        val artistLine: String = song.artistLine(context)
        launchMemory.rememberSong(songName, artistLine)
        // Fade the titles in when the track actually changed
        if (binding.playbackSong.text.toString() != songName) {
            binding.playbackSong.translationX = 0f
            binding.playbackArtist.translationX = 0f
            binding.playbackSong.fadeIn()
            binding.playbackArtist.fadeIn(60L)
        }
        binding.playbackSong.text = songName
        binding.playbackArtist.text = artistLine
        binding.playbackSeekBar?.durationDs = song.durationMs.msToDs()
        lyricsPanel?.setSong(song, songName, song.artists.resolveNames(context))
        loadLyrics(song)
        loadWaveform(song)
    }

    private fun updateSleep(remainingMs: Long?) {
        val button = requireBinding().playbackSlotSleep
        button.isChecked = remainingMs != null
        button.contentDescription =
            if (remainingMs == null) getString(R.string.lbl_sleep_timer)
            else getString(R.string.fmt_sleep_running, (remainingMs + 59_999) / 60_000)
    }

    private fun updateRating(song: Song?, stats: Map<String, SongStats>) {
        val rating = song?.let { stats[it.statsKey()]?.rating } ?: 0
        val button = requireBinding().playbackRate
        button.contentDescription =
            if (rating > 0) "★".repeat(rating) else getString(R.string.desc_rate)
        // Stats change on every play too, no need to lay out again for those
        if (rating == __rating) return
        __rating = rating
        applyRating(requireBinding())
    }

    // One star per rating point, the button grows to fit them
    private fun applyRating(binding: FragmentPlaybackPanelBinding) {
        val button = binding.playbackRate
        val density: Float = resources.displayMetrics.density
        val res: Int = if (__rating > 0) R.drawable.ic_star_filled_24 else R.drawable.ic_star_24
        val icon =
            LayerDrawable(
                Array(maxOf(__rating, 1)) {
                    ContextCompat.getDrawable(requireContext(), res)!!.mutate()
                },
            )
        val step: Int = (20 * density).toInt()
        for (i in 0 until icon.numberOfLayers) {
            icon.setLayerInset(i, i * step, 0, (icon.numberOfLayers - 1 - i) * step, 0)
        }
        // 0 keeps the icon's own width instead of squashing it into a square
        button.iconSize = 0
        button.icon = icon
        button.updateLayoutParams<ViewGroup.LayoutParams> {
            width = maxOf(__rateWidth, icon.intrinsicWidth + (18 * density).toInt())
        }
    }

    private fun updatePosition(positionDs: Long) {
        requireBinding().playbackSeekBar?.positionDs = positionDs
        lyricsPanel?.setPositionDs(positionDs)
    }

    private fun updateRepeat(repeatMode: RepeatMode) {
        val repeatButton = requireBinding().playbackRepeat
        repeatButton.isChecked = repeatMode != RepeatMode.NONE
        repeatButton.setIconResource(repeatMode.icon)
    }

    private fun updatePlaying(isPlaying: Boolean) {
        requireBinding().playbackPlayPause.isChecked = isPlaying
        lyricsPanel?.setPlaying(isPlaying)
        requireBinding().playbackSeekBar?.setWaveEnabled(isPlaying)
    }

    private fun updateShuffled(isShuffled: Boolean) {
        requireBinding().playbackShuffle.isChecked = isShuffled
    }

    private fun updatePager(queue: PagerQueue) {
        requireBinding().playbackCounter.text = "${queue.index + 1} / ${queue.queue.size}"
        // Right now there's easily 140ms of frame skipping when going next/prev. This is primarily
        // the fault of specifically the nested bottom sheet UI setup, which is intractable to
        // optimize. If I don't do multiple remeasures/relayouts on every slightest state
        // instability
        // I will suddenly encounter insane issues where the sheet fails to measure, appears below
        // the sidebar, flies away, not changing with ui scale, etc, often only on third-party OEM
        // ROMs that randomly mangle  SDK APIs and the SystemUI chrome for no reason.
        //
        // Historically this was not an issue, as I did not animate next/prev. Now I do, and it's
        // highly noticeable. So at least for plain next/prev I have to hack around it, do not
        // execute any transition until the state has fully adjudicated and laid out the UI. It's
        // not effective for swiping but there's nothing I can do there.
        //
        // Eventually one day Claude Fable 6.7 will probably be able to figure out that you need to
        // reflect into System.FoobaCrumbo::beegieConnector(GoolaUtils.PlubBud) and call it
        // specifically with 0x189B31FA alongside disabling the AndroidX Helpo SuperCharge by
        // manually clobbering `BottomSheetM2InternalBoogieCompat::scrimbloManager` to null for it
        // to not actually randomly mangle the sheets and do it in 1 clean layout, but for now I
        // must do this to keep my sanity.
        //
        // Actual snippet here was codex, just cleaned & adapted it / cognitive ownership
        requireBinding().playbackPager.apply {
            if (!isAttachedToWindow) {
                post { updatePagerImpl(queue) }
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isHardwareAccelerated) {
                // New version using post-Q frame hooks
                viewTreeObserver.registerFrameCommitCallback {
                    post { postOnAnimation { updatePagerImpl(queue) } }
                }
                postInvalidateOnAnimation()
            } else {
                // Let current layout happen, then wait for the next to conclude
                postOnAnimation { postOnAnimation { updatePagerImpl(queue) } }
            }
        }
    }

    private fun updatePagerImpl(queue: PagerQueue) {
        // Android insanity means this may be executed after view destruction
        // but only on some devices.
        val binding = binding ?: return

        val command = playbackModel.pagerCommand.consume()
        if (command == null) {
            // This probably shouldn't happen in practice, as QueueViewModel directly
            // attaches to PlaybackStateManager and will basically always initialize
            // with a command as a result.
            //
            // If it does happen we should just make sure the UI state is aligned. Don't
            // want broken UI.
            coverPagerAdapter.update(queue.queue, null)
            binding.playbackPager.setCurrentItem(queue.index, false)
            return
        }

        if (command.update != null) {
            // queue needs to be updated.
            coverPagerAdapter.update(queue.queue, command.update)
        }

        if (command.scroll != null) {
            // we need to scroll, however the smooth scroll only really looks best
            // when we are only doing next/prev due to various factors. better to
            // just not animate on outright gotos or queue updates
            val delta = binding.playbackPager.currentItem - command.scroll
            if (delta == 0) {
                // user scroll, carry on
                return
            }
            if (command.update == null && abs(delta) == 1) {
                binding.playbackPager.smoothScrollByPageTo(command.scroll)
            } else {
                binding.playbackPager.setCurrentItem(command.scroll, false)
            }
        }
    }

    // Jumps to the song in whatever page is open, wobbles the title if it isn't in there
    private fun locateInOpenPage() {
        homeModel.requestLocate()
        view?.postDelayed(
            {
                if (view == null) return@postDelayed
                if (homeModel.locateFound) playbackModel.openMain()
                else requireBinding().playbackSong.shake()
            },
            120,
        )
    }

    private fun navigateToCurrentSong() {
        playbackModel.song.value?.let(detailModel::showAlbum)
    }

    private fun navigateToCurrentArtist() {
        playbackModel.song.value?.let(detailModel::showArtist)
    }

    private fun navigateToCurrentAlbum() {
        playbackModel.song.value?.let { detailModel.showAlbum(it.album) }
    }

    override fun tap() = playbackModel.togglePlaying()

    private fun fire(direction: SwipeDirection) {
        when (gestureSettings.actionFor(direction)) {
            GestureAction.NONE -> {}
            GestureAction.NEXT -> playbackModel.next()
            GestureAction.PREVIOUS -> playbackModel.prev()
            GestureAction.SEEK_FORWARD -> playbackModel.stepForward()
            GestureAction.SEEK_BACKWARD -> playbackModel.stepBackwards()
            GestureAction.PLAY_PAUSE -> playbackModel.togglePlaying()
            GestureAction.SHUFFLE -> playbackModel.toggleShuffled()
            GestureAction.REPEAT -> playbackModel.toggleRepeatMode()
            GestureAction.OPEN_QUEUE -> playbackModel.openQueue()
            GestureAction.OPEN_LYRICS -> toggleLyrics(true)
            GestureAction.CLOSE_PLAYER -> playbackModel.openMain()
        }
    }

    override fun seek(direction: Direction) {
        when (direction) {
            Direction.FORWARDS -> playbackModel.stepForward()
            Direction.BACKWARDS -> playbackModel.stepBackwards()
        }
    }

    private companion object {
        // Same order as the speed button setting
        val SPEED_SLOTS =
            listOf("eq", "sleep", "repeat", "shuffle", "edit", "playlist", "lyrics", "queue")
    }
}
