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
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
    private val __file: File = File(context.filesDir, "queues.json")

    private val _infos = MutableStateFlow(listOf<Info>())
    val infos: StateFlow<List<Info>> = _infos

    fun attach() {
        playbackManager.beforePlay = ::onBeforePlay
        __scope.launch {
            val loaded = read() ?: return@launch
            withContext(Dispatchers.Main) {
                // Anything created while loading wins
                if (__slots.isNotEmpty()) return@withContext
                __slots = loaded.first
                __activeId = loaded.second
                __nextId = loaded.third
                publish()
            }
        }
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

    // Makes a queue out of the songs without touching what's playing
    fun addNewQueue(songs: List<org.oxycblt.musikr.Song>) {
        if (songs.isEmpty()) return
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
        __slots = __slots + Slot(id, context.getString(R.string.lbl_queue_selection), null, stored)
        trim()
        publish()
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
        val saved = playbackManager.toSavedState() ?: return
        val stored =
            Stored(
                saved.positionMs,
                saved.repeatMode.ordinal,
                saved.parent?.uid?.toString(),
                saved.heap.map { it?.uid?.toString() ?: "" },
                saved.shuffledMapping,
                saved.index,
                saved.songUid.toString(),
            )
        __slots = __slots.map { if (it.id == __activeId) it.copy(stored = stored) else it }
    }

    private fun trim() {
        while (__slots.size > MAX_QUEUES) {
            val oldest: Slot = __slots.first { it.id != __activeId }
            __slots = __slots.filter { it.id != oldest.id }
        }
    }

    private fun nameFor(parent: MusicParent?): String =
        parent?.name?.resolve(context) ?: context.getString(R.string.lbl_queue_all_songs)

    private fun publish() {
        _infos.value = __slots.map { Info(it.id, it.name, it.id == __activeId) }
        val json: String = write()
        __scope.launch { runCatching { __file.writeText(json) } }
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
                        .put("song", it.song),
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
        if (!__file.exists()) return null
        return try {
            val root = JSONObject(__file.readText())
            val slots = mutableListOf<Slot>()
            val array = root.getJSONArray("slots")
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val state: Stored? =
                    obj.optJSONObject("state")?.let {
                        val heap = it.getJSONArray("heap")
                        val map = it.getJSONArray("map")
                        Stored(
                            it.getLong("pos"),
                            it.getInt("repeat"),
                            it.optString("parent").takeIf { p -> p.isNotEmpty() && p != "null" },
                            List(heap.length()) { n -> heap.getString(n) },
                            List(map.length()) { n -> map.getInt(n) },
                            it.getInt("index"),
                            it.getString("song"),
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
