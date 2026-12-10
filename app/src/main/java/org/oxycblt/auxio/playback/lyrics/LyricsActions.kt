/*
 * Copyright (c) 2026 Auxio Project
 * LyricsActions.kt is part of Auxio.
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
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.ui.squircle
import org.oxycblt.musikr.Song

/** The dialogs behind the lyrics buttons: find (pick from online results), edit and offset. */
class LyricsActions(
    private val context: Context,
    private val repository: LyricsRepository,
    private val scope: CoroutineScope,
) {
    private val dp: Float = context.resources.displayMetrics.density

    fun edit(song: Song, onChanged: () -> Unit) {
        scope.launch {
            val input =
                EditText(context).apply {
                    setText(repository.raw(song) ?: "")
                    hint = context.getString(R.string.lbl_lyrics_edit_hint)
                    gravity = Gravity.TOP or Gravity.START
                    inputType =
                        InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    minLines = 12
                    maxLines = 18
                    isVerticalScrollBarEnabled = true
                }
            val box = FrameLayout(context)
            box.setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
            box.addView(input, FrameLayout.LayoutParams(-1, -2))
            SfxDialogBuilder(context)
                .setTitle(R.string.lbl_lyrics_edit)
                .setView(box)
                .setPositiveButton(R.string.lbl_lyrics_save) { _, _ ->
                    scope.launch {
                        // Timed or plain is worked out from the text itself when it's read back
                        if (!repository.save(song, input.text.toString())) repository.clear(song)
                        onChanged()
                    }
                }
                .setNeutralButton(R.string.lbl_lyrics_clear) { _, _ ->
                    scope.launch {
                        repository.clear(song)
                        onChanged()
                    }
                }
                .setNegativeButton(R.string.lbl_cancel, null)
                .show()
        }
    }

    fun offset(song: Song, onChanged: (Long) -> Unit) {
        val current: Long = repository.offsetMs(song)
        val input =
            EditText(context).apply {
                inputType =
                    InputType.TYPE_CLASS_NUMBER or
                        InputType.TYPE_NUMBER_FLAG_DECIMAL or
                        InputType.TYPE_NUMBER_FLAG_SIGNED
                // Two decimals at most
                filters =
                    arrayOf(
                        InputFilter { source, start, end, dest, from, to ->
                            val result: String =
                                dest.substring(0, from) +
                                    source.substring(start, end) +
                                    dest.substring(to)
                            if (OFFSET_INPUT.matches(result)) null else ""
                        },
                    )
                hint = "0.00"
                if (current != 0L) setText("%.2f".format(Locale.US, current / 1000.0))
                selectAll()
            }
        val box = FrameLayout(context)
        box.setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
        box.addView(input, FrameLayout.LayoutParams(-1, -2))
        fun store(offset: Long) {
            repository.setOffsetMs(song, offset)
            onChanged(offset)
        }
        SfxDialogBuilder(context)
            .setTitle(R.string.lbl_lyrics_offset)
            .setMessage(R.string.lng_lyrics_offset)
            .setView(box)
            .setPositiveButton(R.string.lbl_lyrics_save) { _, _ ->
                val seconds: Double =
                    input.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                // No further than the song is long
                store(
                    ((seconds * 100).roundToLong() * 10).coerceIn(
                        -song.durationMs,
                        song.durationMs,
                    ),
                )
            }
            .setNeutralButton(R.string.lbl_reset) { _, _ -> store(0) }
            .setNegativeButton(R.string.lbl_cancel, null)
            .show()
    }

    fun find(song: Song, onChanged: () -> Unit) {
        val title =
            EditText(context).apply {
                hint = context.getString(R.string.lbl_lyrics_title)
                setText(repository.searchTitle(song))
                setSingleLine()
            }
        val artist =
            EditText(context).apply {
                hint = context.getString(R.string.lbl_lyrics_artist)
                setText(repository.searchArtist(song))
                setSingleLine()
            }
        val status = TextView(context)
        status.setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
        val adapter = ArrayAdapter<String>(context, android.R.layout.simple_list_item_1)
        val list = ListView(context)
        list.adapter = adapter
        val searchButton = MaterialButton(context)
        searchButton.squircle()
        searchButton.setText(R.string.lbl_lyrics_find)
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
        column.addView(title)
        column.addView(artist)
        column.addView(searchButton)
        column.addView(status)
        column.addView(list, LinearLayout.LayoutParams(-1, (280 * dp).toInt()))
        val dialog =
            SfxDialogBuilder(context)
                .setTitle(R.string.lbl_lyrics_manual)
                .setView(column)
                .setNegativeButton(R.string.lbl_cancel, null)
                .create()

        val results = mutableListOf<LyricsCandidate>()
        fun run() {
            status.setText(R.string.lbl_lyrics_searching)
            scope.launch {
                val found: List<LyricsCandidate> =
                    repository.search(title.text.toString().trim(), artist.text.toString().trim())
                results.clear()
                results.addAll(found)
                adapter.clear()
                adapter.addAll(found.map(::label))
                status.text =
                    if (found.isEmpty()) context.getString(R.string.lbl_lyrics_no_results) else ""
            }
        }
        searchButton.setOnClickListener { run() }
        list.setOnItemClickListener { _, _, position, _ ->
            val picked: LyricsCandidate =
                results.getOrNull(position) ?: return@setOnItemClickListener
            scope.launch {
                repository.save(song, picked.raw ?: "")
                // Timed differently, the old offset doesn't fit
                repository.setOffsetMs(song, 0)
                dialog.dismiss()
                onChanged()
            }
        }
        dialog.show()
        run()
    }

    private fun label(candidate: LyricsCandidate): String {
        val kind: Int =
            if (candidate.synced != null) R.string.lbl_lyrics_synced else R.string.lbl_lyrics_plain
        val length: String =
            "%d:%02d".format(candidate.durationSec / 60, candidate.durationSec % 60)
        return "${candidate.title} - ${candidate.artist}\n$length  ${context.getString(kind)}"
    }

    private companion object {
        val OFFSET_INPUT = Regex("""-?\d*([.,]\d{0,2})?""")
    }
}
