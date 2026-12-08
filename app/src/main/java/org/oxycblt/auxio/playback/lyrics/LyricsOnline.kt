/*
 * Copyright (c) 2026 Auxio Project
 * LyricsOnline.kt is part of Auxio.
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

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class LyricsCandidate(
    val title: String,
    val artist: String,
    val durationSec: Int,
    val synced: String?,
    val plain: String?,
) {
    val raw: String?
        get() = synced ?: plain
}

/** Looks lyrics up on lrclib.net, no account or key needed. */
/** The server is rate limiting or down. */
class LyricsBusyException(val retryAfterMs: Long) : IOException("Lyrics server busy")

@Singleton
class LyricsOnline @Inject constructor() {
    suspend fun search(title: String, artist: String): List<LyricsCandidate> =
        try {
            searchOrThrow(title, artist)
        } catch (e: IOException) {
            emptyList()
        }

    private suspend fun searchOrThrow(title: String, artist: String): List<LyricsCandidate> =
        withContext(Dispatchers.IO) {
            if (title.isBlank()) return@withContext emptyList()
            var found: List<LyricsCandidate> =
                query(
                    "track_name=" +
                        Uri.encode(title) +
                        if (artist.isBlank()) "" else "&artist_name=" + Uri.encode(artist),
                )
            if (found.isEmpty() && artist.isNotBlank()) {
                delay(RETRY_GAP_MS)
                found = query("q=" + Uri.encode("$title $artist"))
            }
            found
        }

    /** The best match for a song, only one whose length is close so it's the right track. */
    suspend fun best(title: String, artist: String, durationSec: Int): LyricsCandidate? =
        pick(search(title, artist), durationSec)

    /** Like [best], but throws if the server couldn't be asked. */
    suspend fun bestOrThrow(title: String, artist: String, durationSec: Int): LyricsCandidate? =
        pick(searchOrThrow(title, artist), durationSec)

    private fun pick(found: List<LyricsCandidate>, durationSec: Int): LyricsCandidate? =
        found
            .filter { it.raw != null }
            .filter {
                durationSec <= 0 || it.durationSec <= 0 || abs(it.durationSec - durationSec) <= 5
            }
            .let { list -> list.firstOrNull { it.synced != null } ?: list.firstOrNull() }

    private fun query(params: String): List<LyricsCandidate> {
        val conn =
            URL("https://lrclib.net/api/search?$params").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "Flamingo Music Player")
            val code: Int = conn.responseCode
            if (code == 429 || code >= 500) {
                val seconds: Long = conn.getHeaderField("Retry-After")?.toLongOrNull() ?: 0
                throw LyricsBusyException(seconds * 1000)
            }
            if (code != HttpURLConnection.HTTP_OK) return emptyList()
            return parse(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: JSONException) {
            // Something else answered, like a wifi login page
            throw IOException(e)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(json: String): List<LyricsCandidate> {
        val array = JSONArray(json)
        val out = mutableListOf<LyricsCandidate>()
        for (i in 0 until array.length()) {
            val o: JSONObject = array.optJSONObject(i) ?: continue
            val synced: String? = o.text("syncedLyrics")
            val plain: String? = o.text("plainLyrics")
            if (synced == null && plain == null) continue
            out.add(
                LyricsCandidate(
                    o.text("trackName") ?: "",
                    o.text("artistName") ?: "",
                    o.optDouble("duration", 0.0).toInt(),
                    synced,
                    plain,
                ),
            )
        }
        return out
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private companion object {
        const val RETRY_GAP_MS = 500L
    }
}
