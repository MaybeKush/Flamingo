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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.playback.lyrics.LyricsIndex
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
     * @return A list of items filtered by the given query, closest first.
     */
    suspend fun search(
        items: Items,
        query: String,
        fuzzy: Boolean = true,
        lyrics: Boolean = false,
    ): Items

    /**
     * Input/output data to use with [SearchEngine].
     *
     * @param songs A list of [Song]s, null if empty.
     * @param albums A list of [Album]s, null if empty.
     * @param artists A list of [Artist]s, null if empty.
     * @param genres A list of [Genre]s, null if empty.
     * @param playlists A list of [Playlist], null if empty.
     * @param matches How close each of the items is. Only there in the output.
     */
    data class Items(
        val songs: Collection<Song>? = null,
        val albums: Collection<Album>? = null,
        val artists: Collection<Artist>? = null,
        val genres: Collection<Genre>? = null,
        val playlists: Collection<Playlist>? = null,
        val matches: Map<Music, Match> = emptyMap(),
    )

    /** How close an item is in [percent], and [where] the words were for items that are tied. */
    data class Match(val percent: Int, val where: Where)

    /** Better places first. */
    enum class Where {
        WHOLE_NAME,
        NAME_START,
        NAME,
        DETAILS,
        LYRICS,
    }
}

/** Equally close ones stay in the order they were in. */
fun <T : Music> List<T>.closestFirst(matches: Map<Music, SearchEngine.Match>): List<T> =
    sortedWith(
        compareByDescending<T> { matches[it]?.percent ?: 0 }.thenBy { matches[it]?.where },
    )

class SearchEngineImpl
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val lyricsIndex: LyricsIndex,
) : SearchEngine {
    // Haystack -> normalized. NFKD + regex per item per keystroke was most of the search time
    private val __normalized = ConcurrentHashMap<String, String>()

    override suspend fun search(
        items: SearchEngine.Items,
        query: String,
        fuzzy: Boolean,
        lyrics: Boolean,
    ): SearchEngine.Items {
        L.d("Launching search for $query")
        val job: CoroutineContext = coroutineContext
        if (__normalized.size > MAX_NORMALIZED) __normalized.clear()
        val matches = HashMap<Music, SearchEngine.Match>()
        var songs: List<Song>? =
            items.songs?.searchListImpl(query, job, fuzzy, matches) { song ->
                listOf(
                    song.artists.joinToString(" ") { it.name.resolve(context) },
                    song.album.name.resolve(context),
                    song.path.name ?: "",
                )
            }
        if (lyrics && items.songs != null) {
            val extra: List<Song> = lyricMatches(items.songs, query, job, fuzzy, matches)
            songs = ((songs ?: emptyList()) + extra).closestFirst(matches).ifEmpty { null }
        }
        return SearchEngine.Items(
            songs = songs,
            albums = items.albums?.searchListImpl(query, job, fuzzy, matches),
            artists = items.artists?.searchListImpl(query, job, fuzzy, matches),
            genres = items.genres?.searchListImpl(query, job, fuzzy, matches),
            playlists = items.playlists?.searchListImpl(query, job, fuzzy, matches),
            matches = matches,
        )
    }

    /**
     * Search a given [Music] list.
     *
     * @param query The query to search for. The routine will compare this query to the names of
     *   each object in the list and
     * @param matches Where to put how close each result is.
     * @param details Additional attributes to look for the words in, next to the name.
     */
    private inline fun <T : Music> Collection<T>.searchListImpl(
        query: String,
        job: CoroutineContext,
        fuzzy: Boolean,
        matches: MutableMap<Music, SearchEngine.Match>,
        details: (T) -> List<String> = { emptyList() },
    ): List<T>? {
        val wanted: String = normalize(query)
        val words: List<String> = wanted.split(' ').filter { it.isNotEmpty() }
        val matcher = WordMatcher(words, fuzzy)
        val found = mutableListOf<T>()
        for ((i, item) in withIndex()) {
            // A newer keystroke cancels this search, stop scanning instead of finishing it
            if (i % CANCEL_CHECK_EVERY == 0) job.ensureActive()
            val name = item.name
            val resolved = name.resolve(context)
            if (words.isEmpty()) {
                // Nothing but punctuation
                if (query.isBlank() || query !in resolved) continue
                matches[item] = SearchEngine.Match(100, SearchEngine.Where.NAME)
                found.add(item)
                continue
            }
            val title: String = normalized(resolved)
            matcher.start()
            matcher.read(title)
            (name as? Name.Known)?.sort?.let { matcher.read(normalized(it)) }
            val where: SearchEngine.Where =
                when {
                    !matcher.complete -> SearchEngine.Where.DETAILS
                    title == wanted -> SearchEngine.Where.WHOLE_NAME
                    title.startsWith(wanted) -> SearchEngine.Where.NAME_START
                    else -> SearchEngine.Where.NAME
                }
            if (matcher.percent < 100)
                for (detail in details(item)) matcher.read(normalized(detail))
            if (!matcher.complete) continue
            matches[item] = SearchEngine.Match(matcher.percent, where)
            found.add(item)
        }
        return found.closestFirst(matches).ifEmpty { null }
    }

    // Songs not in [matches] yet that have the words in their lyrics, the ones in there get the
    // better of the two. Only knows what has been indexed so far
    private fun lyricMatches(
        songs: Collection<Song>,
        query: String,
        job: CoroutineContext,
        fuzzy: Boolean,
        matches: MutableMap<Music, SearchEngine.Match>,
    ): List<Song> {
        val words: List<String> = plainWords(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        // One or two words with a typo would match half of the library
        val loose: Boolean = fuzzy && words.size >= MIN_LOOSE_WORDS
        val matcher = WordMatcher(words, loose)
        val found = mutableListOf<Song>()
        for ((i, song) in songs.withIndex()) {
            if (i % CANCEL_CHECK_EVERY == 0) job.ensureActive()
            val before: SearchEngine.Match? = matches[song]
            if (before?.percent == 100) continue
            val text: String = lyricsIndex.textOf(song) ?: continue
            if (!matcher.worthReading(text)) continue
            matcher.start()
            matcher.read(text)
            val percent: Int = matcher.percent
            if (!matcher.complete && (!loose || percent < MIN_LYRICS_PERCENT)) continue
            if (before != null && before.percent >= percent) continue
            matches[song] = SearchEngine.Match(percent, SearchEngine.Where.LYRICS)
            if (before == null) found.add(song)
        }
        return found
    }

    private fun normalized(text: String): String = __normalized.getOrPut(text) { normalize(text) }

    private fun normalize(text: String) =
        NORMALIZE_POST_PROCESSING_REGEX.replace(
                Normalizer.normalize(text, Normalizer.Form.NFKD),
                "",
            )
            .lowercase()

    private companion object {
        const val CANCEL_CHECK_EVERY = 256
        const val MAX_NORMALIZED = 120_000
        // Less than this of a query with a few words in the lyrics is just noise
        const val MIN_LYRICS_PERCENT = 60
        const val MIN_LOOSE_WORDS = 3

        /**
         * Converts the output of [Normalizer] to remove any junk characters added by it's
         * replacements, alongside punctuation.
         */
        val NORMALIZE_POST_PROCESSING_REGEX by lazy {
            Regex("(\\p{InCombiningDiacriticalMarks}+)|(\\p{Punct})")
        }
    }
}
