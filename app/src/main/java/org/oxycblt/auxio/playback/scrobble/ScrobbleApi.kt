/*
 * Copyright (c) 2026 Auxio Project
 * ScrobbleApi.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.scrobble

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.oxycblt.auxio.BuildConfig

enum class ScrobbleService(val label: String, val url: String) {
    LASTFM("Last.fm", "https://ws.audioscrobbler.com/2.0/"),
    LIBREFM("Libre.fm", "https://libre.fm/2.0/"),
    LISTENBRAINZ("ListenBrainz", "https://api.listenbrainz.org/1/"),
}

data class ScrobbleTrack(
    val artist: String,
    val title: String,
    val album: String?,
    val durationSec: Long,
    /** When it started playing, in unix seconds. */
    val startedAt: Long,
)

/** [session] is a session key, or the user token on ListenBrainz. */
data class ScrobbleCredentials(val session: String, val apiKey: String, val apiSecret: String)

class ScrobbleLogin(val user: String, val credentials: ScrobbleCredentials)

/** The login itself is the problem. */
class ScrobbleAuthException(message: String) : IOException(message)

/** Sending the same thing again won't help. */
class ScrobbleRejectedException(message: String) : Exception(message)

/** Never log anything from in here, it's all passwords and keys. All calls block. */
class ScrobbleApi @Inject constructor() {
    /** On ListenBrainz [password] is the user token and the rest is unused. */
    fun login(
        service: ScrobbleService,
        user: String,
        password: String,
        apiKey: String,
        apiSecret: String,
    ): ScrobbleLogin {
        if (service == ScrobbleService.LISTENBRAINZ) return validateToken(password)
        val libre: Boolean = service == ScrobbleService.LIBREFM
        // Libre.fm takes any key
        val key: String = if (libre) LIBRE_KEY else apiKey
        val secret: String = if (libre) LIBRE_KEY else apiSecret
        val params: MutableMap<String, String> =
            mutableMapOf("method" to "auth.getMobileSession", "username" to user, "api_key" to key)
        // It still uses the old hashed login
        if (libre) params["authToken"] = md5(user + md5(password))
        else params["password"] = password
        val reply: String =
            try {
                signed(service, params, secret)
            } catch (e: ScrobbleAuthException) {
                if (!libre || user == user.lowercase()) throw e
                // Unsure if it hashes the name as typed or lowercased
                params["authToken"] = md5(user.lowercase() + md5(password))
                signed(service, params, secret)
            }
        val session: String =
            field(reply, "key") ?: throw ScrobbleRejectedException("No session in the reply")
        return ScrobbleLogin(
            field(reply, "name") ?: user,
            ScrobbleCredentials(session, key, secret),
        )
    }

    // Browser login needs the build to have its own key, see lastfm.properties
    val hasAppKey: Boolean
        get() = BuildConfig.LASTFM_KEY.isNotEmpty() && BuildConfig.LASTFM_SECRET.isNotEmpty()

    fun requestToken(): String {
        val params: Map<String, String> =
            mapOf("method" to "auth.getToken", "api_key" to BuildConfig.LASTFM_KEY)
        val reply: String = signed(ScrobbleService.LASTFM, params, BuildConfig.LASTFM_SECRET)
        return field(reply, "token") ?: throw ScrobbleRejectedException("No token in the reply")
    }

    fun authUrl(token: String): String =
        "https://www.last.fm/api/auth/?api_key=${BuildConfig.LASTFM_KEY}&token=$token"

    /** Only works once [token] has been allowed in the browser. */
    fun session(token: String): ScrobbleLogin {
        val params: Map<String, String> =
            mapOf(
                "method" to "auth.getSession",
                "api_key" to BuildConfig.LASTFM_KEY,
                "token" to token,
            )
        val reply: String = signed(ScrobbleService.LASTFM, params, BuildConfig.LASTFM_SECRET)
        val session: String =
            field(reply, "key") ?: throw ScrobbleRejectedException("No session in the reply")
        return ScrobbleLogin(
            field(reply, "name").orEmpty(),
            ScrobbleCredentials(session, BuildConfig.LASTFM_KEY, BuildConfig.LASTFM_SECRET),
        )
    }

    fun nowPlaying(
        service: ScrobbleService,
        credentials: ScrobbleCredentials,
        track: ScrobbleTrack,
    ) {
        if (service == ScrobbleService.LISTENBRAINZ) {
            listens(credentials, "playing_now", listOf(track))
            return
        }
        val params: MutableMap<String, String> =
            mutableMapOf(
                "method" to "track.updateNowPlaying",
                "api_key" to credentials.apiKey,
                "sk" to credentials.session,
                "artist" to track.artist,
                "track" to track.title,
                "duration" to track.durationSec.toString(),
            )
        track.album?.let { params["album"] = it }
        signed(service, params, credentials.apiSecret)
    }

