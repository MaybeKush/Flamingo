/*
 * Copyright (c) 2025 Auxio Project
 * DBCache.kt is part of Auxio.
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
 
package org.oxycblt.musikr.cache.db

import android.content.Context
import android.net.Uri
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.oxycblt.musikr.cache.Audio
import org.oxycblt.musikr.cache.Cache
import org.oxycblt.musikr.cache.CacheResult
import org.oxycblt.musikr.cache.CachedFile
import org.oxycblt.musikr.cache.MutableCache
import org.oxycblt.musikr.fs.AddedMs
import org.oxycblt.musikr.fs.Components
import org.oxycblt.musikr.fs.File
import org.oxycblt.musikr.fs.Path
import org.oxycblt.musikr.fs.Volume
import org.oxycblt.musikr.fs.path.VolumeManager
import org.oxycblt.musikr.metadata.Properties
import org.oxycblt.musikr.tag.parse.ParsedTags

/**
 * An immutable [Cache] backed by an internal Room database.
 *
 * Create an instance with [from].
 */
class DBCache
private constructor(private val context: Context?, private val readDao: CacheReadDao) : Cache {
    @Volatile private var mapping: Map<Uri, CachedFileData>? = null
    private val mappingLock = Mutex()

    private suspend fun currentMapping(): Map<Uri, CachedFileData> = mappingLock.withLock {
        mapping ?: readDao.selectAllSongs().associateBy { it.uri }.also { mapping = it }
    }

    /** Next read goes to the database again, call it after writing. */
    internal fun invalidate() {
        mapping = null
    }

    /** Whether the row for this file is missing where the file was, see [readAll]. */
    internal suspend fun lacksLocation(file: File): Boolean =
        currentMapping()[file.uri]?.pathComponents == null

    override suspend fun readAll(): List<CachedFile> {
        val volumeManager: VolumeManager = VolumeManager.from(context ?: return emptyList())
        val volumes: List<Volume> = volumeManager.getVolumes()
        val internal: Volume.Internal = volumeManager.getInternalVolume()
        return currentMapping().values.mapNotNull { row ->
            val volume: Volume =
                decodeVolume(row.pathVolume, internal, volumes) ?: return@mapNotNull null
            val components: String = row.pathComponents ?: return@mapNotNull null
            val addedMs: Long = row.addedMs
            val file =
                File(
                    uri = row.uri,
                    path = Path(volume, Components.parseUnix(components)),
                    addedMs =
                        object : AddedMs {
                            override suspend fun resolve() = addedMs
                        },
                    modifiedMs = row.modifiedMs,
                    mimeType = row.fileMimeType ?: row.mimeType ?: return@mapNotNull null,
                    size = row.fileSize ?: return@mapNotNull null,
                    parent = null,
                )
            row.toCachedFile(file)
        }
    }

    override suspend fun read(file: File): CacheResult {
        val dbSong = currentMapping()[file.uri] ?: return CacheResult.Miss(file)
        if (dbSong.modifiedMs != file.modifiedMs) {
            return CacheResult.Stale(file, dbSong.addedMs)
        }
        return CacheResult.Hit(dbSong.toCachedFile(file))
    }

    private fun CachedFileData.toCachedFile(file: File): CachedFile {
        val dbSong = this
        return CachedFile(
            file,
            dbSong.mimeType?.let {
                Audio(
                    Properties(
                        dbSong.mimeType,
                        dbSong.durationMs!!,
                        dbSong.bitrateKbps!!,
                        dbSong.sampleRateHz!!,
                    ),
                    ParsedTags(
                        musicBrainzId = dbSong.musicBrainzId,
                        name = dbSong.name,
                        sortName = dbSong.sortName,
                        durationMs = dbSong.durationMs,
                        track = dbSong.track,
                        disc = dbSong.disc,
                        subtitle = dbSong.subtitle,
                        date = dbSong.date,
                        albumMusicBrainzId = dbSong.albumMusicBrainzId,
                        albumName = dbSong.albumName,
                        albumSortName = dbSong.albumSortName,
                        releaseTypes = dbSong.releaseTypes!!,
                        artistMusicBrainzIds = dbSong.artistMusicBrainzIds!!,
                        artistNames = dbSong.artistNames!!,
                        artistSortNames = dbSong.artistSortNames!!,
                        albumArtistMusicBrainzIds = dbSong.albumArtistMusicBrainzIds!!,
                        albumArtistNames = dbSong.albumArtistNames!!,
                        albumArtistSortNames = dbSong.albumArtistSortNames!!,
                        genreNames = dbSong.genreNames!!,
                        replayGainTrackAdjustment = dbSong.replayGainTrackAdjustment,
                        replayGainAlbumAdjustment = dbSong.replayGainAlbumAdjustment,
                    ),
                    coverId = dbSong.coverId,
                )
            },
            addedMs = dbSong.addedMs,
        )
    }

    private fun decodeVolume(
        encoded: String?,
        internal: Volume.Internal,
        volumes: List<Volume>,
    ): Volume? =
        when {
            encoded == null -> null
            encoded == VOLUME_INTERNAL -> internal
            encoded.startsWith(VOLUME_EXTERNAL) ->
                volumes.firstOrNull {
                    it is Volume.External && it.id == encoded.removePrefix(VOLUME_EXTERNAL)
                }
            encoded.startsWith(VOLUME_THIRD_PARTY) ->
                Volume.ThirdParty(Uri.parse(encoded.removePrefix(VOLUME_THIRD_PARTY)))
            else -> null
        }

    companion object {
        /**
         * Create a new instance of [DBCache] from the given [context].
         *
         * This instance should be a singleton, since it implicitly holds a Room database. As a
         * result, you should only create EITHER a [DBCache] or a [MutableDBCache].
         *
         * @param context The context to use to create the Room database.
         * @return A new instance of [DBCache].
         */
        fun from(context: Context) = from(context, CacheDatabase.from(context))

        internal fun from(context: Context, db: CacheDatabase) =
            DBCache(context.applicationContext, db.readDao())

        internal fun from(readDao: CacheReadDao) = DBCache(null, readDao)
    }
}

