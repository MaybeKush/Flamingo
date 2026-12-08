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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isInvisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
        Catalogue(term, onPicked).show()
    }

    // Every result as a tile, tapping one saves it. Reaching the end loads more
    private inner class Catalogue(
        term: String,
        private val onPicked: suspend (ByteArray) -> Boolean,
    ) : RecyclerView.Adapter<Tile>() {
        private val sources = ArrayDeque(CoverFetcher().sourcesFor(term))
        private val options = ArrayList<CoverFetcher.Option>()
        private val seen = HashSet<String>()
        private val jobs = SupervisorJob(activity.lifecycleScope.coroutineContext[Job])
        private val scope = CoroutineScope(activity.lifecycleScope.coroutineContext + jobs)
        private val thumbGate = Semaphore(THUMB_LOADS)
        private val thumbs =
            object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
                override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
            }
        private val grid = RecyclerView(activity)
        private val progress = LinearProgressIndicator(activity).apply { isIndeterminate = true }
        private var __dialog: AlertDialog? = null
        private var __loading = false
        private var __failed = false

        fun show() {
            val metrics = activity.resources.displayMetrics
            val pad: Int = (12 * metrics.density).toInt()
            grid.layoutManager = GridLayoutManager(activity, COLUMNS)
            grid.adapter = this
            grid.setPadding(pad, 0, pad, 0)
            grid.addOnScrollListener(
                object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        if (!__failed) loadIfNearEnd()
                    }

                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        // A fresh drag retries a failed load
                        if (newState == RecyclerView.SCROLL_STATE_DRAGGING) loadIfNearEnd()
                    }
                },
            )
            val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            content.addView(progress)
            content.addView(
                grid,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (metrics.heightPixels * GRID_HEIGHT).toInt(),
                ),
            )
            __dialog =
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.lbl_album_art)
                    .setView(content)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setOnDismissListener { jobs.cancel() }
                    .show()
            loadMore()
        }

        override fun getItemCount(): Int = options.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Tile {
            val margin: Int = (3 * activity.resources.displayMetrics.density).toInt()
            val image =
                object : AppCompatImageView(activity) {
                    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
                    }
                }
            image.layoutParams =
                RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT,
                    )
                    .apply { setMargins(margin, margin, margin, margin) }
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setBackgroundColor(0x33FFFFFF)
            return Tile(image)
        }

        override fun onBindViewHolder(holder: Tile, position: Int) {
            val option: CoverFetcher.Option = options[position]
            val cached: Bitmap? = thumbs.get(option.thumb)
            holder.job?.cancel()
            holder.image.setImageBitmap(cached)
            holder.image.setOnClickListener {
                __dialog?.dismiss()
                save(option.full, onPicked)
            }
            if (cached != null) return
            holder.job = scope.launch {
                val bitmap: Bitmap? = thumbGate.withPermit {
                    withContext(Dispatchers.IO) {
                        try {
                            val bytes: ByteArray = CoverFetcher().download(option.thumb)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
                if (bitmap == null) return@launch
                thumbs.put(option.thumb, bitmap)
                holder.image.setImageBitmap(bitmap)
            }
        }

        override fun onViewRecycled(holder: Tile) {
            holder.job?.cancel()
        }

        private fun loadIfNearEnd() {
            val manager = grid.layoutManager as GridLayoutManager
            if (manager.findLastVisibleItemPosition() >= options.size - LOAD_AHEAD) loadMore()
        }

        private fun loadMore() {
            if (__loading) return
            val source: CoverFetcher.Source = sources.firstOrNull() ?: return
            __loading = true
            __failed = false
            progress.isInvisible = false
            scope.launch {
                val found: List<CoverFetcher.Option>? =
                    withContext(Dispatchers.IO) {
                        try {
                            CoverFetcher().search(source)
                        } catch (e: Exception) {
                            null
                        }
                    }
                __loading = false
                progress.isInvisible = true
                if (found == null) {
                    __failed = true
                    if (options.isEmpty()) giveUp(R.string.lng_cover_failed)
                    return@launch
                }
                sources.removeFirst()
                val fresh: List<CoverFetcher.Option> = found.filter { seen.add(it.thumb) }
                val start: Int = options.size
                options.addAll(fresh)
                notifyItemRangeInserted(start, fresh.size)
                if (sources.isEmpty() && options.isEmpty()) giveUp(R.string.lng_cover_none)
                // Might still be at the end, like when a search found nothing new
                else grid.post { loadIfNearEnd() }
            }
        }

        private fun giveUp(@StringRes messageRes: Int) {
            context.showToast(messageRes)
            __dialog?.dismiss()
        }
    }

    private class Tile(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var job: Job? = null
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
        const val LOAD_AHEAD = 12
        const val THUMB_LOADS = 4
        const val THUMB_CACHE_BYTES = 24 * 1024 * 1024
        const val GRID_HEIGHT = 0.6f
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
