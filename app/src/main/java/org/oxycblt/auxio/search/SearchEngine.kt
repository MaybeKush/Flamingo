/*
 * Copyright (c) 2023 Auxio Project
 * SearchEngine.kt is part of Auxio.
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
 
package org.oxycblt.auxio.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Normalizer
import javax.inject.Inject
import org.oxycblt.auxio.music.resolve
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.tag.Name
import timber.log.Timber as L

/**
 * Implements the fuzzy-ish searching algorithm used in the search view.
 *
 * @author Alexander Capehart
 */
interface SearchEngine {
    /**
     * Begin a search.
     *
     * @param items The items to search over.
     * @param query The query to search for.
     * @return A list of items filtered by the given query.
     */
    suspend fun search(items: Items, query: String): Items

    /**
     * Input/output data to use with [SearchEngine].
     *
     * @param songs A list of [Song]s, null if empty.
     * @param albums A list of [Album]s, null if empty.
     * @param artists A list of [Artist]s, null if empty.
     * @param genres A list of [Genre]s, null if empty.
     * @param playlists A list of [Playlist], null if empty.
     */
    data class Items(
        val songs: Collection<Song>? = null,
        val albums: Collection<Album>? = null,
        val artists: Collection<Artist>? = null,
        val genres: Collection<Genre>? = null,
        val playlists: Collection<Playlist>? = null,
    )
}

class SearchEngineImpl @Inject constructor(@ApplicationContext private val context: Context) :
    SearchEngine {
    override suspend fun search(items: SearchEngine.Items, query: String): SearchEngine.Items {
        L.d("Launching search for $query")
        return SearchEngine.Items(
            songs =
                items.songs?.searchListImpl(query) { song ->
                    val artists = song.artists.joinToString(" ") { it.name.resolve(context) }
                    "${song.path.name ?: ""} ${song.album.name.resolve(context)} $artists"
                },
            albums = items.albums?.searchListImpl(query),
            artists = items.artists?.searchListImpl(query),
            genres = items.genres?.searchListImpl(query),
            playlists = items.playlists?.searchListImpl(query),
        )
    }

    /**
     * Search a given [Music] list.
     *
     * @param query The query to search for. The routine will compare this query to the names of
     *   each object in the list and
     * @param fallback Additional comparison code to run if the item does not match the query
     *   initially. This can be used to compare against additional attributes to improve search
     *   result quality.
     */
    private inline fun <T : Music> Collection<T>.searchListImpl(
        query: String,
        extraText: (T) -> String = { "" },
    ): List<T>? {
        val tokens = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        return mapNotNull { item ->
            val name = item.name
            val resolved = name.resolve(context)
            val sort = (name as? Name.Known)?.sort ?: ""
            val haystack = "$resolved $sort ${extraText(item)}"
            val score = fuzzyScore(query, tokens, resolved, normalize(haystack))
            if (score > 0) item to score else null
        }
            .sortedByDescending { it.second }
            .map { it.first }
            .ifEmpty { null }
    }

    private fun normalize(text: String) =
        NORMALIZE_POST_PROCESSING_REGEX.replace(
                Normalizer.normalize(text, Normalizer.Form.NFKD),
                "",
            )
            .lowercase()

    // 0 = no match. Higher = closer
    private fun fuzzyScore(
        query: String,
        tokens: List<String>,
        name: String,
        haystack: String,
    ): Int {
        if (name.contains(query, ignoreCase = true)) {
            return if (name.startsWith(query, ignoreCase = true)) 100 else 90
        }
        val words = haystack.split(' ', '-', '_', '.').filter { it.isNotEmpty() }
        var score = 80
        for (token in tokens) {
            val t = normalize(token)
            if (haystack.contains(t)) continue
            val maxEdits = if (t.length >= 7) 2 else if (t.length >= 4) 1 else 0
            if (maxEdits == 0) return 0
            val close = words.any { w ->
                editDistance(t, w.take(t.length + 1)) <= maxEdits || editDistance(t, w) <= maxEdits
            }
            if (!close) return 0
            score -= 20
        }
        return score
    }

    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 99
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    private companion object {
        /**
         * Converts the output of [Normalizer] to remove any junk characters added by it's
         * replacements, alongside punctuation.
         */
        val NORMALIZE_POST_PROCESSING_REGEX by lazy {
            Regex("(\\p{InCombiningDiacriticalMarks}+)|(\\p{Punct})")
        }
    }
}