/**
 * A mutable [Cache] backed by an internal Room database.
 *
 * Create an instance with [from].
 */
class MutableDBCache
private constructor(private val inner: DBCache, private val writeDao: CacheWriteDao) :
    MutableCache {
    // Files that hit but whose row doesn't know where the file is, written back at cleanup
    private val backfill = ConcurrentLinkedQueue<CachedFile>()

    override suspend fun read(file: File): CacheResult {
        val result: CacheResult = inner.read(file)
        if (result is CacheResult.Hit && inner.lacksLocation(file)) backfill.add(result.file)
        return result
    }

    override suspend fun readAll(): List<CachedFile> = inner.readAll()

    override suspend fun write(cachedFile: CachedFile) {
        writeDao.updateSong(cachedFile.toDbData())
    }

    override suspend fun writeAll(cachedFiles: List<CachedFile>) {
        for (chunk in cachedFiles.chunked(BATCH_SIZE)) {
            writeDao.updateSongs(chunk.map { it.toDbData() })
        }
    }

    override suspend fun cleanup(excluding: List<CachedFile>) {
        val pending: List<CachedFile> = generateSequence { backfill.poll() }.toList()
        if (pending.isNotEmpty()) writeAll(pending)
        writeDao.deleteExcludingUris(excluding.mapTo(mutableSetOf()) { it.file.uri.toString() })
        // What was just written has to be seen by the next index
        inner.invalidate()
    }

    companion object {
        /**
         * Create a new instance of [MutableDBCache] from the given [context].
         *
         * This instance should be a singleton, since it implicitly holds a Room database. As a
         * result, you should only create EITHER a [DBCache] or a [MutableDBCache].
         *
         * @param context The context to use to create the Room database.
         * @return A new instance of [MutableDBCache].
         */
        fun from(context: Context): MutableDBCache {
            val db = CacheDatabase.from(context)
            return MutableDBCache(DBCache.from(context, db), db.writeDao())
        }

        internal fun from(inner: DBCache, writeDao: CacheWriteDao) = MutableDBCache(inner, writeDao)

        private const val BATCH_SIZE = 500
    }
}

private const val VOLUME_INTERNAL = "i"
private const val VOLUME_EXTERNAL = "e:"
private const val VOLUME_THIRD_PARTY = "t:"

private fun Volume.encode(): String? =
    when (this) {
        is Volume.Internal -> VOLUME_INTERNAL
        is Volume.External -> id?.let { VOLUME_EXTERNAL + it }
        is Volume.ThirdParty -> VOLUME_THIRD_PARTY + uri
    }

private fun CachedFile.toDbData() =
    CachedFileData(
        uri = file.uri,
        modifiedMs = file.modifiedMs,
        addedMs = addedMs,
        mimeType = audio?.properties?.mimeType,
        durationMs = audio?.properties?.durationMs,
        bitrateKbps = audio?.properties?.bitrateKbps,
        sampleRateHz = audio?.properties?.sampleRateHz,
        musicBrainzId = audio?.tags?.musicBrainzId,
        name = audio?.tags?.name,
        sortName = audio?.tags?.sortName,
        track = audio?.tags?.track,
        disc = audio?.tags?.disc,
        subtitle = audio?.tags?.subtitle,
        date = audio?.tags?.date,
        albumMusicBrainzId = audio?.tags?.albumMusicBrainzId,
        albumName = audio?.tags?.albumName,
        albumSortName = audio?.tags?.albumSortName,
        releaseTypes = audio?.tags?.releaseTypes,
        artistMusicBrainzIds = audio?.tags?.artistMusicBrainzIds,
        artistNames = audio?.tags?.artistNames,
        artistSortNames = audio?.tags?.artistSortNames,
        albumArtistMusicBrainzIds = audio?.tags?.albumArtistMusicBrainzIds,
        albumArtistNames = audio?.tags?.albumArtistNames,
        albumArtistSortNames = audio?.tags?.albumArtistSortNames,
        genreNames = audio?.tags?.genreNames,
        replayGainTrackAdjustment = audio?.tags?.replayGainTrackAdjustment,
        replayGainAlbumAdjustment = audio?.tags?.replayGainAlbumAdjustment,
        coverId = audio?.coverId,
        pathVolume = file.path.volume.encode(),
        pathComponents = file.path.components.unixString,
        fileSize = file.size,
        fileMimeType = file.mimeType,
    )
