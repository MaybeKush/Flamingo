/*
 * Copyright (c) 2026 Auxio Project
 * Scrobbler.kt is part of Auxio.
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

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber as L

/** Holds the logged in accounts and the scrobbles still waiting to go out. */
@Singleton
class Scrobbler
@Inject
constructor(@ApplicationContext context: Context, private val api: ScrobbleApi) {
    // Not in shared prefs, those get copied to the data folder where other apps can read them
    private val __file = AtomicFile(File(context.noBackupFilesDir, "scrobbling.json"))
    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val __sending = Mutex()
    private val __data: JSONObject by lazy { read() }

    /** The logged in name, or null. */
    @Synchronized fun user(service: ScrobbleService): String? = account(service)?.optString("user")

    /** The service stopped accepting the login. */
    @Synchronized
    fun needsLogin(service: ScrobbleService): Boolean =
        account(service)?.optBoolean("expired") == true

    suspend fun login(
        service: ScrobbleService,
        user: String,
        password: String,
        apiKey: String,
        apiSecret: String,
    ) {
        val login: ScrobbleLogin =
            withContext(Dispatchers.IO) { api.login(service, user, password, apiKey, apiSecret) }
        store(service, login)
        flush()
    }

    val hasBrowserLogin: Boolean
        get() = api.hasAppKey

    suspend fun requestToken(): String = withContext(Dispatchers.IO) { api.requestToken() }

    fun authUrl(token: String): String = api.authUrl(token)

    suspend fun loginWithToken(token: String) {
        val login: ScrobbleLogin = withContext(Dispatchers.IO) { api.session(token) }
        store(ScrobbleService.LASTFM, login)
        flush()
    }

    @Synchronized
    fun logout(service: ScrobbleService) {
        __data.remove(service.name)
        write()
    }

    fun nowPlaying(track: ScrobbleTrack) {
        for (service in ScrobbleService.entries) {
            __scope.launch {
                val credentials: ScrobbleCredentials = credentials(service) ?: return@launch
                try {
                    api.nowPlaying(service, credentials, track)
                } catch (e: IOException) {
                    L.d("${service.label} now playing didn't go through")
                } catch (e: ScrobbleRejectedException) {
                    L.d("${service.label} refused now playing")
                }
            }
        }
    }

    fun scrobble(track: ScrobbleTrack) {
        __scope.launch {
            queue(track)
            sendAll()
        }
    }

    /** Retry whatever couldn't be sent before, like while offline. */
    fun flush() {
        __scope.launch { sendAll() }
    }

    private suspend fun sendAll() {
        __sending.withLock {
            for (service in ScrobbleService.entries) send(service)
        }
    }

    private fun send(service: ScrobbleService) {
        while (true) {
            val credentials: ScrobbleCredentials = credentials(service) ?: return
            val batch: List<ScrobbleTrack> = pending(service)
            if (batch.isEmpty()) return
            try {
                api.submit(service, credentials, batch)
            } catch (e: ScrobbleAuthException) {
                expire(service)
                return
            } catch (e: IOException) {
                return
            } catch (e: ScrobbleRejectedException) {
                L.w("${service.label} refused ${batch.size} scrobbles")
            }
            drop(service, batch.size)
        }
    }

    @Synchronized
    private fun store(service: ScrobbleService, login: ScrobbleLogin) {
        // Whatever is still waiting stays
        val account: JSONObject = account(service) ?: JSONObject()
        account
            .put("user", login.user)
            .put("session", login.credentials.session)
            .put("key", login.credentials.apiKey)
            .put("secret", login.credentials.apiSecret)
            .put("expired", false)
        __data.put(service.name, account)
        write()
    }

    @Synchronized
    private fun credentials(service: ScrobbleService): ScrobbleCredentials? {
        val account: JSONObject = account(service) ?: return null
        if (account.optBoolean("expired")) return null
        return ScrobbleCredentials(
            account.optString("session"),
            account.optString("key"),
            account.optString("secret"),
        )
    }

    @Synchronized
    private fun queue(track: ScrobbleTrack) {
        for (service in ScrobbleService.entries) {
            val account: JSONObject = account(service) ?: continue
            val queue: JSONArray = account.optJSONArray("queue") ?: JSONArray()
            queue.put(
                JSONObject()
                    .put("artist", track.artist)
                    .put("title", track.title)
                    .put("album", track.album ?: "")
                    .put("duration", track.durationSec)
                    .put("started", track.startedAt),
            )
            while (queue.length() > MAX_QUEUE) queue.remove(0)
            account.put("queue", queue)
        }
        write()
    }

    @Synchronized
    private fun pending(service: ScrobbleService): List<ScrobbleTrack> {
        val queue: JSONArray = account(service)?.optJSONArray("queue") ?: return emptyList()
        return (0 until minOf(queue.length(), BATCH)).map {
            val entry: JSONObject = queue.getJSONObject(it)
            ScrobbleTrack(
                entry.getString("artist"),
                entry.getString("title"),
                entry.optString("album").ifEmpty { null },
                entry.getLong("duration"),
                entry.getLong("started"),
            )
        }
    }

    @Synchronized
    private fun drop(service: ScrobbleService, count: Int) {
        val queue: JSONArray = account(service)?.optJSONArray("queue") ?: return
        repeat(minOf(count, queue.length())) { queue.remove(0) }
        write()
    }

    @Synchronized
    private fun expire(service: ScrobbleService) {
        account(service)?.put("expired", true)
        write()
    }

    private fun account(service: ScrobbleService): JSONObject? = __data.optJSONObject(service.name)

    private fun read(): JSONObject =
        try {
            JSONObject(String(__file.readFully()))
        } catch (e: IOException) {
            JSONObject()
        } catch (e: JSONException) {
            JSONObject()
        }

    private fun write() {
        try {
            val stream = __file.startWrite()
            try {
                stream.write(__data.toString().toByteArray())
                __file.finishWrite(stream)
            } catch (e: IOException) {
                __file.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            L.e("Couldn't save the scrobble queue")
        }
    }

    private companion object {
        const val BATCH = 50
        const val MAX_QUEUE = 500
    }
}
