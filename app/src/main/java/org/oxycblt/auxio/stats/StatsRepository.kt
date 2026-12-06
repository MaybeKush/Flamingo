/*
 * Copyright (c) 2026 Auxio Project
 * StatsRepository.kt is part of Auxio.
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
 
package org.oxycblt.auxio.stats

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.fs.Volume

/** Latest stats for code that can't be injected, like sort modes. */
object SortStats {
    @Volatile var snapshot: Map<String, SongStats> = emptyMap()
}

fun Song.statsKey(): String {
    val volumeKey =
        when (val volume = path.volume) {
            is Volume.Internal -> "primary"
            is Volume.External -> volume.id ?: "external"
            is Volume.ThirdParty -> volume.uri.toString()
        }
    return "$volumeKey/${path.components.unixString}"
}

interface StatsRepository {
    /** Every known [SongStats] by song key, kept in memory. */
    val stats: StateFlow<Map<String, SongStats>>

    suspend fun all(): List<SongStats>

    suspend fun ratings(): Map<String, Int>

    suspend fun setRating(key: String, rating: Int)

    suspend fun setRatings(ratings: Map<String, Int>)

    suspend fun putAll(stats: List<SongStats>)

    /** Fire and forget rating change for UI code. */
    fun rate(key: String, rating: Int)

    /** Count one play of the song right now. */
    fun recordPlay(key: String)
}

@Singleton
class StatsRepositoryImpl @Inject constructor(private val dao: StatsDao) : StatsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val stats: StateFlow<Map<String, SongStats>>
        field = MutableStateFlow<Map<String, SongStats>>(emptyMap())

    init {
        scope.launch { reload() }
    }

    private suspend fun reload() {
        publish(dao.all().associateBy { it.key })
    }

    private fun publish(map: Map<String, SongStats>) {
        SortStats.snapshot = map
        stats.value = map
    }

    override suspend fun all(): List<SongStats> = dao.all()

    override suspend fun ratings(): Map<String, Int> =
        dao.all().filter { it.rating > 0 }.associate { it.key to it.rating }

    override suspend fun setRating(key: String, rating: Int) {
        val current = dao.get(key) ?: SongStats(key)
        dao.upsert(listOf(current.copy(rating = rating.coerceIn(0, 5))))
        reload()
    }

    override suspend fun setRatings(ratings: Map<String, Int>) {
        val existing = dao.all().associateBy { it.key }
        dao.upsert(
            ratings.map { (key, rating) ->
                (existing[key] ?: SongStats(key)).copy(rating = rating.coerceIn(0, 5))
            },
        )
        reload()
    }

    override suspend fun putAll(stats: List<SongStats>) {
        dao.upsert(stats)
        reload()
    }

    override fun rate(key: String, rating: Int) {
        scope.launch { setRating(key, rating) }
    }

    override fun recordPlay(key: String) {
        scope.launch {
            val current = dao.get(key) ?: SongStats(key)
            dao.upsert(
                listOf(
                    current.copy(
                        playCount = current.playCount + 1,
                        lastPlayedMs = System.currentTimeMillis(),
                    ),
                ),
            )
            reload()
        }
    }
}
