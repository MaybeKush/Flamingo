/*
 * Copyright (c) 2026 Auxio Project
 * CoverFetcher.kt is part of Auxio.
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

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

class CoverFetcher {
    // Blocking, call off the main thread
    fun search(source: Source): List<Option> {
        val query = URLEncoder.encode(source.term, "UTF-8")
        val body =
            get(
                "https://itunes.apple.com/search?media=music&entity=${source.entity}" +
                    "&country=${source.country}&limit=200&term=$query",
            )
        val results = JSONObject(String(body)).getJSONArray("results")
        val options = ArrayList<Option>()
        for (i in 0 until results.length()) {
            val small = results.getJSONObject(i).optString("artworkUrl100")
            if (small.isNotEmpty())
                options.add(
                    Option(
                        small.replace("100x100bb", "300x300bb"),
                        small.replace("100x100bb", "1000x1000bb"),
                    ),
                )
        }
        return options
    }

    /** One request. iTunes ignores page numbers, so "more" has to be a different search. */
    class Source(val term: String, val entity: String, val country: String)

    /** One search result: a small [thumb] for the grid and the [full] size image. */
    class Option(val thumb: String, val full: String)

    fun download(url: String): ByteArray = get(url)

    /** Searches to go through in order, closest matches first. */
    fun sourcesFor(term: String): List<Source> {
        val sources =
            arrayListOf(
                Source(term, "album", HOME_STORE),
                Source(term, "song", HOME_STORE),
            )
        for (country in OTHER_STORES) sources.add(Source(term, "album", country))
        // Out of close matches, so drop words from the end
        val words: List<String> = term.split(' ').filter { it.isNotBlank() }
        for (count in words.size - 1 downTo 1) {
            val shorter: String = words.take(count).joinToString(" ")
            sources.add(Source(shorter, "album", HOME_STORE))
            sources.add(Source(shorter, "song", HOME_STORE))
        }
        return sources
    }

    private fun get(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        try {
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val HOME_STORE = "US"
        val OTHER_STORES = listOf("JP", "IN", "GB")
    }
}
