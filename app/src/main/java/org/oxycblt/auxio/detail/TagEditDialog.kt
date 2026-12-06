/*
 * Copyright (c) 2026 Auxio Project
 * TagEditDialog.kt is part of Auxio.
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

import android.app.Dialog
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.metadata.TagWriter
import org.oxycblt.musikr.tag.Name

@AndroidEntryPoint
class TagEditDialog : DialogFragment() {
    @Inject lateinit var musicRepository: MusicRepository
    private val musicModel: MusicViewModel by activityViewModels()
    private val __fields = LinkedHashMap<String, EditText>()
    private val __initial = HashMap<String, String>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val song: Song? =
            requireArguments()
                .getString(ARG_UID)
                ?.let { Music.UID.fromString(it) }
                ?.let {
                    musicRepository.library?.findSong(it)
                }
        val form = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val pad = (20 * resources.displayMetrics.density).toInt()
        form.setPadding(pad, pad / 2, pad, 0)
        if (song != null) {
            val values =
                linkedMapOf(
                    "TITLE" to (getString(R.string.lbl_tag_title) to known(song.name)),
                    "ARTIST" to
                        (getString(R.string.lbl_tag_artist) to
                            song.artists.joinToString("; ") { known(it.name) }),
                    "ALBUM" to (getString(R.string.lbl_tag_album) to known(song.album.name)),
                    "GENRE" to
                        (getString(R.string.lbl_tag_genre) to
                            song.genres.joinToString("; ") { known(it.name) }),
                    "DATE" to (getString(R.string.lbl_tag_year) to (song.date?.toString() ?: "")),
                    "TRACKNUMBER" to
                        (getString(R.string.lbl_tag_track) to (song.track?.toString() ?: "")),
                    "DISCNUMBER" to
                        (getString(R.string.lbl_tag_disc) to (song.disc?.number?.toString() ?: "")),
                )
            for ((key, pair) in values) {
                val edit =
                    EditText(context).apply {
                        hint = pair.first
                        setText(pair.second)
                        inputType =
                            if (key == "TRACKNUMBER" || key == "DISCNUMBER")
                                InputType.TYPE_CLASS_NUMBER
                            else InputType.TYPE_CLASS_TEXT
                        setSingleLine()
                    }
                __initial[key] = pair.second
                form.addView(
                    TextView(context).apply {
                        text = pair.first
                        textSize = 12f
                        setPadding(0, pad / 2, 0, 0)
                    },
                )
                __fields[key] = edit
                form.addView(
                    edit,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }
        val scroll = ScrollView(context).apply { addView(form) }
        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.lbl_edit_tags)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.lbl_fetch_cover) { _, _ ->
                if (song != null) fetchCover(song)
            }
            .setPositiveButton(R.string.lbl_save) { _, _ -> if (song != null) save(song) }
            .create()
    }

    private fun fetchCover(song: Song) {
        val activity = requireActivity()
        val context = activity.applicationContext
        val model: MusicViewModel = musicModel
        val term =
            listOf(__fields["ARTIST"], __fields["ALBUM"])
                .mapNotNull { it?.text?.toString()?.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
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
            showCoverChoice(activity, context, song, model, urls, 0)
        }
    }

    private fun showCoverChoice(
        activity: androidx.fragment.app.FragmentActivity,
        context: android.content.Context,
        song: Song,
        model: MusicViewModel,
        urls: List<String>,
        index: Int,
    ) {
        activity.lifecycleScope.launch {
            val bytes: ByteArray? =
                withContext(Dispatchers.IO) {
                    try {
                        CoverFetcher().download(urls[index])
                    } catch (e: Exception) {
                        null
                    }
                }
            val bitmap = bytes?.let {
                android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)
            }
            if (bytes == null || bitmap == null) {
                context.showToast(R.string.lng_cover_none)
                return@launch
            }
            val image = android.widget.ImageView(activity).apply { setImageBitmap(bitmap) }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.lbl_fetch_cover)
                .setView(image)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.lbl_next) { _, _ ->
                    showCoverChoice(activity, context, song, model, urls, (index + 1) % urls.size)
                }
                .setPositiveButton(R.string.lbl_save) { _, _ ->
                    activity.lifecycleScope.launch {
                        val ok =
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
                        context.showToast(
                            if (ok) R.string.lng_tags_saved else R.string.lng_tags_failed,
                        )
                        if (ok) model.refresh()
                    }
                }
                .show()
        }
    }

    private fun known(name: Name): String = (name as? Name.Known)?.raw ?: ""

    private fun save(song: Song) {
        val context = requireContext().applicationContext
        val changes = LinkedHashMap<String, String>()
        for ((key, edit) in __fields) {
            val now = edit.text.toString().trim()
            if (now != __initial[key]) changes[key] = now
        }
        if (changes.isEmpty()) return
        val model: MusicViewModel = musicModel
        requireActivity().lifecycleScope.launch {
            val ok =
                withContext(Dispatchers.IO) {
                    try {
                        val pfd: ParcelFileDescriptor =
                            context.contentResolver.openFileDescriptor(song.uri, "rw")
                                ?: return@withContext false
                        TagWriter.write(pfd.detachFd(), changes)
                    } catch (e: Exception) {
                        false
                    }
                }
            context.showToast(if (ok) R.string.lng_tags_saved else R.string.lng_tags_failed)
            if (ok) model.refresh()
        }
    }

    companion object {
        private const val ARG_UID = "uid"

        fun newInstance(song: Song) =
            TagEditDialog().apply { arguments = bundleOf(ARG_UID to song.uid.toString()) }
    }
}
