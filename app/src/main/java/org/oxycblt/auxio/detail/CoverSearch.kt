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
import android.widget.ImageView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.covers.playlistCoverFile
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.music.resolveNames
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
            val urls: List<String> =
                withContext(Dispatchers.IO) {
                    try {
                        CoverFetcher().search(term)
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            if (urls.isEmpty()) {
                context.showToast(R.string.lng_cover_none)
                return@launch
            }
            choose(urls, 0, onPicked)
        }
    }

    private fun choose(urls: List<String>, index: Int, onPicked: suspend (ByteArray) -> Boolean) {
        activity.lifecycleScope.launch {
            val bytes: ByteArray? =
                withContext(Dispatchers.IO) {
                    try {
                        CoverFetcher().download(urls[index])
                    } catch (e: Exception) {
                        null
                    }
                }
            val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            if (bytes == null || bitmap == null) {
                context.showToast(R.string.lng_cover_none)
                return@launch
            }
            val image = ImageView(activity).apply { setImageBitmap(bitmap) }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.lbl_album_art)
                .setView(image)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.lbl_next) { _, _ ->
                    choose(urls, (index + 1) % urls.size, onPicked)
                }
                .setPositiveButton(R.string.lbl_save) { _, _ ->
                    activity.lifecycleScope.launch {
                        val ok: Boolean = onPicked(bytes)
                        context.showToast(
                            if (ok) R.string.lng_cover_saved else R.string.lng_cover_failed,
                        )
                    }
                }
                .show()
        }
    }
}

/** What to search for when a song's art is wanted. */
fun coverSearchTerm(context: Context, song: Song): String =
    "${song.artists.resolveNames(context)} ${song.album.name.resolve(context)}".trim()

/** Writes the image into the song's file as its embedded cover. */
suspend fun saveSongCover(context: Context, song: Song, bytes: ByteArray): Boolean =
    withContext(Dispatchers.IO) {
        try {
            val pfd: ParcelFileDescriptor =
                context.contentResolver.openFileDescriptor(song.uri, "rw")
                    ?: return@withContext false
            TagWriter.writeCover(pfd.detachFd(), bytes, "image/jpeg")
        } catch (e: Exception) {
            false
        }
    }

/** Keeps the image as the playlist's own cover, used instead of the stack of song covers. */
suspend fun savePlaylistCover(context: Context, playlist: Playlist, bytes: ByteArray): Boolean =
    withContext(Dispatchers.IO) {
        try {
            context.playlistCoverFile(playlist.uid.toString()).writeBytes(bytes)
            true
        } catch (e: Exception) {
            false
        }
    }
