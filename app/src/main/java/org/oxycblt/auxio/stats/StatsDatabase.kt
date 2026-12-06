/*
 * Copyright (c) 2026 Auxio Project
 * StatsDatabase.kt is part of Auxio.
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

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/** Our own per-song data, keyed by the song's path (see [statsKey]) so it survives rescans. */
@Entity(tableName = "song_stats")
data class SongStats(
    @PrimaryKey val key: String,
    val rating: Int = 0,
    val playCount: Int = 0,
    val lastPlayedMs: Long = 0,
)

@Dao
interface StatsDao {
    @Query("SELECT * FROM song_stats") suspend fun all(): List<SongStats>

    @Query("SELECT * FROM song_stats WHERE key = :key") suspend fun get(key: String): SongStats?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(stats: List<SongStats>)

    @Query("DELETE FROM song_stats") suspend fun clear()
}

@Database(entities = [SongStats::class], version = 1, exportSchema = false)
abstract class StatsDatabase : RoomDatabase() {
    abstract fun statsDao(): StatsDao
}
