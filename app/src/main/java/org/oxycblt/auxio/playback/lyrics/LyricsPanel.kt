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

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.musikr.Song

/**
 * Full player lyrics. Covers the whole player (the controls are hidden under it), keeps a compact
 * strip with the song, play/pause and progress at the bottom. Swipe down or tap the strip to leave.
 */
class LyricsPanel(context: Context, onSeek: (Long) -> Unit) : FrameLayout(context) {
    val lyricsView = LyricsView(context, onSeek)
    var onClose: () -> Unit = {}
    var onPlayPause: () -> Unit = {}
    val isOpen: Boolean
        get() = visibility == VISIBLE

    private val cover: CoverView
    private val title: TextView
    private val info: TextView
    private val playPause: MaterialButton
    private val progress: LinearProgressIndicator
    private val dp = resources.displayMetrics.density

    init {
        LayoutInflater.from(context).inflate(R.layout.view_lyrics_panel, this, true)
        cover = findViewById(R.id.lyrics_strip_cover)
        title = findViewById(R.id.lyrics_strip_song)
        info = findViewById(R.id.lyrics_strip_info)
        playPause = findViewById(R.id.lyrics_strip_play_pause)
        progress = findViewById(R.id.lyrics_strip_progress)
        findViewById<FrameLayout>(R.id.lyrics_host).addView(lyricsView, LayoutParams(-1, -1))
        findViewById<View>(R.id.lyrics_close).setOnClickListener { onClose() }
        findViewById<View>(R.id.lyrics_strip).setOnClickListener { onClose() }
        playPause.setOnClickListener { onPlayPause() }
        // Swallow taps so nothing leaks to the player underneath
        isClickable = true
        visibility = GONE
    }

    fun setSong(song: Song, name: String, artist: String) {
        cover.bind(song)
        title.text = name
        info.text = artist
        progress.max = (song.durationMs / 100).toInt()
    }

    fun setPlaying(playing: Boolean) {
        playPause.isChecked = playing
    }

    fun setPositionDs(positionDs: Long) {
        progress.progress = positionDs.toInt()
        lyricsView.setPosition(positionDs * 100)
    }

    fun open() {
        if (isOpen) return
        animate().cancel()
        visibility = VISIBLE
        alpha = 0f
        translationY = 28 * dp
        lyricsView.snapToCurrent()
        animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    fun close() {
        if (!isOpen) return
        animate().cancel()
        animate()
            .alpha(0f)
            .translationY(28 * dp)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { visibility = GONE }
            .start()
    }
}
