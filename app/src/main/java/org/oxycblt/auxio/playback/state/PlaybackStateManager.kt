/*
 * Copyright (c) 2023 Auxio Project
 * PlaybackStateManager.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.state

import java.util.Collections
import javax.inject.Inject
import org.oxycblt.auxio.BuildConfig
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.playback.PlaybackSettings
import org.oxycblt.auxio.playback.QueuedAction
import org.oxycblt.auxio.playback.state.PlaybackStateManager.Listener
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song
import timber.log.Timber as L

/**
 * Core playback state controller class.
 *
 * Whereas other apps centralize the playback state around the MediaSession, Auxio does not, as
 * MediaSession is poorly designed. This class instead ful-fills this role.
 *
 * This should ***NOT*** be used outside of the playback module.
 * - If you want to use the playback state in the UI, use PlaybackViewModel as it can withstand
 *   volatile UIs.
 * - If you want to use the playback state with the ExoPlayer instance or system-side things, use
 *   PlaybackService.
 *
 * Internal consumers should usually use [Listener], however the component that manages the player
 * itself should instead use [PlaybackStateHolder].
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
interface PlaybackStateManager {
    /** The current [Progression] of the audio player */
    val progression: Progression

    /** The current [RepeatMode]. */
    val repeatMode: RepeatMode

    /** The current [MusicParent] being played from */
    val parent: MusicParent?

    /** The current [Song] being played. Null if nothing is playing. */
    val currentSong: Song?

    /** The current queue of [Song]s. */
    val queue: List<Song>

    /** The index of the currently playing [Song] in the queue. */
    val index: Int

    /** Whether the queue is shuffled or not. */
    val isShuffled: Boolean

    /** For each queue position, whether it was added by hand (play next / add to queue). */
    val addedMarks: List<Boolean>

    /** Songs added by hand that are still coming up. */
    val queuedSongs: List<Song>

    /** The gap in the queue (0..size) where playback stops, -1 when there is none. */
    val stopMarker: Int

    /** Put the stop marker in the gap before [gap], or remove it with -1. */
    fun setStopMarker(gap: Int)

    /** The player paused because of the stop marker, so it's done. */
    fun stopMarkerReached()

    /** The audio session ID of the internal player. Null if no internal player exists. */
    val currentAudioSessionId: Int?

    /** Called right before a new playback replaces the current queue. */
    var beforePlay: ((PlaybackCommand) -> Unit)?

    /**
     * Add a [Listener] to this instance. This can be used to receive changes in the playback state.
     * Will immediately invoke [Listener] methods to initialize the instance with the current state.
     *
     * @param listener The [Listener] to add.
     * @see Listener
     */
    fun addListener(listener: Listener)

    /**
     * Remove a [Listener] from this instance, preventing it from receiving any further updates.
     *
     * @param listener The [Listener] to remove. Does nothing if the [Listener] was never added in
     *   the first place.
     * @see Listener
     */
    fun removeListener(listener: Listener)

    /**
     * Register an [PlaybackStateHolder] for this instance. This instance will handle translating
     * the current playback state into audio playback. There can be only one [PlaybackStateHolder]
     * at a time. Will invoke [PlaybackStateHolder] methods to initialize the instance with the
     * current state.
     *
     * @param stateHolder The [PlaybackStateHolder] to register. Will do nothing if already
     *   registered.
     */
    fun registerStateHolder(stateHolder: PlaybackStateHolder)

    /**
     * Unregister the [PlaybackStateHolder] from this instance, prevent it from receiving any
     * further commands.
     *
     * @param stateHolder The [PlaybackStateHolder] to unregister. Must be the current
     *   [PlaybackStateHolder]. Does nothing if invoked by another [PlaybackStateHolder]
     *   implementation.
     */
    fun unregisterStateHolder(stateHolder: PlaybackStateHolder)

    /**
     * Start new playback.
     *
     * @param command The parameters to start playback with.
     */
    fun play(command: PlaybackCommand, keepQueued: Boolean? = null)

    /**
     * Go to the next [Song] in the queue. Will go to the first [Song] in the queue if there is no
     * [Song] ahead to skip to.
     */
    fun next()

    /**
     * Go to the previous [Song] in the queue. Will rewind if there are no previous [Song]s to skip
     * to, or if configured to do so.
     */
    fun prev()

    /**
     * Play a [Song] at the given position in the queue.
     *
     * @param index The position of the [Song] in the queue to start playing.
     */
    fun goto(index: Int)

    /**
     * Add [Song]s to the top of the queue.
     *
     * @param songs The [Song]s to add.
     */
    fun playNext(songs: List<Song>)

    /**
     * Add a [Song] to the top of the queue.
     *
     * @param song The [Song] to add.
     */
    fun playNext(song: Song) = playNext(listOf(song))

    /**
     * Add [Song]s to the end of the queue.
     *
     * @param songs The [Song]s to add.
     */
    fun addToQueue(songs: List<Song>)

    /**
     * Add a [Song] to the end of the queue.
     *
     * @param song The [Song] to add.
     */
    fun addToQueue(song: Song) = addToQueue(listOf(song))

    /**
     * Scatter [Song]s at random between the hand-added songs that are still coming up.
     *
     * @param songs The [Song]s to add.
     */
    fun mixIntoQueue(songs: List<Song>)

    /**
     * Move a [Song] in the queue.
     *
     * @param src The position of the [Song] to move in the queue.
     * @param dst The destination position in the queue.
     */
    fun moveQueueItem(src: Int, dst: Int)

    /** Put some queue items together in their order, with [above] of the others before them. */
    fun gatherQueueItems(positions: Set<Int>, above: Int)

    /**
     * Shuffle some queue items among themselves, leaving the rest and the playing song alone.
     *
     * @param positions The queue positions to shuffle.
     */
    fun shuffleQueueItems(positions: Set<Int>)

    /**
     * Remove a [Song] from the queue.
     *
     * @param at The position of the [Song] to remove in the queue.
     */
    fun removeQueueItem(at: Int)

    /** Remove several queue items. Returns what's needed to undo it, null if it can't be. */
    fun removeQueueItems(positions: Set<Int>): Removal?

    /** Undo [removeQueueItems]. Does nothing if the queue was edited since. */
    fun restoreQueueItems(removal: Removal)

    class Removal(
        val spots: List<Int>,
        val songs: List<Song>,
        val added: List<Boolean>,
        val stopMarker: Int,
        // Where the playing song is in these, -1 if it stayed
        val playing: Int,
        val positionMs: Long,
        val wasPlaying: Boolean,
        // The queue right after
        val left: List<Song>,
    )

    /**
     * (Re)shuffle or (Re)order this instance.
     *
     * @param shuffled Whether to shuffle the queue or not.
     */
    fun shuffled(shuffled: Boolean)

    /**
     * Acknowledges that an event has happened that modified the state held by the current
     * [PlaybackStateHolder].
     *
     * @param stateHolder The [PlaybackStateHolder] to synchronize with. Must be the current
     *   [PlaybackStateHolder]. Does nothing if invoked by another [PlaybackStateHolder]
     *   implementation.
     *     @param ack The [StateAck] to acknowledge.
     */
    fun ack(stateHolder: PlaybackStateHolder, ack: StateAck)

    /**
     * Start a [DeferredPlayback] for the current [PlaybackStateHolder] to handle eventually.
     *
     * @param action The [DeferredPlayback] to perform.
     */
    fun playDeferred(action: DeferredPlayback)

    /**
     * Request that the pending [DeferredPlayback] (if any) be passed to the given
     * [PlaybackStateHolder].
     *
     * @param stateHolder The [PlaybackStateHolder] to synchronize with. Must be the current
     *   [PlaybackStateHolder]. Does nothing if invoked by another [PlaybackStateHolder]
     *   implementation.
     */
    fun requestAction(stateHolder: PlaybackStateHolder)

    /**
     * Update whether playback is ongoing or not.
     *
     * @param isPlaying Whether playback is ongoing or not.
     */
    fun playing(isPlaying: Boolean, fade: Boolean = true)

    /**
     * Update the current [RepeatMode].
     *
     * @param repeatMode The new [RepeatMode].
     */
    fun repeatMode(repeatMode: RepeatMode)

    /**
     * Seek to the given position in the currently playing [Song].
     *
     * @param positionMs The position to seek to, in milliseconds.
     */
    fun seekTo(positionMs: Long)

    fun endSession()

    /**
     * Converts the current state of this instance into a [SavedState].
     *
     * @return An immutable [SavedState] that is analogous to the current state, or null if nothing
     *   is currently playing.
     */
    fun toSavedState(): SavedState?

    /**
     * Restores this instance from the given [SavedState].
     *
     * @param savedState The [SavedState] to restore from.
     * @param destructive Whether to disregard the prior playback state and overwrite it with this
     *   [SavedState].
     */
    fun applySavedState(savedState: SavedState, destructive: Boolean)

    /**
     * The interface for receiving updates from [PlaybackStateManager]. Add the listener to
     * [PlaybackStateManager] using [addListener], remove them on destruction with [removeListener].
     */
    interface Listener {
        /**
         * Called when the position of the currently playing item has changed, changing the current
         * [Song], but no other queue attribute has changed.
         *
         * @param index The new index of the currently playing [Song].
         */
        fun onIndexMoved(index: Int) {}

        /**
         * Called when the queue changed in a manner outlined by the given [DeferredPlayback].
         *
         * @param queue The songs of the new queue.
         * @param index The new index of the currently playing [Song].
         * @param change The [QueueChange] that occurred.
         */
        fun onQueueChanged(queue: List<Song>, index: Int, change: QueueChange) {}

        /**
         * Called when the queue has changed in a non-trivial manner (such as re-shuffling), but the
         * currently playing [Song] has not.
         *
         * @param queue The songs of the new queue.
         * @param index The new index of the currently playing [Song].
         * @param isShuffled Whether the queue is shuffled or not.
         */
        fun onQueueReordered(queue: List<Song>, index: Int, isShuffled: Boolean) {}

        /**
         * Called when a new playback configuration was created.
         *
         * @param parent The [MusicParent] item currently being played from.
         * @param queue The queue of [Song]s to play from.
         * @param index The index of the currently playing [Song].
         * @param isShuffled Whether the queue is shuffled or not.
         */
        fun onNewPlayback(
            parent: MusicParent?,
            queue: List<Song>,
            index: Int,
            isShuffled: Boolean,
        ) {}

        /**
         * Called when the state of the audio player changes.
         *
         * @param progression The new state of the audio player.
         */
        fun onProgressionChanged(progression: Progression) {}

        /**
         * Called when the [RepeatMode] changes.
         *
         * @param repeatMode The new [RepeatMode].
         */
        fun onRepeatModeChanged(repeatMode: RepeatMode) {}

        fun onSessionEnded() {}

        /** Called when the stop marker moved, was added or went away. */
        fun onStopMarkerChanged(gap: Int) {}
    }

    /**
     * A condensed representation of the playback state that can be persisted.
     *
     * @param parent The [MusicParent] item currently being played from.
     * @param positionMs The current position in the currently played song, in ms
     * @param repeatMode The current [RepeatMode].
     * @param added Which queue positions were added by hand.
     * @param stopMarker The gap where playback stops, -1 for none.
     */
    data class SavedState(
        val positionMs: Long,
        val repeatMode: RepeatMode,
        val parent: MusicParent?,
        val heap: List<Song?>,
        val shuffledMapping: List<Int>,
        val index: Int,
        val songUid: Music.UID,
        val added: List<Boolean> = listOf(),
        val stopMarker: Int = -1,
    )
}