    /** Up to 50 at a time. */
    fun submit(
        service: ScrobbleService,
        credentials: ScrobbleCredentials,
        tracks: List<ScrobbleTrack>,
    ) {
        if (service == ScrobbleService.LISTENBRAINZ) {
            listens(credentials, if (tracks.size == 1) "single" else "import", tracks)
            return
        }
        val params: MutableMap<String, String> =
            mutableMapOf(
                "method" to "track.scrobble",
                "api_key" to credentials.apiKey,
                "sk" to credentials.session,
            )
        tracks.forEachIndexed { i, track ->
            params["artist[$i]"] = track.artist
            params["track[$i]"] = track.title
            params["timestamp[$i]"] = track.startedAt.toString()
            params["duration[$i]"] = track.durationSec.toString()
            track.album?.let { params["album[$i]"] = it }
        }
        signed(service, params, credentials.apiSecret)
    }

    private fun validateToken(token: String): ScrobbleLogin {
        val (code, reply) = request(ScrobbleService.LISTENBRAINZ.url + "validate-token", token)
        val json: JSONObject =
            try {
                JSONObject(reply)
            } catch (e: JSONException) {
                throw IOException("HTTP $code")
            }
        if (!json.optBoolean("valid")) throw ScrobbleAuthException("Token not accepted")
        return ScrobbleLogin(json.optString("user_name"), ScrobbleCredentials(token, "", ""))
    }

    private fun listens(
        credentials: ScrobbleCredentials,
        type: String,
        tracks: List<ScrobbleTrack>,
    ) {
        val payload = JSONArray()
        for (track in tracks) {
            val info: JSONObject =
                JSONObject()
                    .put("duration_ms", track.durationSec * 1000)
                    .put("media_player", "Flamingo")
                    .put("submission_client", "Flamingo")
            val metadata: JSONObject =
                JSONObject()
                    .put("artist_name", track.artist)
                    .put("track_name", track.title)
                    .put("additional_info", info)
            track.album?.let { metadata.put("release_name", it) }
            val listen: JSONObject = JSONObject().put("track_metadata", metadata)
            if (type != "playing_now") listen.put("listened_at", track.startedAt)
            payload.put(listen)
        }
        val (code, _) =
            request(
                ScrobbleService.LISTENBRAINZ.url + "submit-listens",
                credentials.session,
                JSONObject().put("listen_type", type).put("payload", payload).toString(),
                "application/json",
            )
        when (code) {
            200 -> return
            401 -> throw ScrobbleAuthException("Token not accepted")
            400 -> throw ScrobbleRejectedException("HTTP 400")
            else -> throw IOException("HTTP $code")
        }
    }

    // The Last.fm style API, which Libre.fm copies
    private fun signed(
        service: ScrobbleService,
        params: Map<String, String>,
        secret: String,
    ): String {
        val signature: String =
            params.toSortedMap().entries.joinToString("") { it.key + it.value } + secret
        val all: Map<String, String> =
            params + mapOf("api_sig" to md5(signature), "format" to "json")
        val body: String =
            all.entries.joinToString("&") { Uri.encode(it.key) + "=" + Uri.encode(it.value) }
        val (code, reply) = request(service.url, null, body, "application/x-www-form-urlencoded")
        val error: Int? = errorCode(reply)
        if (error == null) {
            if (code !in 200..299) throw IOException("HTTP $code")
            return reply
        }
        val message: String = field(reply, "message") ?: "Error $error"
        throw when (error) {
            4,
            9,
            10,
            13,
            14,
            26 -> ScrobbleAuthException(message)
            8,
            11,
            16,
            29 -> IOException(message)
            else -> ScrobbleRejectedException(message)
        }
    }

    // Replies may be JSON or XML
    private fun errorCode(reply: String): Int? {
        if (reply.trimStart().startsWith("{")) {
            val json: JSONObject = parse(reply)
            return if (json.has("error")) json.optInt("error") else null
        }
        // Something else answered, like a rate limit or a wifi login page
        if (!reply.contains("<lfm")) throw IOException("Unreadable reply")
        if (reply.contains("status=\"ok\"")) return null
        return Regex("code=\"(\\d+)\"").find(reply)?.groupValues?.get(1)?.toInt() ?: 8
    }

    private fun field(reply: String, name: String): String? {
        if (!reply.trimStart().startsWith("{"))
            return Regex("<$name>(.*?)</$name>").find(reply)?.groupValues?.get(1)
        val json: JSONObject = parse(reply)
        val holder: JSONObject = json.optJSONObject("session") ?: json
        return holder.optString(name).ifEmpty { null }
    }

    private fun parse(reply: String): JSONObject =
        try {
            JSONObject(reply)
        } catch (e: JSONException) {
            throw IOException("Unreadable reply")
        }

    private fun request(
        url: String,
        token: String?,
        body: String? = null,
        type: String? = null,
    ): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "Flamingo Music Player")
            token?.let { conn.setRequestProperty("Authorization", "Token $it") }
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code: Int = conn.responseCode
            val stream = if (code < 400) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") {
            "%02x".format(it)
        }

    private companion object {
        const val LIBRE_KEY = "flamingoflamingoflamingoflamingo"
    }
}
