/*
 * Copyright (c) 2026 Auxio Project
 * LyricsPanel.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.lyrics

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.InsetDrawable
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.widget.doAfterTextChanged
import androidx.preference.PreferenceManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.playback.gesture.SwipeDirection
import org.oxycblt.auxio.playback.ui.SwipeTouchListener
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.PlayerBackdrop
import org.oxycblt.auxio.ui.acrylic.Swatch
import org.oxycblt.auxio.ui.acrylic.onPlacesChanged
import org.oxycblt.auxio.ui.acrylic.swatchOver
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.retro.PixelKey
import org.oxycblt.auxio.ui.retro.RetroSfx
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.ui.retro.accentColor
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.retro.pixelSteps
import org.oxycblt.auxio.util.getSystemServiceCompat
import org.oxycblt.musikr.Song

/**
 * Full player lyrics. Covers the whole player (the controls are hidden under it), keeps a compact
 * strip with the song, play/pause and progress at the bottom. Swipe down or tap the strip to leave.
 */
class LyricsPanel(context: Context, private val onSeek: (Long) -> Unit) : FrameLayout(context) {
    val lyricsView = LyricsView(context, onSeek)
    var onClose: () -> Unit = {}
    var onPlayPause: () -> Unit = {}
    /** Swiped the strip to the next song (true) or the previous one. */
    var onSwipe: (next: Boolean) -> Unit = {}
    /** 0 = hidden, 1 = fully open. Fires on every change, drags and animations included. */
    var onProgress: (Float) -> Unit = {}
    /** Fires when the panel settles on being open or closed. */
    var onOpenChanged: (Boolean) -> Unit = {}
    var onFind: () -> Unit = {}
    var onEdit: () -> Unit = {}
    var onOffset: () -> Unit = {}
    /** Open the browser search, the flag is whether "romanized" gets added. */
    var onBrowser: (Boolean) -> Unit = {}
    var isOpen = false
        private set

    var progress = 0f
        private set

    private val cover: CoverView
    private val title: TextView
    private val info: TextView
    private val playPause: MaterialButton
    private val progressBar: LinearProgressIndicator
    private val host: View
    private val romanizeButton: ImageButton
    private val emptyActions: View
    private val browserRomanized: CheckBox
    private val searchTool: View
    private val offsetTool: View
    private val searchBar: View
    private val searchText: EditText
    private val searchCount: TextView
    private val __imm = context.getSystemServiceCompat(InputMethodManager::class)
    val isSearching: Boolean
        get() = searchBar.visibility == VISIBLE

    private val prefs = context.getSharedPreferences("flamingo_lyrics", Context.MODE_PRIVATE)
    private val dp = resources.displayMetrics.density
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private var __anim: ValueAnimator? = null
    private var __downX = 0f
    private var __downY = 0f
    private var __lastY = 0f
    private var __lastTime = 0L
    private var __vy = 0f
    private var __dragging = false
    private var __fromList = false
    private var __seeking = false
    private var __enterFrom = 0f
    private var __palette: AcrylicPalette? = null

    /** Matches the panel to the player in the acrylic theme. */
    fun tint(palette: AcrylicPalette) {
        __palette = palette
        // Catches up in setProgress when it opens
        if (visibility == VISIBLE) paint(palette)
    }

    private fun paint(palette: AcrylicPalette) {
        val page: View = getChildAt(0)
        val backdrop: PlayerBackdrop =
            page.background as? PlayerBackdrop
                ?: PlayerBackdrop(false).also {
                    page.background = it
                    // Tool colors go by where they sit
                    page.onPlacesChanged({ tools() }) { __palette?.let(::tintTools) }
                }
        backdrop.palette = palette
        tintTools(palette)
        findViewById<View>(R.id.lyrics_strip).setBackgroundColor(palette.floor)
        lyricsView.accent = palette.primary.content
        progressBar.setIndicatorColor(palette.primary.content)
        progressBar.trackColor = ColorUtils.setAlphaComponent(palette.primary.content, 0x40)
    }

    private fun tools(): List<View> =
        findViewById<ViewGroup>(R.id.lyrics_tools).children.toList() +
            findViewById<View>(R.id.lyrics_tools) +
            findViewById<View>(R.id.lyrics_close)

