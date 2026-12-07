/*
 * Copyright (c) 2026 Auxio Project
 * CoverSearch.kt is part of Auxio.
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

import android.content.Context
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.ScrollView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverOverrides
import org.oxycblt.auxio.image.covers.playlistCoverFile
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
import org.oxycblt.auxio.music.shownAlbum
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.metadata.TagWriter

/**
 * Album art search shared by songs and playlists. Asks for a search term, shows what was found and
 * hands the picked image to [onPicked], which says whether it could be saved.
 */
class CoverSearch(private val activity: FragmentActivity) {
    private val context: Context = activity.applicationContext

    fun show(initialTerm: String, onPicked: suspend (ByteArray) -> Boolean) {
        val pad: Int = (20 * activity.resources.displayMetrics.density).toInt()
        val input =
            EditText(activity).apply {
                setText(initialTerm)
                setSelection(text.length)
                setSingleLine()
            }
        val frame = FrameLayout(activity).apply { setPadding(pad, pad / 2, pad, 0) }
        frame.addView(input)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.lbl_album_art)
            .setView(frame)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.lbl_cover_search) { _, _ ->
                search(input.text.toString().trim(), onPicked)
            }
            .show()
    }

    private fun search(term: String, onPicked: suspend (ByteArray) -> Boolean) {
        if (term.isEmpty()) return
        activity.lifecycleScope.launch {
            val options: List<CoverFetcher.Option> =
                withContext(Dispatchers.IO) {
                    try {
                        CoverFetcher().search(term)
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            if (options.isEmpty()) {
                context.showToast(R.string.lng_cover_none)
                return@launch
            }
            showGrid(options, onPicked)
        }
    }

    // Every result as a tile, tapping one saves it
    private fun showGrid(
        options: List<CoverFetcher.Option>,
        onPicked: suspend (ByteArray) -> Boolean,
    ) {
        val dp: Float = activity.resources.displayMetrics.density
        val margin: Int = (3 * dp).toInt()
        val cell: Int = ((activity.resources.displayMetrics.widthPixels * 0.78f) / COLUMNS).toInt()
        val grid =
            GridLayout(activity).apply {
                columnCount = COLUMNS
                setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), 0)
            }
        val dialog =
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.lbl_album_art)
                .setView(ScrollView(activity).apply { addView(grid) })
                .setNegativeButton(android.R.string.cancel, null)
                .create()
        for (option in options) {
            val tile =
                ImageView(activity).apply {
                    layoutParams =
                        GridLayout.LayoutParams().apply {
                            width = cell
                            height = cell
                            setMargins(margin, margin, margin, margin)
                        }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(0x33FFFFFF)
                    setOnClickListener {
                        dialog.dismiss()
                        save(option.full, onPicked)
                    }
                }
            grid.addView(tile)
            activity.lifecycleScope.launch {
                val bytes: ByteArray? =
                    withContext(Dispatchers.IO) {
                        try {
                            CoverFetcher().download(option.thumb)
                        } catch (e: Exception) {
                            null
                        }
                    }
                val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (bitmap != null) tile.setImageBitmap(bitmap)
            }
        }
        dialog.show()
    }

    private fun save(url: String, onPicked: suspend (ByteArray) -> Boolean) {
        activity.lifecycleScope.launch {
            val bytes: ByteArray? =
                withContext(Dispatchers.IO) {
                    try {
                        CoverFetcher().download(url)
                    } catch (e: Exception) {
                        null
                    }
                }
            if (bytes == null) {
                context.showToast(R.string.lng_cover_failed)
                return@launch
            }
            val ok: Boolean = onPicked(bytes)
            context.showToast(if (ok) R.string.lng_cover_saved else R.string.lng_cover_failed)
        }
    }

    private companion object {
        const val COLUMNS = 3
    }
}

/** What to search for when a song's art is wanted. */
fun coverSearchTerm(context: Context, song: Song): String =
    "${song.artists.resolveNames(context)} ${song.shownAlbum(context) ?: song.name.resolve(context)}"
        .trim()

/**
 * Shows the image as the song's cover right away, and also writes it into the file as the embedded
 * cover when the file allows it.
 */
suspend fun saveSongCover(context: Context, song: Song, bytes: ByteArray): Boolean =
    withContext(Dispatchers.IO) {
        try {
            CoverOverrides.saveSong(context, song, bytes)
        } catch (e: Exception) {
            return@withContext false
        }
        try {
            val pfd: ParcelFileDescriptor? =
                context.contentResolver.openFileDescriptor(song.uri, "rw")
            if (pfd != null) TagWriter.writeCover(pfd.detachFd(), bytes, "image/jpeg")
        } catch (e: Exception) {
            // The override still shows, only the file stays as it was
        }
        true
    }

/** Keeps the image as the playlist's own cover, used instead of the stack of song covers. */
suspend fun savePlaylistCover(context: Context, playlist: Playlist, bytes: ByteArray): Boolean =
    withContext(Dispatchers.IO) {
        try {
            context.playlistCoverFile(playlist.uid.toString()).writeBytes(bytes)
            CoverOverrides.changed()
            true
        } catch (e: Exception) {
            false
        }
    }
