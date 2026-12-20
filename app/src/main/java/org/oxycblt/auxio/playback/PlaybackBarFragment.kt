/*
 * Copyright (c) 2022 Auxio Project
 * PlaybackBarFragment.kt is part of Auxio.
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

import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.preference.PreferenceManager
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentPlaybackBarBinding
import org.oxycblt.auxio.detail.DetailViewModel
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.home.SourceTarget
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.playback.gesture.SwipeDirection
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.auxio.playback.ui.SwipeTouchListener
import org.oxycblt.auxio.ui.ViewBindingFragment
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicViewModel
import org.oxycblt.auxio.ui.acrylic.PaletteAnimator
import org.oxycblt.auxio.ui.acrylic.Swatch
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.retro.PixelFrame
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.shake
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * A [ViewBindingFragment] that shows the current playback state in a compact manner.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class PlaybackBarFragment : ViewBindingFragment<FragmentPlaybackBarBinding>() {
    private val playbackModel: PlaybackViewModel by activityViewModels()
    private val detailModel: DetailViewModel by activityViewModels()
    private val homeModel: HomeViewModel by activityViewModels()
    private val acrylicModel: AcrylicViewModel by activityViewModels()
    private var __paletteAnimator: PaletteAnimator? = null
    private var __prefs: SharedPreferences? = null
    private val __holdLonger = Runnable {
        binding?.root?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        showSource()
    }
    private var __scrubbing = false
    private var __scrubDs = 0L
    private var __playingDs = 0L
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == getString(R.string.set_key_mini_seekbar)) applySeekbarSetting()
    }
    private val seekListener = View.OnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                scrub(event)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                scrub(event)
                true
            }
            MotionEvent.ACTION_UP -> {
                scrub(event)
                playbackModel.seekTo(__scrubDs)
                __scrubbing = false
                binding?.playbackProgressBar?.marker = -1
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                __scrubbing = false
                binding?.playbackProgressBar?.marker = -1
                true
            }
            else -> false
        }
    }

    // Only left/right, vertical drags stay with the sheet so swipe up still opens the player
    private val swipeHandler =
        object : SwipeTouchListener.Handler {
            override val claimsDownDrag: Boolean = false

            override fun onStart(direction: SwipeDirection): Boolean {
                if (direction != SwipeDirection.LEFT && direction != SwipeDirection.RIGHT)
                    return false
                // New swipe before the last one settled, finish it now
                if (__swapPending) {
                    binding?.root?.removeCallbacks(__swapPeek)
                    __swapPeek.run()
                }
                return true
            }

            override fun onDrag(direction: SwipeDirection, dx: Float, dy: Float) {
                val content: View = binding?.root ?: return
                val fade: Float = (abs(dx) / (content.width * 0.6f)).coerceAtMost(1f)
                for (view in swipedViews()) {
                    view.translationX = dx
                    view.alpha = 1f - fade
                }
                peek(dx, fade)
            }

            override fun onEnd(
                direction: SwipeDirection,
                dx: Float,
                dy: Float,
                vx: Float,
                vy: Float,
                cancelled: Boolean,
            ) {
                val root: View = binding?.root ?: return
                val far: Boolean = abs(dx) > root.width * 0.3f
                val fast: Boolean = abs(vx) > 900f
                // Finger coming back as it lets go is a cancel, a small drag the other way is a
                // fling
                val turnedBack: Boolean = far && fast && (dx < 0) != (vx < 0)
                val committed: Boolean = !cancelled && !turnedBack && (far || fast)
                if (!committed) {
                    for (view in swipedViews()) view
                        .animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(180)
                        .start()
                    hidePeek(animated = true)
                    return
                }
                // Next song finishes fading in where the old one was
                if (__peekStep != 0)
                    for (view in peekViews()) view
                        .animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(PEEK_SETTLE_MS)
                        .start()
                __peekSettlesAt = SystemClock.uptimeMillis() + PEEK_SETTLE_MS
                // Slide out the way it was going, the new song slides in from the other side
                // The side it ended on decides, the one it started toward can differ after a wobble
                val goingLeft: Boolean = if (far) dx < 0 else vx < 0
                val sign: Float = if (goingLeft) -1f else 1f
                for (view in swipedViews()) view
                    .animate()
                    .translationX(sign * root.width * 0.5f)
                    .alpha(0f)
                    .setDuration(
                        110,
                    )
                    .start()
                __enterFrom = -sign
                root.postDelayed({ if (__enterFrom != 0f) resetSwiped() }, 700)
                if (goingLeft) playbackModel.next() else playbackModel.prevSong()
            }
        }
    private var __enterFrom = 0f
    private var __peekStep = 0
    private var __peekSettlesAt = 0L
    private var __swapPending = false
    private val __swapPeek = Runnable {
        __swapPending = false
        for (view in swipedViews()) {
            view.animate().cancel()
            view.translationX = 0f
            view.alpha = 1f
        }
        hidePeek()
    }
    private val swipeListener: SwipeTouchListener by lazy {
        SwipeTouchListener(requireContext(), false, swipeHandler)
    }

    private fun swipedViews(): List<View> {
        val binding = binding ?: return emptyList()
        return listOf(binding.playbackCover, binding.playbackSong, binding.playbackInfo)
    }

    private fun peekViews(): List<View> {
        val binding = binding ?: return emptyList()
        return listOf(binding.playbackPeekCover, binding.playbackPeekSong, binding.playbackPeekInfo)
    }

    // Shows the song a swipe would land on, fading in from the side it's coming from
    private fun peek(dx: Float, fade: Float) {
        val binding = binding ?: return
        if (dx == 0f) return
        val step: Int = if (dx < 0) 1 else -1
        if (__peekStep != step) {
            val pager: PagerQueue = playbackModel.pagerQueue.value
            val song: Song = pager.queue.getOrNull(pager.index + step) ?: return hidePeek()
            val context = requireContext()
            binding.playbackPeekCover.bind(song)
            binding.playbackPeekSong.text = song.name.resolve(context)
            binding.playbackPeekInfo.text = song.artists.resolveNames(context)
            for (view in peekViews()) {
                view.animate().cancel()
                view.isVisible = true
            }
            __peekStep = step
        }
        val half: Float = binding.root.width * 0.5f
        val shift: Float =
            if (dx < 0) (dx + half).coerceAtLeast(0f) else (dx - half).coerceAtMost(0f)
        for (view in peekViews()) {
            view.translationX = shift
            view.alpha = fade
        }
    }

    private fun hidePeek(animated: Boolean = false) {
        __peekStep = 0
        for (view in peekViews()) {
            view.animate().cancel()
            if (animated)
                view
                    .animate()
                    .alpha(0f)
                    .setDuration(150)
                    .withEndAction {
                        view.translationX = 0f
                        view.visibility = View.INVISIBLE
                    }
                    .start()
            else {
                view.alpha = 0f
                view.translationX = 0f
                view.visibility = View.INVISIBLE
            }
        }
    }

    private fun resetSwiped() {
        __enterFrom = 0f
        hidePeek()
        for (view in swipedViews()) view
            .animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(180)
            .start()
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentPlaybackBarBinding.inflate(inflater)

    override fun onBindingCreated(
        binding: FragmentPlaybackBarBinding,
        savedInstanceState: Bundle?,
    ) {
        super.onBindingCreated(binding, savedInstanceState)
        if (requireContext().isAcrylic) {
            val animator = PaletteAnimator({ binding.root.isShown }) { applyPalette(binding, it) }
            __paletteAnimator = animator
            collectImmediately(acrylicModel.palette, animator::show)
        }
        if (requireContext().isRetro) {
            for (cover in listOf(binding.playbackCover, binding.playbackPeekCover)) cover
                .framePixels(PixelFrame.MINI_UNIT_DP)
        }

        // --- UI SETUP ---
        binding.root.apply {
            setOnTouchListener { view, event ->
                val handled: Boolean = swipeListener.onTouch(view, event)
                val lifted: Boolean =
                    event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL
                if (lifted || swipeListener.isSwiping) view.removeCallbacks(__holdLonger)
                handled
            }
            setOnClickListener { playbackModel.openPlayback() }
            setOnLongClickListener {
                locateInOpenPage()
                postDelayed(__holdLonger, HOLD_LONGER_MS)
                true
            }
        }

        __prefs =
            PreferenceManager.getDefaultSharedPreferences(requireContext()).also {
                it.registerOnSharedPreferenceChangeListener(prefListener)
            }
        applySeekbarSetting()

        // Set up marquee on song information
        binding.playbackSong.isSelected = true
        binding.playbackInfo.isSelected = true

        // Set up actions
        binding.playbackPlayPause.setOnClickListener { playbackModel.togglePlaying() }

        // -- VIEWMODEL SETUP ---
        collectImmediately(playbackModel.song, ::updateSong)
        collectImmediately(playbackModel.isPlaying, ::updatePlaying)
        collectImmediately(playbackModel.positionDs, ::updatePosition)
        collectImmediately(
            playbackModel.currentBarAction,
            playbackModel.repeatMode,
            playbackModel.isShuffled,
            ::updateBarAction,
        )
    }

    private fun applyPalette(binding: FragmentPlaybackBarBinding, palette: AcrylicPalette) {
        // The bar is one flat color, so everything on it stands against that
        val swatch: Swatch = palette.against(palette.floor)
        val content: Int = swatch.content
        binding.playbackPlayPause.backgroundTintList = swatch.fillList
        binding.playbackPlayPause.iconTint = ColorStateList.valueOf(content)
        binding.playbackSecondaryAction.apply {
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            iconTint = ColorStateList.valueOf(content)
            strokeColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(content, 0x55))
        }
        binding.playbackProgressBar.setIndicatorColor(content)
        binding.playbackProgressBar.trackColor = ColorUtils.setAlphaComponent(content, 0x40)
        binding.playbackInfo.setTextColor(content)
        binding.playbackPeekInfo.setTextColor(content)
    }

    override fun onDestroyBinding(binding: FragmentPlaybackBarBinding) {
        super.onDestroyBinding(binding)
        __paletteAnimator?.cancel()
        __paletteAnimator = null
        binding.root.removeCallbacks(__holdLonger)
        binding.root.removeCallbacks(__swapPeek)
        __swapPending = false
        __prefs?.unregisterOnSharedPreferenceChangeListener(prefListener)
        __prefs = null
        binding.playbackSecondaryAction.clearPendingIcon()
        // Marquee elements leak if they are not disabled when the views are destroyed.
        binding.playbackSong.isSelected = false
        binding.playbackInfo.isSelected = false
    }

    private fun updateSong(song: Song?) {
        if (song == null) {
            // Nothing to do.
            return
        }

        val context = requireContext()
        val binding = requireBinding()
        binding.playbackCover.bind(song)
        binding.playbackSong.text = song.name.resolve(context)
        binding.playbackInfo.text = song.artists.resolveNames(context)
        binding.playbackProgressBar.max = song.durationMs.msToDs().toInt()
        if (__enterFrom != 0f && __peekStep != 0) {
            // The peek already showed this song, swap it for the real views once it slid into place
            // Real views hold the new song now, so hide them till then
            __enterFrom = 0f
            for (view in swipedViews()) {
                view.animate().cancel()
                view.alpha = 0f
            }
            val wait: Long = (__peekSettlesAt - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            __swapPending = true
            binding.root.removeCallbacks(__swapPeek)
            binding.root.postDelayed(__swapPeek, wait)
        } else if (__enterFrom != 0f) {
            // Came from a swipe, slide the new song in from the opposite side
            val from: Float = __enterFrom * binding.root.width * 0.5f
            __enterFrom = 0f
            for (view in swipedViews()) {
                view.animate().cancel()
                view.translationX = from
                view.alpha = 0f
                view.animate().translationX(0f).alpha(1f).setDuration(200).start()
            }
        }
    }

    private fun updatePlaying(isPlaying: Boolean) {
        requireBinding().playbackPlayPause.isChecked = isPlaying
    }

    // Touching the line under the mini player jumps to that part of the song, if enabled
    private fun applySeekbarSetting() {
        val binding = binding ?: return
        val enabled: Boolean =
            __prefs?.getBoolean(getString(R.string.set_key_mini_seekbar), false) ?: false
        binding.playbackProgressContainer.apply {
            minimumHeight = if (enabled) (22 * resources.displayMetrics.density).toInt() else 0
            setOnTouchListener(if (enabled) seekListener else null)
            // Plain click-through when off
            isClickable = enabled
        }
    }

    private fun scrub(event: MotionEvent) {
        val bar = requireBinding().playbackProgressBar
        val fraction: Float = ((event.x - bar.left) / bar.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        __scrubbing = true
        __scrubDs = (fraction * bar.max).toLong()
        bar.progress = __scrubDs.toInt()
        bar.marker = __playingDs.toInt()
    }

    private fun updatePosition(positionDs: Long) {
        __playingDs = positionDs
        if (__scrubbing) {
            requireBinding().playbackProgressBar.marker = positionDs.toInt()
            return
        }
        requireBinding().playbackProgressBar.progress = positionDs.toInt()
    }

    private fun updateBarAction(
        actionMode: ActionMode,
        repeatMode: RepeatMode,
        isShuffled: Boolean,
    ) {
        val binding = requireBinding()
        // Next lives in the player, the mini player only keeps repeat/shuffle if picked
        binding.playbackSecondaryAction.isVisible = actionMode != ActionMode.NEXT
        when (actionMode) {
            ActionMode.NEXT -> {
                L.d("Using skip next action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.ic_skip_next_24)
                        contentDescription = getString(R.string.desc_skip_next)
                        setOnClickListener { playbackModel.next() }
                        setOnLongClickListener(null)
                        isLongClickable = false
                        isChecked = false
                        tag = actionMode
                    }
                }
            }
            ActionMode.REPEAT -> {
                L.d("Using repeat mode action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        contentDescription = getString(R.string.desc_change_repeat)
                        setOnClickListener { playbackModel.toggleRepeatMode() }
                        setOnLongClickListener {
                            requireContext()
                                .showRepeatModes(
                                    playbackModel.repeatMode.value,
                                    playbackModel::setRepeatMode,
                                )
                            true
                        }
                        tag = actionMode
                    }
                    setIconResource(repeatMode.icon)
                    isChecked = repeatMode != RepeatMode.NONE
                }
            }
            ActionMode.SHUFFLE -> {
                L.d("Using shuffle action")
                binding.playbackSecondaryAction.apply {
                    if (tag != actionMode) {
                        setIconResource(R.drawable.sel_shuffle_state_24)
                        contentDescription = getString(R.string.desc_shuffle)
                        setOnClickListener { postDelayed({ playbackModel.toggleShuffled() }, 40) }
                        setOnLongClickListener(null)
                        isLongClickable = false
                        tag = actionMode
                    }
                    isChecked = isShuffled
                }
            }
        }
    }

    // Jumps to the song in whatever list is open, wobbles if it isn't in there
    private fun locateInOpenPage() {
        homeModel.requestLocate()
        view?.postDelayed(
            {
                if (!homeModel.locateFound) binding?.root?.shake()
            },
            120,
        )
    }

    // Jumps to the song in the list it's playing from, wobbles if it isn't in there anymore
    private fun showSource() {
        homeModel.requestSource(SourceTarget.PLAYING_SOURCE)
        view?.postDelayed(
            {
                if (!homeModel.locateFound) binding?.root?.shake()
            },
            LOCATE_CHECK_MS,
        )
    }

    private companion object {
        const val HOLD_LONGER_MS = 1050L
        const val PEEK_SETTLE_MS = 110L
        // The page and its list need a moment to open
        const val LOCATE_CHECK_MS = 600L
    }
}