    private fun tintTools(palette: AcrylicPalette) {
        val page: View = getChildAt(0)
        val backdrop: PlayerBackdrop = page.background as? PlayerBackdrop ?: return
        for (tool in tools()) {
            if (tool.id == R.id.lyrics_tools) continue
            val swatch: Swatch = tool.swatchOver(page, palette, backdrop::colorAt)
            tool.backgroundTintList = swatch.fillList
            (tool as? ImageView)?.imageTintList = swatch.iconList
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.view_lyrics_panel, this, true)
        cover = findViewById(R.id.lyrics_strip_cover)
        title = findViewById(R.id.lyrics_strip_song)
        info = findViewById(R.id.lyrics_strip_info)
        playPause = findViewById(R.id.lyrics_strip_play_pause)
        progressBar = findViewById(R.id.lyrics_strip_progress_bar)
        host = findViewById(R.id.lyrics_host)
        findViewById<FrameLayout>(R.id.lyrics_host).addView(lyricsView, LayoutParams(-1, -1))
        if (context.isGlass) {
            getChildAt(0).background = GlassDrawable(GlassTint.PLAYER)
            findViewById<View>(R.id.lyrics_strip).setBackgroundColor(GlassTint.MILK)
        }
        findViewById<View>(R.id.lyrics_close).setOnClickListener { onClose() }
        romanizeButton = findViewById(R.id.lyrics_tool_romanize)
        emptyActions = findViewById(R.id.lyrics_empty_actions)
        browserRomanized = findViewById(R.id.lyrics_browser_romanized)
        searchTool = findViewById(R.id.lyrics_tool_search)
        offsetTool = findViewById(R.id.lyrics_tool_offset)
        searchBar = findViewById(R.id.lyrics_search_bar)
        searchText = findViewById(R.id.lyrics_search_text)
        searchCount = findViewById(R.id.lyrics_search_count)
        searchTool.setOnClickListener { startSearch() }
        offsetTool.setOnClickListener { onOffset() }
        searchText.doAfterTextChanged {
            lyricsView.search(it?.toString().orEmpty())
            searchCount.text = lyricsView.matchLabel
        }
        searchText.setOnEditorActionListener { _, _, _ ->
            moveMatch(1)
            true
        }
        findViewById<View>(R.id.lyrics_search_previous).setOnClickListener { moveMatch(-1) }
        findViewById<View>(R.id.lyrics_search_next).setOnClickListener { moveMatch(1) }
        findViewById<View>(R.id.lyrics_search_close).setOnClickListener { endSearch() }
        findViewById<View>(R.id.lyrics_tool_find).setOnClickListener { onFind() }
        findViewById<View>(R.id.lyrics_tool_edit).setOnClickListener { onEdit() }
        findViewById<View>(R.id.lyrics_tool_browser).setOnClickListener {
            onBrowser(browserRomanized.isChecked)
        }
        findViewById<View>(R.id.lyrics_manual_search).setOnClickListener { onFind() }
        findViewById<View>(R.id.lyrics_browser_search).setOnClickListener {
            onBrowser(browserRomanized.isChecked)
        }
        // Remembered, so it carries over to every song
        browserRomanized.isChecked = prefs.getBoolean(KEY_BROWSER_ROMANIZED, false)
        browserRomanized.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(KEY_BROWSER_ROMANIZED, checked).apply()
        }
        setRomanized(prefs.getBoolean(KEY_ROMANIZE, false))
        romanizeButton.setOnClickListener {
            val next: Boolean = !lyricsView.romanized
            prefs.edit().putBoolean(KEY_ROMANIZE, next).apply()
            setRomanized(next)
        }
        findViewById<View>(R.id.lyrics_strip).setOnClickListener { onClose() }
        findViewById<View>(R.id.lyrics_strip)
            .setOnTouchListener(SwipeTouchListener(context, false, stripSwipe()))
        playPause.setOnClickListener { onPlayPause() }
        if (context.isRetro) pixelKeys()
        // Swallow taps so nothing leaks to the player underneath
        isClickable = true
        visibility = GONE
        LayoutArea.LYRICS.arrange(
            context,
            mapOf(
                "search" to searchTool,
                "offset" to offsetTool,
                "find" to findViewById<View>(R.id.lyrics_tool_find),
                "romanize" to romanizeButton,
                "edit" to findViewById<View>(R.id.lyrics_tool_edit),
                "browser" to findViewById<View>(R.id.lyrics_tool_browser),
            ),
            findViewById<ViewGroup>(R.id.lyrics_tools),
        )
    }

    fun setLyrics(lyrics: Lyrics?, offsetMs: Long = 0) {
        endSearch()
        lyricsView.setLyrics(lyrics)
        lyricsView.offsetMs = offsetMs
        setUsable(searchTool, lyrics != null)
        setUsable(offsetTool, lyrics?.synced == true)
    }

    private fun setUsable(button: View, usable: Boolean) {
        button.isEnabled = usable
        button.alpha = if (usable) 1f else 0.35f
    }

    private fun startSearch() {
        searchBar.visibility = VISIBLE
        searchText.requestFocus()
        __imm.showSoftInput(searchText, InputMethodManager.SHOW_IMPLICIT)
    }

    fun endSearch() {
        if (!isSearching) return
        __imm.hideSoftInputFromWindow(windowToken, 0)
        searchText.text = null
        searchText.clearFocus()
        searchBar.visibility = GONE
    }

    private fun moveMatch(step: Int) {
        lyricsView.moveMatch(step)
        searchCount.text = lyricsView.matchLabel
    }

    fun setSong(song: Song, name: String, artist: String) {
        cover.bind(song)
        title.text = name
        info.text = artist
        progressBar.max = (song.durationMs / 100).toInt()
        // Came from a swipe, slide the new song in from the opposite side
        if (__enterFrom == 0f) return
        val from: Float = __enterFrom * width * 0.5f
        __enterFrom = 0f
        for (view in swipedViews()) {
            view.animate().cancel()
            view.translationX = from
            view.alpha = 0f
            view.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
    }

    private fun swipedViews(): List<View> = listOf(cover, title, info)

    // Same as the mini player, only left/right, drags up and down stay with the panel
    private fun stripSwipe() =
        object : SwipeTouchListener.Handler {
            override val claimsDownDrag: Boolean = false

            override fun onStart(direction: SwipeDirection): Boolean =
                direction == SwipeDirection.LEFT || direction == SwipeDirection.RIGHT

            override fun onDrag(direction: SwipeDirection, dx: Float, dy: Float) {
                val fade: Float = (abs(dx) / (width * 0.6f).coerceAtLeast(1f)).coerceAtMost(1f)
                for (view in swipedViews()) {
                    view.translationX = dx
                    view.alpha = 1f - fade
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
                val far: Boolean = abs(dx) > width * 0.3f
                val fast: Boolean = abs(vx) > 900f
                val turnedBack: Boolean = far && fast && (dx < 0) != (vx < 0)
                if (cancelled || turnedBack || !(far || fast)) {
                    for (view in swipedViews()) view
                        .animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(180)
                        .start()
                    return
                }
                val goingLeft: Boolean = if (far) dx < 0 else vx < 0
                val sign: Float = if (goingLeft) -1f else 1f
                for (view in swipedViews()) view
                    .animate()
                    .translationX(sign * width * 0.5f)
                    .alpha(0f)
                    .setDuration(110)
                    .start()
                __enterFrom = -sign
                // Nothing to land on (end of queue) would leave it faded out
                postDelayed(
                    {
                        if (__enterFrom == 0f) return@postDelayed
                        __enterFrom = 0f
                        for (view in swipedViews()) view
                            .animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(180)
                            .start()
                    },
                    700,
                )
                onSwipe(goingLeft)
            }
        }

    /** The search on browser and manual search buttons, for when nothing was found. */
    fun showEmptyActions(show: Boolean) {
        emptyActions.visibility = if (show) VISIBLE else GONE
    }

    private fun setRomanized(on: Boolean) {
        lyricsView.romanized = on
        // Pixel art shows it as a key staying pushed in instead
        romanizeButton.isActivated = on
        if (!context.isRetro) romanizeButton.alpha = if (on) 1f else 0.5f
    }

    private fun pixelKeys() {
        val white: Int = context.getColor(R.color.retro_white)
        val tools: List<View> =
            findViewById<ViewGroup>(R.id.lyrics_tools).children.toList() +
                findViewById<View>(R.id.lyrics_close)
        for (tool in tools) {
            tool.background = PixelKey(context)
            (tool as? ImageView)?.imageTintList = ColorStateList.valueOf(white)
        }
        romanizeButton.imageTintList =
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf()),
                intArrayOf(context.accentColor, white),
            )
        // The search bar's buttons sit edge to edge, the inset keeps them apart
        val side: Int = (2 * dp).toInt()
        val ends: Int = (6 * dp).toInt()
        for (id in
            intArrayOf(
                R.id.lyrics_search_previous,
                R.id.lyrics_search_next,
                R.id.lyrics_search_close,
            )) {
            val button: ImageView = findViewById(id)
            button.background = InsetDrawable(PixelKey(context), side, ends, side, ends)
            button.imageTintList = ColorStateList.valueOf(white)
        }
    }

    // Same as the mini player, the line only seeks if that setting is on
    private fun applySeekbarSetting() {
        val enabled: Boolean =
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(context.getString(R.string.set_key_mini_seekbar), false)
        findViewById<View>(R.id.lyrics_strip_progress).apply {
            minimumHeight = if (enabled) (22 * dp).toInt() else 0
            setOnTouchListener(if (enabled) seekListener else null)
            // Plain click-through when off
            isClickable = enabled
        }
    }

    private val seekListener = View.OnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                scrub(event)
            }
            MotionEvent.ACTION_MOVE -> scrub(event)
            MotionEvent.ACTION_UP -> {
                scrub(event)
                __seeking = false
                // The bar counts in tenths of a second
                onSeek(progressBar.progress * 100L)
            }
            MotionEvent.ACTION_CANCEL -> __seeking = false
        }
        true
    }

    private fun scrub(event: MotionEvent) {
        val fraction: Float =
            ((event.x - progressBar.left) / progressBar.width.coerceAtLeast(1)).coerceIn(0f, 1f)
        __seeking = true
        progressBar.progress = (fraction * progressBar.max).toInt()
    }

    fun setPlaying(playing: Boolean) {
        playPause.isChecked = playing
    }

    fun setPositionDs(positionDs: Long) {
        if (!__seeking) progressBar.progress = positionDs.toInt()
        lyricsView.setPosition(positionDs * 100)
    }

    /** Fade and slide follow [value], so a drag and the settle animation look the same. */
    fun setProgress(value: Float) {
        if (visibility != VISIBLE && value > 0f) {
            applySeekbarSetting()
            __palette?.let(::paint)
        }
        progress = value.coerceIn(0f, 1f)
        visibility = if (progress > 0f) VISIBLE else GONE
        alpha = progress
        translationY = (1f - progress) * SLIDE_DP * dp
        onProgress(progress)
    }

    /** Starts a drag-open from the closed state, call [setProgress] with the finger after. */
    fun beginOpenDrag() {
        __anim?.cancel()
        if (progress == 0f) lyricsView.snapToCurrent()
    }

    /** Lets go of a drag, picks open or closed from where it is and how fast it was going. */
    fun settle(open: Boolean) = animateTo(if (open) 1f else 0f)

    fun open() = animateTo(1f)

    fun close() = animateTo(0f)

    private fun animateTo(target: Float) {
        __anim?.cancel()
        if (target < 1f) endSearch()
        val wasOpen: Boolean = isOpen
        isOpen = target >= 1f
        if (progress == 0f && target >= 1f) lyricsView.snapToCurrent()
        if (wasOpen != isOpen) {
            RetroSfx.play(if (isOpen) Sfx.TRANSITION else Sfx.TRANSITION_BACK)
            onOpenChanged(isOpen)
        }
        if (progress == target) {
            setProgress(target)
            return
        }
        __anim =
            ValueAnimator.ofFloat(progress, target).apply {
                duration = (260 * abs(target - progress)).toLong().coerceAtLeast(120)
                interpolator = DecelerateInterpolator(1.6f)
                pixelSteps(context)
                addUpdateListener { setProgress(it.animatedValue as Float) }
                start()
            }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                __downX = event.rawX
                __downY = event.rawY
                __lastY = __downY
                __lastTime = event.eventTime
                __vy = 0f
                __dragging = false
                val rect = android.graphics.Rect()
                host.getHitRect(rect)
                __fromList = rect.contains(event.x.toInt(), event.y.toInt())
                // Sheet shouldn't take a downward drag away from us
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (__dragging) return true
                val dy: Float = event.rawY - __downY
                val dx: Float = event.rawX - __downX
                // Mid list a down drag is the list scrolling, only at the top it closes the panel
                if (
                    dy > slop &&
                        dy > abs(dx) &&
                        isOpen &&
                        (!__fromList || !lyricsView.canScrollUp())
                ) {
                    startDrag()
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy: Float = event.rawY - __downY
                if (!__dragging) {
                    if (dy > slop && dy > abs(event.rawX - __downX) && isOpen) startDrag()
                    else return true
                }
                val elapsed: Long = event.eventTime - __lastTime
                if (elapsed > 0)
                    __vy = __vy * 0.4f + ((event.rawY - __lastY) * 1000f / elapsed) * 0.6f
                __lastY = event.rawY
                __lastTime = event.eventTime
                setProgress(1f - (dy.coerceAtLeast(0f) / (height * 0.45f).coerceAtLeast(1f)))
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (!__dragging) return true
                __dragging = false
                val fling: Boolean = __vy > 1200f
                val closeIt: Boolean =
                    event.actionMasked == MotionEvent.ACTION_UP && (fling || progress < 0.65f)
                if (closeIt) {
                    // Same path as the close button so everything else follows
                    animateTo(0f)
                } else animateTo(1f)
                return true
            }
        }
        return true
    }

    private fun startDrag() {
        __dragging = true
        __anim?.cancel()
        cancelChildLongPress()
    }

    private fun cancelChildLongPress() {
        for (i in 0 until childCount) getChildAt(i).cancelLongPress()
    }

    private companion object {
        const val SLIDE_DP = 56
        const val KEY_ROMANIZE = "romanize"
        const val KEY_BROWSER_ROMANIZED = "browser_romanized"
    }
}
