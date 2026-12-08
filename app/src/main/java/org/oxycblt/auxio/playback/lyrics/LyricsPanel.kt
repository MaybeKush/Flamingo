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
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.ui.LayoutArea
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
    private val progressBar: SeekBar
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

    init {
        LayoutInflater.from(context).inflate(R.layout.view_lyrics_panel, this, true)
        cover = findViewById(R.id.lyrics_strip_cover)
        title = findViewById(R.id.lyrics_strip_song)
        info = findViewById(R.id.lyrics_strip_info)
        playPause = findViewById(R.id.lyrics_strip_play_pause)
        progressBar = findViewById(R.id.lyrics_strip_progress)
        host = findViewById(R.id.lyrics_host)
        findViewById<FrameLayout>(R.id.lyrics_host).addView(lyricsView, LayoutParams(-1, -1))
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
        playPause.setOnClickListener { onPlayPause() }
        progressBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {}

                override fun onStartTrackingTouch(bar: SeekBar) {
                    __seeking = true
                }

                override fun onStopTrackingTouch(bar: SeekBar) {
                    __seeking = false
                    // The bar counts in tenths of a second
                    onSeek(bar.progress * 100L)
                }
            },
        )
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
    }

    /** The search on browser and manual search buttons, for when nothing was found. */
    fun showEmptyActions(show: Boolean) {
        emptyActions.visibility = if (show) VISIBLE else GONE
    }

    private fun setRomanized(on: Boolean) {
        lyricsView.romanized = on
        romanizeButton.alpha = if (on) 1f else 0.5f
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
        if (wasOpen != isOpen) onOpenChanged(isOpen)
        if (progress == target) {
            setProgress(target)
            return
        }
        __anim =
            ValueAnimator.ofFloat(progress, target).apply {
                duration = (260 * abs(target - progress)).toLong().coerceAtLeast(120)
                interpolator = DecelerateInterpolator(1.6f)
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
