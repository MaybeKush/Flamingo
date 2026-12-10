/*
 * Copyright (c) 2026 Auxio Project
 * QueueSlotsManager.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.queue

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicRepository
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.playback.state.PlaybackCommand
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.auxio.playback.state.RepeatMode
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import timber.log.Timber as L

/**
 * Keeps several queues around. The active one is the live player state, the rest are stored as song
 * uids and rebuilt when switched to. Playing something takes over the active queue, more of them
 * only come from "New queue".
 */
@Singleton
class QueueSlotsManager
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val playbackManager: PlaybackStateManager,
    private val musicRepository: MusicRepository,
) {
    data class Info(val id: Long, val name: String, val isActive: Boolean)

    private data class Stored(
        val positionMs: Long,
        val repeat: Int,
        val parent: String?,
        val heap: List<String>,
        val mapping: List<Int>,
        val index: Int,
        val song: String,
        // Queue positions added by hand
        val added: Set<Int> = setOf(),
        val stopMarker: Int = -1,
    )

    private data class Slot(
        val id: Long,
        val name: String,
        val parentUid: String?,
        val stored: Stored?,
    )

    private var __slots: List<Slot> = listOf()
    private var __activeId = -1L
    private var __nextId = 1L
    private val __scope = CoroutineScope(Dispatchers.IO)
    private val __file = AtomicFile(File(context.filesDir, "queues.json"))
    private val __writing = Mutex()
    @Volatile private var __latest = ""
    private var __loading: Deferred<Triple<List<Slot>, Long, Long>?>? = null

    private val _infos = MutableStateFlow(listOf<Info>())
    val infos: StateFlow<List<Info>> = _infos

    fun attach() {
        playbackManager.beforePlay = ::onBeforePlay
        val loading = __scope.async { read() }
        __loading = loading
        __scope.launch {
            loading.await()
            withContext(Dispatchers.Main) { takeLoaded() }
        }
    }

    // Has to be in before anything gets changed, or the saved queues are written over
    private fun takeLoaded() {
        val loading = __loading ?: return
        __loading = null
        val loaded = runBlocking { loading.await() } ?: return
        __activeId = loaded.second
        // Only the active one can do without its songs, the player has them
        __slots = loaded.first.filter { it.stored != null || it.id == __activeId }
        __nextId = loaded.third
        publish()
    }

    // Playback restored from saved state has no slot yet
    fun refresh() {
        ensureActive()
        publish()
    }

    private fun onBeforePlay(command: PlaybackCommand) {
        ensureActive()
        val active: Slot = slot(__activeId) ?: return
        // Follows what's playing, unless it was renamed by hand
        val autoNamed: Boolean =
            active.name == nameFor(playbackManager.parent) ||
                active.name == context.getString(R.string.lbl_queue_selection)
        val taken: Slot =
            active.copy(
                name = if (autoNamed) nameFor(command.parent) else active.name,
                parentUid = command.parent?.uid?.toString(),
            )
        if (taken == active) return
        __slots = __slots.map { if (it.id == active.id) taken else it }
        publish()
    }

    // First queue ever seen (restored from last session), give it a slot before replacing it
    private fun ensureActive() {
        takeLoaded()
        if (slot(__activeId) != null || playbackManager.currentSong == null) return
        val parent: MusicParent? = playbackManager.parent
        val id: Long = __nextId++
        __slots = __slots + Slot(id, nameFor(parent), parent?.uid?.toString(), null)
        __activeId = id
    }

    fun switchTo(id: Long) {
        if (id == __activeId) return
        val stored: Stored = slot(id)?.stored ?: return
        val library = musicRepository.library ?: return
        val wasPlaying: Boolean = playbackManager.progression.isPlaying
        stashActive()
        playbackManager.applySavedState(toSaved(stored, library, musicRepository), true)
        if (wasPlaying) playbackManager.playing(true)
        __activeId = id
        publish()
    }

    /**
     * Makes a queue out of the songs without touching what's playing.
     *
     * @return The names of the old queues that had to go to make room.
     */
    fun addNewQueue(songs: List<org.oxycblt.musikr.Song>, name: String): List<String> {
        if (songs.isEmpty()) return listOf()
        ensureActive()
        val id: Long = __nextId++
        val stored =
            Stored(
                0L,
                RepeatMode.NONE.ordinal,
                null,
                songs.map { it.uid.toString() },
                listOf(),
                0,
                songs.first().uid.toString(),
            )
        __slots = __slots + Slot(id, name, null, stored)
        val dropped: List<String> = trim()
        publish()
        return dropped
    }

    fun addToQueueSlot(id: Long, songs: List<org.oxycblt.musikr.Song>) {
        if (songs.isEmpty()) return
        if (id == __activeId) {
            playbackManager.addToQueue(songs)
            return
        }
        val slot: Slot = slot(id) ?: return
        val stored: Stored = slot.stored ?: return
        val start: Int = stored.heap.size
        val mapping: List<Int> =
            if (stored.mapping.isEmpty()) stored.mapping
            else stored.mapping + List(songs.size) { start + it }
        val grown: Stored =
            stored.copy(heap = stored.heap + songs.map { it.uid.toString() }, mapping = mapping)
        __slots = __slots.map { if (it.id == id) it.copy(stored = grown) else it }
        publish()
    }

    fun rename(id: Long, name: String) {
        __slots = __slots.map { if (it.id == id) it.copy(name = name) else it }
        publish()
    }

    fun move(from: Int, to: Int) {
        val moved: MutableList<Slot> = __slots.toMutableList()
        if (from !in moved.indices || to !in moved.indices) return
        moved.add(to, moved.removeAt(from))
        __slots = moved
        publish()
    }

    fun remove(id: Long) {
        if (id == __activeId) {
            val other: Slot = __slots.firstOrNull { it.id != id && it.stored != null } ?: return
            switchTo(other.id)
        }
        __slots = __slots.filter { it.id != id }
        publish()
    }

    fun removeOthers() {
        __slots = __slots.filter { it.id == __activeId }
        publish()
    }

    private fun slot(id: Long): Slot? = __slots.firstOrNull { it.id == id }

    private fun stashActive() {
        val saved = playbackManager.toSavedState()
        if (saved == null) {
            // Nothing playing and nothing kept from before, it could never be opened again
            __slots = __slots.filter { it.id != __activeId || it.stored != null }
            return
        }
        val stored =
            Stored(
                saved.positionMs,
                saved.repeatMode.ordinal,
                saved.parent?.uid?.toString(),
                saved.heap.map { it?.uid?.toString() ?: "" },
                saved.shuffledMapping,
                saved.index,
                saved.songUid.toString(),
                saved.added.indices.filterTo(mutableSetOf()) { saved.added[it] },
                saved.stopMarker,
            )
        __slots = __slots.map { if (it.id == __activeId) it.copy(stored = stored) else it }
    }

    private fun trim(): List<String> {
        val dropped = mutableListOf<String>()
        while (__slots.size > MAX_QUEUES) {
            // Ids count up, the list itself can be in any order
            val oldest: Slot = __slots.filter { it.id != __activeId }.minBy { it.id }
            __slots = __slots.filter { it.id != oldest.id }
            dropped.add(oldest.name)
        }
        return dropped
    }

    private fun nameFor(parent: MusicParent?): String =
        parent?.name?.resolve(context) ?: context.getString(R.string.lbl_queue_all_songs)

    private fun publish() {
        _infos.value = __slots.map { Info(it.id, it.name, it.id == __activeId) }
        __latest = write()
        __scope.launch { __writing.withLock { save(__latest) } }
    }

    private fun save(json: String) {
        val stream =
            try {
                __file.startWrite()
            } catch (e: Exception) {
                L.e("Couldn't save queues: $e")
                return
            }
        try {
            stream.write(json.toByteArray())
            __file.finishWrite(stream)
        } catch (e: Exception) {
            L.e("Couldn't save queues: $e")
            __file.failWrite(stream)
        }
    }

    private fun toSaved(
        stored: Stored,
        library: org.oxycblt.musikr.Library,
        repository: MusicRepository,
    ): PlaybackStateManager.SavedState =
        PlaybackStateManager.SavedState(
            positionMs = stored.positionMs,
            repeatMode = RepeatMode.entries[stored.repeat.coerceIn(0, RepeatMode.entries.size - 1)],
            parent =
                stored.parent?.let(Music.UID::fromString)?.let {
                    repository.find(it) as? MusicParent
                },
            heap = stored.heap.map { Music.UID.fromString(it)?.let(library::findSong) },
            shuffledMapping = stored.mapping,
            index = stored.index,
            songUid = requireNotNull(Music.UID.fromString(stored.song)),
            added = List(stored.heap.size) { it in stored.added },
            stopMarker = stored.stopMarker,
        )

    private fun write(): String {
        val slots = JSONArray()
        for (slot in __slots) {
            val obj = JSONObject().put("id", slot.id).put("name", slot.name)
            obj.put("parent", slot.parentUid ?: JSONObject.NULL)
            slot.stored?.let {
                obj.put(
                    "state",
                    JSONObject()
                        .put("pos", it.positionMs)
                        .put("repeat", it.repeat)
                        .put("parent", it.parent ?: JSONObject.NULL)
                        .put("heap", JSONArray(it.heap))
                        .put("map", JSONArray(it.mapping))
                        .put("index", it.index)
                        .put("song", it.song)
                        .put("added", JSONArray(it.added))
                        .put("stop", it.stopMarker),
                )
            }
            slots.put(obj)
        }
        return JSONObject()
            .put("active", __activeId)
            .put("next", __nextId)
            .put("slots", slots)
            .toString()
    }

    private fun read(): Triple<List<Slot>, Long, Long>? {
        return try {
            val root = JSONObject(__file.readFully().decodeToString())
            val slots = mutableListOf<Slot>()
            val array = root.getJSONArray("slots")
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val state: Stored? =
                    obj.optJSONObject("state")?.let {
                        val heap = it.getJSONArray("heap")
                        val map = it.getJSONArray("map")
                        val added = it.optJSONArray("added") ?: JSONArray()
                        Stored(
                            it.getLong("pos"),
                            it.getInt("repeat"),
                            it.optString("parent").takeIf { p -> p.isNotEmpty() && p != "null" },
                            List(heap.length()) { n -> heap.getString(n) },
                            List(map.length()) { n -> map.getInt(n) },
                            it.getInt("index"),
                            it.getString("song"),
                            List(added.length()) { n -> added.getInt(n) }.toSet(),
                            it.optInt("stop", -1),
                        )
                    }
                slots.add(
                    Slot(
                        obj.getLong("id"),
                        obj.getString("name"),
                        obj.optString("parent").takeIf { p -> p.isNotEmpty() && p != "null" },
                        state,
                    ),
                )
            }
            Triple(slots, root.getLong("active"), root.getLong("next"))
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val MAX_QUEUES = 12
    }
}
