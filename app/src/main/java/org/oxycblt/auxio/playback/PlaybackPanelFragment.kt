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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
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
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.eq.EqualizerDialog
import org.oxycblt.auxio.playback.gesture.GestureAction
import org.oxycblt.auxio.playback.gesture.GestureSettings
import org.oxycblt.auxio.playback.gesture.SwipeDirection
import org.oxycblt.auxio.playback.lyrics.LyricsPanel
import org.oxycblt.auxio.playback.lyrics.LyricsRepository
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
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.fadeIn
import org.oxycblt.auxio.ui.shake
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.dampen
import org.oxycblt.auxio.util.realBottomGestureInset
import org.oxycblt.auxio.util.recycler
import org.oxycblt.auxio.util.smoothScrollByPageTo
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.auxio.util.systemGestureInsetsCompat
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
    StepperOverlay.Listener {
    @Inject lateinit var gestureSettings: GestureSettings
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
    private val listModel: ListViewModel by activityViewModels()
    private val queueModel: QueueViewModel by viewModels()
    private var equalizerLauncher: ActivityResultLauncher<Intent>? = null
    private var userAwarePagerCallback: UserAwarePagerCallback? = null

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
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.systemBarInsetsCompat
            // Room for the next-track pill and the nav row, those sit in the main layout
            val hasNavRow: Boolean = view.rootView.findViewById<View>(R.id.main_player_nav) != null
            view.updatePadding(
                bottom =
                    if (hasNavRow)
                        resources.getDimensionPixelSize(R.dimen.size_queue_bar) +
                            resources.getDimensionPixelSize(R.dimen.size_player_nav_reserve) +
                            view.realBottomGestureInset(insets.systemGestureInsetsCompat.bottom)
                    else bars.bottom,
            )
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
            setOnClickListener { homeModel.requestSource(SourceTarget.PLAYING_SOURCE) }
            setOnLongClickListener {
                locateInOpenPage()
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

        // Swipes work anywhere on the player, not just the cover
        val ctx = requireContext()
        binding.playbackSong.setOnTouchListener(SwipeTouchListener(ctx) { swipe(it) })
        binding.playbackArtist.setOnTouchListener(SwipeTouchListener(ctx) { swipe(it) })
        binding.playbackContent.setOnTouchListener(SwipeTouchListener(ctx, true) { swipe(it) })

        // Set up actions
        // TODO: Add better playback button accessibility
        binding.playbackRepeat.setOnClickListener { playbackModel.toggleRepeatMode() }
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
        binding.playbackLyrics.setOnClickListener { toggleLyrics() }
        binding.playbackSlotEq.setOnClickListener {
            EqualizerDialog().show(childFragmentManager, "equalizer")
        }
        binding.playbackSlotSleep.setOnClickListener { showSleepMenu() }
        binding.playbackSlotEdit.setOnClickListener {
            playbackModel.song.value?.let {
                TagEditDialog.newInstance(it)
                    .show(requireActivity().supportFragmentManager, "tag_edit")
            }
        }
        binding.playbackSlotPlaylist.setOnClickListener {
            playbackModel.song.value?.let { musicModel.addToPlaylist(it) }
        }
        binding.playbackQueueButton.setOnClickListener { playbackModel.openQueue() }

        // --- VIEWMODEL SETUP --
        collectImmediately(playbackModel.song, ::updateSong)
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

    @SuppressLint("ClickableViewAccessibility")
    private fun setupLyrics(binding: FragmentPlaybackPanelBinding) {
        val panel = LyricsPanel(requireContext()) { ms -> playbackModel.seekTo(ms / 100) }
        panel.onClose = { toggleLyrics(false) }
        panel.onPlayPause = { playbackModel.togglePlaying() }
        // Dragging down from the top of the lyrics hides the panel, same as the close button
        panel.lyricsView.onPullDown = { toggleLyrics(false) }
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
    private fun setupRating(binding: FragmentPlaybackPanelBinding) {
        val slider = RatingSliderView(requireContext())
        slider.visibility = View.INVISIBLE
        val params =
            ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
            )
        params.startToStart = binding.playbackRate.id
        params.bottomToBottom = binding.playbackRate.id
        // Added last so it draws over the cover, lyrics and the other buttons
        binding.playbackContent.addView(slider, params)
        var moved = false
        binding.playbackRate.setOnTouchListener { view, event ->
            val song: Song = playbackModel.song.value ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    moved = false
                    slider.show()
                    slider.setRating(maxOf(1, slider.ratingAt(event.x)))
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val before: Int = slider.rating
                    slider.setRating(slider.ratingAt(event.x))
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

    private fun toggleLyrics(open: Boolean = lyricsPanel?.isOpen != true) {
        val panel = lyricsPanel ?: return
        if (open) {
            loadLyrics(playbackModel.song.value, true)
            panel.open()
        } else panel.close()
        requireBinding().playbackLyrics.isChecked = open
    }

    private fun loadWaveform(song: Song) {
        val seekBar = requireBinding().playbackSeekBar ?: return
        __waveformJob?.cancel()
        seekBar.setWaveform(null)
        __waveformJob =
            viewLifecycleOwner.lifecycleScope.launch {
                seekBar.setWaveform(waveformRepository.get(song))
                // Next one is decoded now so skipping to it shows the waveform right away
                val pager: PagerQueue = playbackModel.pagerQueue.value
                pager.queue.getOrNull(pager.index + 1)?.let { waveformRepository.prefetch(it) }
            }
    }

    private fun loadLyrics(song: Song?, force: Boolean = false) {
        val panel = lyricsPanel ?: return
        val view = panel.lyricsView
        __lyricsJob?.cancel()
        if (song == null || (!force && !panel.isOpen)) return
        view.setLyrics(null)
        view.showMessage("…")
        __lyricsJob =
            viewLifecycleOwner.lifecycleScope.launch {
                val lyrics = lyricsRepository.load(song)
                if (lyrics != null) {
                    view.showMessage(null)
                    view.setLyrics(lyrics)
                } else if (lyricsRepository.hasAllFilesAccess) {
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
        val artistLine =
            "${song.artists.resolveNames(context)} - ${song.album.name.resolve(context)}"
        launchMemory.rememberSong(songName, artistLine)
        // Fade the titles in when the track actually changed
        if (binding.playbackSong.text.toString() != songName) {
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

    private fun showSleepMenu() {
        val anchor: View = requireBinding().playbackSlotSleep
        PopupMenu(requireContext(), anchor).apply {
            if (sleepTimer.remainingMs.value != null) menu.add(0, 0, 0, R.string.lbl_sleep_cancel)
            SLEEP_MINUTES.forEachIndexed { i, minutes ->
                menu.add(0, minutes, i + 1, getString(R.string.fmt_sleep_minutes, minutes))
            }
            setOnMenuItemClickListener {
                if (it.itemId == 0) sleepTimer.cancel() else sleepTimer.start(it.itemId)
                true
            }
            show()
        }
    }

    private fun updateSleep(remainingMs: Long?) {
        val button = requireBinding().playbackSlotSleep
        button.isChecked = remainingMs != null
        button.contentDescription =
            if (remainingMs == null) getString(R.string.lbl_sleep_timer)
            else getString(R.string.fmt_sleep_left, (remainingMs / 60_000) + 1)
    }

    private fun updateRating(song: Song?, stats: Map<String, SongStats>) {
        val rating = song?.let { stats[it.statsKey()]?.rating } ?: 0
        val button = requireBinding().playbackRate
        button.setIconResource(
            if (rating > 0) R.drawable.ic_star_filled_24 else R.drawable.ic_star_24,
        )
        button.contentDescription =
            if (rating > 0) "★".repeat(rating) else getString(R.string.desc_rate)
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

    override fun swipe(direction: SwipeDirection) {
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
        val SLEEP_MINUTES = intArrayOf(5, 10, 15, 30, 45, 60, 90)
    }
}