class PlaybackStateManagerImpl @Inject constructor(private val playbackSettings: PlaybackSettings) :
    PlaybackStateManager {
    private data class StateMirror(
        val progression: Progression,
        val repeatMode: RepeatMode,
        val parent: MusicParent?,
        val queue: List<Song>,
        val index: Int,
        val isShuffled: Boolean,
        val rawQueue: RawQueue,
    )

    private val listeners = mutableListOf<Listener>()

    @Volatile
    private var stateMirror =
        StateMirror(
            progression = Progression.nil(),
            repeatMode = RepeatMode.NONE,
            parent = null,
            queue = emptyList(),
            index = -1,
            isShuffled = false,
            rawQueue = RawQueue.nil(),
        )
    private var marks = mutableListOf<Boolean>()
    private var stopGap = -1
    // Marks and stop gap of a saved state, for the new playback it's about to start
    private var __savedMarks: Pair<List<Boolean>, Int>? = null
    @Volatile private var stateHolder: PlaybackStateHolder? = null
    @Volatile private var pendingDeferredPlayback: DeferredPlayback? = null
    @Volatile private var isInitialized = false

    override val progression
        get() = stateMirror.progression

    override val repeatMode
        get() = stateMirror.repeatMode

    override val parent
        get() = stateMirror.parent

    override val currentSong
        get() = stateMirror.queue.getOrNull(stateMirror.index)

    override val queue
        get() = stateMirror.queue

    override val index
        get() = stateMirror.index

    override val isShuffled
        get() = stateMirror.isShuffled

    override val addedMarks: List<Boolean>
        get() = List(stateMirror.queue.size) { marks.getOrElse(it) { false } }

    override val queuedSongs: List<Song>
        get() =
            stateMirror.queue.filterIndexed { i, _ ->
                i > stateMirror.index && marks.getOrElse(i) { false }
            }

    override val stopMarker: Int
        get() = stopGap

    override var beforePlay: ((PlaybackCommand) -> Unit)? = null

    override val currentAudioSessionId: Int?
        get() = stateHolder?.audioSessionId

    @Synchronized
    override fun addListener(listener: Listener) {
        L.d("Adding $listener to listeners")
        listeners.add(listener)

        if (isInitialized) {
            L.d("Sending initial state to $listener")
            listener.onNewPlayback(
                stateMirror.parent,
                stateMirror.queue,
                stateMirror.index,
                stateMirror.isShuffled,
            )
            listener.onProgressionChanged(stateMirror.progression)
            listener.onRepeatModeChanged(stateMirror.repeatMode)
        }
    }

    @Synchronized
    override fun removeListener(listener: Listener) {
        L.d("Removing $listener from listeners")
        if (!listeners.remove(listener)) {
            L.w("Listener $listener was not added prior, cannot remove")
        }
    }

    @Synchronized
    override fun registerStateHolder(stateHolder: PlaybackStateHolder) {
        if (this.stateHolder != null) {
            L.w("Internal player is already registered")
            return
        }

        this.stateHolder = stateHolder
        if (isInitialized && currentSong != null) {
            stateHolder.applySavedState(
                stateMirror.parent,
                stateMirror.rawQueue,
                stateMirror.progression.calculateElapsedPositionMs(),
                stateMirror.repeatMode,
                null,
            )
            // The new one starts with its gate open
            syncStopGate()
        }
        // Cleared, or the next service would do it all over again
        if (pendingDeferredPlayback?.let(stateHolder::handleDeferred) == true)
            pendingDeferredPlayback = null
    }

    @Synchronized
    override fun unregisterStateHolder(stateHolder: PlaybackStateHolder) {
        if (this.stateHolder !== stateHolder) {
            L.w("Given internal player did not match current internal player")
            return
        }

        L.d("Unregistering internal player $stateHolder")

        this.stateHolder = null
    }

    // --- PLAYING FUNCTIONS ---

    @Synchronized
    override fun play(command: PlaybackCommand, keepQueued: Boolean?) {
        val stateHolder = stateHolder ?: return
        L.d("Playing $command")
        // Nobody to ask from Android Auto and the like, only an explicit Keep carries over there
        val keep: Boolean = keepQueued ?: (playbackSettings.queuedAction == QueuedAction.KEEP)
        val queued: List<Song> = if (keep) queuedSongs else listOf()
        beforePlay?.invoke(command)
        // Played something, so we are initialized now
        isInitialized = true
        stateHolder.newPlayback(command)
        if (queued.isNotEmpty()) playNext(queued)
    }

    // --- QUEUE FUNCTIONS ---

    @Synchronized
    override fun next() {
        val stateHolder = stateHolder ?: return
        L.d("Going to next song")
        stateHolder.next()
    }

    @Synchronized
    override fun prev() {
        val stateHolder = stateHolder ?: return
        L.d("Going to previous song")
        stateHolder.prev()
    }

    @Synchronized
    override fun goto(index: Int) {
        val stateHolder = stateHolder ?: return
        L.d("Going to index $index")
        stateHolder.goto(index)
    }

    @Synchronized
    override fun playNext(songs: List<Song>) {
        if (currentSong == null) {
            L.d("Nothing playing, short-circuiting to new playback")
            play(QueueCommand(songs))
        } else {
            val stateHolder = stateHolder ?: return
            L.d("Adding ${songs.size} songs to start of queue")
            stateHolder.playNext(songs, StateAck.PlayNext(stateMirror.index + 1, songs.size))
        }
    }

    // Goes after the songs that were added by hand, or right next if there are none
    @Synchronized
    override fun addToQueue(songs: List<Song>) {
        if (currentSong == null) {
            L.d("Nothing playing, short-circuiting to new playback")
            play(QueueCommand(songs))
        } else {
            val stateHolder = stateHolder ?: return
            val current = stateMirror.index
            val lastAdded = marks.lastIndexOf(true)
            val at = if (lastAdded > current) lastAdded + 1 else current + 1
            L.d("Adding ${songs.size} songs to queue at $at")
            stateHolder.playNext(songs, StateAck.PlayNext(at, songs.size))
        }
    }

    @Synchronized
    override fun mixIntoQueue(songs: List<Song>) {
        if (currentSong == null) {
            L.d("Nothing playing, short-circuiting to new playback")
            play(QueueCommand(songs.shuffled()))
            return
        }
        val stateHolder = stateHolder ?: return
        var at: Int = stateMirror.index + 1
        val waiting: Int = (marks.lastIndexOf(true) + 1 - at).coerceAtLeast(0)
        val mixed: List<Song> = songs.shuffled()
        // true is a spot for one of the new songs
        val spots: List<Boolean> = (List(waiting) { false } + List(mixed.size) { true }).shuffled()
        var taken = 0
        var run = 0
        L.d("Mixing ${songs.size} songs in with $waiting queued ones")
        // The extra false flushes the last run
        for (isNew in spots + false) {
            if (isNew) {
                run++
                continue
            }
            if (run > 0) {
                val batch: List<Song> = mixed.subList(taken, taken + run)
                stateHolder.playNext(batch, StateAck.PlayNext(at, run))
                taken += run
                at += run
                run = 0
            }
            at++
        }
    }

    @Synchronized
    override fun setStopMarker(gap: Int) {
        val next = if (gap < 0) -1 else gap.coerceIn(0, stateMirror.queue.size)
        if (next == stopGap) return
        stopGap = next
        syncStopGate()
        listeners.forEach { it.onStopMarkerChanged(stopGap) }
    }

    private fun syncStopGate() {
        val size = stateMirror.queue.size
        // A line at or behind the playing song stops it once it ends
        val gate = size > 0 && stopGap in 0..size && stateMirror.index >= stopGap - 1
        stateHolder?.stopGate(gate)
    }

    private fun fitMarks() {
        val size = stateMirror.queue.size
        while (marks.size < size) marks.add(false)
        while (marks.size > size) marks.removeAt(marks.lastIndex)
    }

    private fun resetMarks() {
        val saved: Pair<List<Boolean>, Int>? = __savedMarks
        __savedMarks = null
        marks = MutableList(stateMirror.queue.size) { saved?.first?.getOrNull(it) ?: false }
        moveStopGap(saved?.second?.coerceAtMost(stateMirror.queue.size) ?: -1)
        syncStopGate()
    }

    private fun fitMarksAfterInsert(at: Int, size: Int, added: Boolean) {
        val pos = at.coerceIn(0, marks.size)
        repeat(size) { marks.add(pos, added) }
        fitMarks()
        if (stopGap >= 0 && at < stopGap) moveStopGap(stopGap + size)
        syncStopGate()
    }

    private fun fitMarksAfterMove(from: Int, to: Int) {
        if (from in marks.indices) {
            val flag = marks.removeAt(from)
            marks.add(to.coerceIn(0, marks.size), flag)
        }
        fitMarks()
        if (stopGap >= 0) {
            var gap = stopGap
            if (from < gap) gap--
            if (to < gap) gap++
            moveStopGap(gap)
        }
        syncStopGate()
    }

    private fun fitMarksAfterRemove(index: Int) {
        if (index in marks.indices) marks.removeAt(index)
        fitMarks()
        if (stopGap >= 0 && index < stopGap) moveStopGap(stopGap - 1)
        syncStopGate()
    }

    override fun stopMarkerReached() {
        moveStopGap(-1)
        syncStopGate()
    }

    private fun moveStopGap(newGap: Int) {
        if (newGap == stopGap) return
        stopGap = newGap
        listeners.forEach { it.onStopMarkerChanged(stopGap) }
    }

    private class QueueCommand(override val queue: List<Song>) : PlaybackCommand {
        override val song: Song? = null
        override val parent: MusicParent? = null
        override val shuffled = false
    }

    @Synchronized
    override fun moveQueueItem(src: Int, dst: Int) {
        val stateHolder = stateHolder ?: return
        L.d("Moving item $src to position $dst")
        stateHolder.move(src, dst, StateAck.Move(src, dst))
    }

    @Synchronized
    override fun gatherQueueItems(positions: Set<Int>, above: Int) {
        val stateHolder = stateHolder ?: return
        val size: Int = stateMirror.queue.size
        val picked: List<Int> = positions.filter { it in 0 until size }.sorted()
        if (picked.isEmpty()) return
        val others: List<Int> = (0 until size).filter { it !in positions }
        val to: Int = above.coerceIn(0, others.size)
        val order: List<Int> = others.take(to) + picked + others.drop(to)

        // The player can only trade places safely, so get there one swap at a time
        val now: MutableList<Int> = MutableList(size) { it }
        val spot = IntArray(size) { it }
        val pairs = mutableListOf<Pair<Int, Int>>()
        for (i in 0 until size) {
            val want: Int = order[i]
            val j: Int = spot[want]
            if (i == j) continue
            pairs.add(i to j)
            spot[now[i]] = j
            spot[want] = i
            Collections.swap(now, i, j)
        }
        if (pairs.isEmpty()) return

        // The stop line stays between the same unmoved songs
        var gap: Int = stopGap
        if (gap >= 0) {
            gap -= picked.count { it < stopGap }
            if (to < gap) gap += picked.size
        }
        L.d("Gathering ${picked.size} queue items")
        stateHolder.swap(StateAck.Swap(pairs))
        moveStopGap(gap)
        syncStopGate()
    }

    @Synchronized
    override fun shuffleQueueItems(positions: Set<Int>) {
        val stateHolder = stateHolder ?: return
        val spots: List<Int> =
            positions.filter { it != stateMirror.index && it in stateMirror.queue.indices }.sorted()
        if (spots.size < 2) return
        var pairs: List<Pair<Int, Int>> = listOf()
        // Fisher-Yates, redone if it happens to change nothing
        while (pairs.isEmpty()) {
            pairs =
                (spots.lastIndex downTo 1).mapNotNull { i ->
                    val j: Int = (0..i).random()
                    if (j == i) null else spots[i] to spots[j]
                }
        }
        L.d("Shuffling ${spots.size} queue items")
        stateHolder.swap(StateAck.Swap(pairs))
    }

    @Synchronized
    override fun removeQueueItem(at: Int) {
        val stateHolder = stateHolder ?: return
        L.d("Removing item at $at")
        stateHolder.remove(at, StateAck.Remove(at))
    }

    @Synchronized
    override fun removeQueueItems(positions: Set<Int>): PlaybackStateManager.Removal? {
        if (stateHolder == null) return null
        val spots: List<Int> = positions.filter { it in stateMirror.queue.indices }.sorted()
        if (spots.isEmpty()) return null
        fitMarks()
        val songs: List<Song> = spots.map { stateMirror.queue[it] }
        val added: List<Boolean> = spots.map { marks[it] }
        val gap: Int = stopGap
        val playing: Int = spots.indexOf(stateMirror.index)
        val positionMs: Long = progression.calculateElapsedPositionMs()
        val wasPlaying: Boolean = progression.isPlaying
        spots.asReversed().forEach(::removeQueueItem)
        // Nothing left to put them back into
        if (stateMirror.queue.isEmpty()) return null
        return PlaybackStateManager.Removal(
            spots,
            songs,
            added,
            gap,
            playing,
            positionMs,
            wasPlaying,
            stateMirror.queue,
        )
    }

    @Synchronized
    override fun restoreQueueItems(removal: PlaybackStateManager.Removal) {
        val stateHolder = stateHolder ?: return
        if (stateMirror.queue !== removal.left) return
        L.d("Putting ${removal.songs.size} songs back")
        // Lowest first, so every spot is right by the time it's used
        for (i in removal.spots.indices) {
            val ack = StateAck.PlayNext(removal.spots[i], 1, removal.added[i])
            stateHolder.playNext(listOf(removal.songs[i]), ack)
        }
        if (removal.playing >= 0) {
            goto(removal.spots[removal.playing])
            seekTo(removal.positionMs)
            playing(removal.wasPlaying)
        }
        setStopMarker(removal.stopMarker)
    }

    @Synchronized
    override fun shuffled(shuffled: Boolean) {
        val stateHolder = stateHolder ?: return
        L.d("Reordering queue [shuffled=$shuffled]")
        stateHolder.shuffled(shuffled)
    }

    // --- INTERNAL PLAYER FUNCTIONS ---

    @Synchronized
    override fun playDeferred(action: DeferredPlayback) {
        val stateHolder = stateHolder
        if (stateHolder == null || !stateHolder.handleDeferred(action)) {
            L.d("Internal player not present or did not consume action, waiting")
            pendingDeferredPlayback = action
        }
    }

    @Synchronized
    override fun requestAction(stateHolder: PlaybackStateHolder) {
        if (BuildConfig.DEBUG && this.stateHolder !== stateHolder) {
            L.w("Given internal player did not match current internal player")
            return
        }

        if (pendingDeferredPlayback?.let(stateHolder::handleDeferred) == true) {
            L.d("Pending action consumed")
            pendingDeferredPlayback = null
        }
    }

    @Synchronized
    override fun playing(isPlaying: Boolean, fade: Boolean) {
        val stateHolder = stateHolder ?: return
        L.d("Updating playing state to $isPlaying")
        stateHolder.playing(isPlaying, fade)
    }

    @Synchronized
    override fun repeatMode(repeatMode: RepeatMode) {
        val stateHolder = stateHolder ?: return
        L.d("Updating repeat mode to $repeatMode")
        stateHolder.repeatMode(repeatMode)
    }

    @Synchronized
    override fun seekTo(positionMs: Long) {
        val stateHolder = stateHolder ?: return
        L.d("Seeking to ${positionMs}ms")
        stateHolder.seekTo(positionMs)
    }

    @Synchronized
    override fun endSession() {
        val stateHolder = stateHolder ?: return
        L.d("Ending session")
        stateHolder.endSession()
    }

    @Synchronized
    override fun ack(stateHolder: PlaybackStateHolder, ack: StateAck) {
        if (BuildConfig.DEBUG && this.stateHolder !== stateHolder) {
            L.w("Given internal player did not match current internal player")
            return
        }

        when (ack) {
            is StateAck.IndexMoved -> {
                val rawQueue = stateHolder.resolveQueue()
                val oldIndex = stateMirror.index
                stateMirror = stateMirror.copy(index = rawQueue.resolveIndex(), rawQueue = rawQueue)
                // Skipping onto a song past the stop marker disables it
                val newIndex = stateMirror.index
                val size = stateMirror.queue.size
                val wrapped = oldIndex == size - 1 && newIndex == 0 && size > 1
                if (
                    stopGap >= 0 &&
                        newIndex != oldIndex &&
                        (newIndex >= stopGap || (stopGap == size && wrapped))
                )
                    moveStopGap(-1)
                syncStopGate()
                listeners.forEach { it.onIndexMoved(stateMirror.index) }
            }
            is StateAck.PlayNext -> {
                val rawQueue = stateHolder.resolveQueue()
                // Undone removals can land above the playing song
                val newIndex = rawQueue.resolveIndex()
                val change =
                    QueueChange(
                        if (stateMirror.index != newIndex) QueueChange.Type.INDEX
                        else QueueChange.Type.MAPPING,
                        UpdateInstructions.Add(ack.at, ack.size),
                    )
                stateMirror =
                    stateMirror.copy(
                        queue = rawQueue.resolveSongs(),
                        index = newIndex,
                        rawQueue = rawQueue,
                    )
                fitMarksAfterInsert(ack.at, ack.size, ack.added)
                listeners.forEach {
                    it.onQueueChanged(stateMirror.queue, stateMirror.index, change)
                }
            }
            is StateAck.AddToQueue -> {
                val rawQueue = stateHolder.resolveQueue()
                val change =
                    QueueChange(QueueChange.Type.MAPPING, UpdateInstructions.Add(ack.at, ack.size))
                stateMirror = stateMirror.copy(queue = rawQueue.resolveSongs(), rawQueue = rawQueue)
                fitMarksAfterInsert(ack.at, ack.size, true)
                listeners.forEach {
                    it.onQueueChanged(stateMirror.queue, stateMirror.index, change)
                }
            }
            is StateAck.Swap -> {
                val rawQueue = stateHolder.resolveQueue()
                val newIndex = rawQueue.resolveIndex()
                val change =
                    QueueChange(
                        if (stateMirror.index != newIndex) QueueChange.Type.INDEX
                        else QueueChange.Type.MAPPING,
                        UpdateInstructions.Diff,
                    )
                stateMirror =
                    stateMirror.copy(
                        queue = rawQueue.resolveSongs(),
                        index = newIndex,
                        rawQueue = rawQueue,
                    )
                // The stop line stays where it is, only the added marks travel
                fitMarks()
                for ((a, b) in ack.pairs) Collections.swap(marks, a, b)
                listeners.forEach {
                    it.onQueueChanged(stateMirror.queue, stateMirror.index, change)
                }
            }
            is StateAck.Move -> {
                val rawQueue = stateHolder.resolveQueue()
                val newIndex = rawQueue.resolveIndex()
                val change =
                    QueueChange(
                        if (stateMirror.index != newIndex) QueueChange.Type.INDEX
                        else QueueChange.Type.MAPPING,
                        UpdateInstructions.Move(ack.from, ack.to),
                    )

                stateMirror =
                    stateMirror.copy(
                        queue = rawQueue.resolveSongs(),
                        index = newIndex,
                        rawQueue = rawQueue,
                    )
                fitMarksAfterMove(ack.from, ack.to)

                listeners.forEach {
                    it.onQueueChanged(stateMirror.queue, stateMirror.index, change)
                }
            }
            is StateAck.Remove -> {
                val rawQueue = stateHolder.resolveQueue()
                val newIndex = rawQueue.resolveIndex()
                val change =
                    QueueChange(
                        when {
                            ack.index == stateMirror.index -> QueueChange.Type.SONG
                            stateMirror.index != newIndex -> QueueChange.Type.INDEX
                            else -> QueueChange.Type.MAPPING
                        },
                        UpdateInstructions.Remove(ack.index, 1),
                    )

                stateMirror =
                    stateMirror.copy(
                        queue = rawQueue.resolveSongs(),
                        index = newIndex,
                        rawQueue = rawQueue,
                    )
                fitMarksAfterRemove(ack.index)

                listeners.forEach {
                    it.onQueueChanged(stateMirror.queue, stateMirror.index, change)
                }
            }
            is StateAck.QueueReordered -> {
                val rawQueue = stateHolder.resolveQueue()
                stateMirror =
                    stateMirror.copy(
                        queue = rawQueue.resolveSongs(),
                        index = rawQueue.resolveIndex(),
                        isShuffled = rawQueue.isShuffled,
                        rawQueue = rawQueue,
                    )
                resetMarks()
                listeners.forEach {
                    it.onQueueReordered(
                        stateMirror.queue,
                        stateMirror.index,
                        stateMirror.isShuffled,
                    )
                }
            }
            is StateAck.NewPlayback -> {
                val rawQueue = stateHolder.resolveQueue()
                stateMirror =
                    stateMirror.copy(
                        parent = stateHolder.parent,
                        queue = rawQueue.resolveSongs(),
                        index = rawQueue.resolveIndex(),
                        isShuffled = rawQueue.isShuffled,
                        rawQueue = rawQueue,
                    )
                resetMarks()
                listeners.forEach {
                    it.onNewPlayback(
                        stateMirror.parent,
                        stateMirror.queue,
                        stateMirror.index,
                        stateMirror.isShuffled,
                    )
                }
            }
            is StateAck.ProgressionChanged -> {
                stateMirror = stateMirror.copy(progression = stateHolder.progression)
                listeners.forEach { it.onProgressionChanged(stateMirror.progression) }
            }
            is StateAck.RepeatModeChanged -> {
                val stopped: Boolean = stateMirror.repeatMode.stops
                stateMirror = stateMirror.copy(repeatMode = stateHolder.repeatMode)
                // Its marker leaves with the mode
                if (stopped && !stateMirror.repeatMode.stops) {
                    moveStopGap(-1)
                    syncStopGate()
                }
                listeners.forEach { it.onRepeatModeChanged(stateMirror.repeatMode) }
            }
            is StateAck.SessionEnded -> {
                listeners.forEach { it.onSessionEnded() }
            }
        }
        // Not on progress, so a marker dragged by hand stays until the song changes
        if (ack !is StateAck.ProgressionChanged && ack !is StateAck.SessionEnded) pinStopMarker()
    }

    // 1 and 1+ keep the marker right after whatever is playing
    private fun pinStopMarker() {
        if (!stateMirror.repeatMode.stops || stateMirror.queue.isEmpty()) return
        moveStopGap(stateMirror.index + 1)
        syncStopGate()
    }

    // --- PERSISTENCE FUNCTIONS ---

    @Synchronized
    override fun toSavedState(): PlaybackStateManager.SavedState? {
        val currentSong = currentSong ?: return null
        return PlaybackStateManager.SavedState(
            positionMs = stateMirror.progression.calculateElapsedPositionMs(),
            repeatMode = stateMirror.repeatMode,
            parent = stateMirror.parent,
            heap = stateMirror.rawQueue.heap,
            shuffledMapping = stateMirror.rawQueue.shuffledMapping,
            index = stateMirror.index,
            songUid = currentSong.uid,
            added = addedMarks,
            stopMarker = stopGap,
        )
    }

    @Synchronized
    override fun applySavedState(
        savedState: PlaybackStateManager.SavedState,
        destructive: Boolean,
    ) {
        if (isInitialized && !destructive) {
            L.w("Already initialized, cannot apply saved state")
            return
        }

        val stateHolder = stateHolder ?: return

        // The heap may not be the same if the song composition changed between state saves/reloads.
        // This also means that we must modify the shuffled mapping as well, in what it points to
        // and it's general composition.
        val heap = mutableListOf<Song>()
        val adjustments = mutableListOf<Int?>()
        var currentShift = 0
        for (song in savedState.heap) {
            if (song != null) {
                heap.add(song)
                adjustments.add(currentShift)
            } else {
                adjustments.add(null)
                currentShift -= 1
            }
        }

        L.d("Created adjustment mapping [max shift=$currentShift]")

        val shuffledMapping =
            savedState.shuffledMapping.mapNotNullTo(mutableListOf()) { index ->
                adjustments[index]?.let { index + it }
            }

        // Make sure we re-align the index to point to the previously playing song.
        fun pointingAtSong(index: Int): Boolean {
            val currentSong =
                if (shuffledMapping.isNotEmpty()) {
                    shuffledMapping.getOrNull(index)?.let { heap.getOrNull(it) }
                } else {
                    heap.getOrNull(index)
                }

            return currentSong?.uid == savedState.songUid
        }

        var index = savedState.index
        while (!pointingAtSong(index) && index > -1) {
            index--
        }

        L.d("Corrected index: ${savedState.index} -> $index")

        check(shuffledMapping.all { it in heap.indices }) {
            "Queue inconsistency detected: Shuffled mapping indices out of heap bounds"
        }

        if (index < 0) {
            stateHolder.reset(StateAck.NewPlayback)
            return
        }

        val rawQueue =
            RawQueue(
                heap = heap,
                shuffledMapping = shuffledMapping,
                heapIndex =
                    if (shuffledMapping.isNotEmpty()) {
                        shuffledMapping[index]
                    } else {
                        index
                    },
            )

        // Marks go by queue position, a missing song takes its own with it
        val missing: List<Boolean> =
            if (savedState.shuffledMapping.isEmpty()) adjustments.map { it == null }
            else savedState.shuffledMapping.map { adjustments[it] == null }
        val added: List<Boolean> =
            missing.indices.filter { !missing[it] }.map { savedState.added.getOrElse(it) { false } }
        val gap: Int =
            if (savedState.stopMarker < 0) -1
            else savedState.stopMarker - missing.take(savedState.stopMarker).count { it }
        __savedMarks = added to gap

        stateHolder.applySavedState(
            savedState.parent,
            rawQueue,
            savedState.positionMs,
            savedState.repeatMode,
            StateAck.NewPlayback,
        )
        // Same queue as before, so no new playback came for them
        if (__savedMarks != null) {
            resetMarks()
            pinStopMarker()
        }

        isInitialized = true
    }
}
