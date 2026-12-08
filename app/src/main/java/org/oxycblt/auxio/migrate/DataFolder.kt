/*
 * Copyright (c) 2026 Auxio Project
 * DataFolder.kt is part of Auxio.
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
 
package org.oxycblt.auxio.migrate

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.preference.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.oxycblt.auxio.IntegerTable
import org.oxycblt.auxio.MainActivity
import org.oxycblt.auxio.R
import org.oxycblt.auxio.music.MusicSettings
import org.oxycblt.auxio.playback.persist.PersistenceRepository
import org.oxycblt.auxio.playback.state.PlaybackStateManager
import org.oxycblt.musikr.fs.Location
import timber.log.Timber as L

/**
 * Keeps a full copy of the app's data (databases, settings, files) in a Flamingo folder next to
 * Android.
 */
@Singleton
class DataFolder
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val playbackManager: PlaybackStateManager,
    private val persistenceRepository: PersistenceRepository,
    private val musicSettings: MusicSettings,
) {
    private val __scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val __lock = Mutex()
    private val __dir: File = File(Environment.getExternalStorageDirectory(), "Flamingo")
    // Android's own backup skips this dir, so a reinstall always starts unlinked
    private val __linked: File = File(context.noBackupFilesDir, "data_folder_linked")
    private val __asked: File = File(context.noBackupFilesDir, "data_folder_asked")
    // Music folders from a restore, waiting for Android's ok
    private val __musicFolders: File = File(context.noBackupFilesDir, MUSIC_FOLDERS)
    // What the app's files looked like at the last save
    private var __savedState = 0

    // Needs All files access, which came with Android 11
    val supported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    val allowed: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    val shouldAsk: Boolean
        get() = supported && !allowed && !__asked.exists()

    /** There's data from an earlier install and nothing was decided about it yet. */
    val needsChoice: Boolean
        get() = allowed && !__linked.exists() && File(__dir, DATABASES).isDirectory

    /** A restore just happened and the music itself still has to be allowed again. */
    val needsMusicAccess: Boolean
        get() = __musicFolders.isFile

    val lockedFolder: Uri?
        get() = savedFolders().firstOrNull { openFolder(it) == null }

    fun markAsked() {
        __asked.createNewFile()
    }

    fun onFolderPicked(uri: Uri) {
        // Keeps the permission the picker just gave
        openFolder(uri)
        if (uri in savedFolders()) return
        // Picked a different one, it takes the place of the one asked for
        val asked: Uri = lockedFolder ?: return
        __musicFolders.writeText(
            savedFolders().map { if (it == asked) uri else it }.joinToString(";"),
        )
    }

    /** Puts the allowed folders back all at once, so the first scan sees everything. */
    fun finishMusicAccess() {
        val folders = savedFolders().mapNotNull { openFolder(it) }
        __musicFolders.delete()
        if (folders.isEmpty()) return
        val query = musicSettings.safQuery
        musicSettings.safQuery = query.copy(source = (query.source + folders).distinct())
    }

    fun attach() {
        __scope.launch {
            while (true) {
                delay(SAVE_INTERVAL_MS)
                update()
            }
        }
    }

    fun save() {
        __scope.launch { update() }
    }

    /** Rewrites the whole folder to match the app, whatever is in it. */
    fun sync(onDone: (Boolean) -> Unit) {
        __scope.launch {
            // The playback position may not be on disk yet
            withContext(Dispatchers.Main) { playbackManager.toSavedState() }
                ?.let { persistenceRepository.saveState(it) }
            val success: Boolean = __lock.withLock { allowed && mirror(true) }
            withContext(Dispatchers.Main) { onDone(success) }
        }
    }

    /** Copies the folder in and restarts, [applyRestore] swaps it into place. */
    fun restore(onError: () -> Unit) {
        __scope.launch {
            try {
                __lock.withLock {
                    val staging = File(context.noBackupFilesDir, STAGING)
                    staging.deleteRecursively()
                    for (name in listOf(SETTINGS, DATABASES, FILES)) {
                        val from = File(__dir, name)
                        for (source in from.walk().filter { it.isFile && it.extension != "tmp" }) {
                            source.copyTo(File(staging, "$name/${source.relativeTo(from).path}"))
                        }
                    }
                    // Written last, only a complete copy gets used
                    File(staging, READY).createNewFile()
                    __linked.createNewFile()
                    // Still locked, so no save can sneak in before the app is gone
                    val activity = ComponentName(context, MainActivity::class.java)
                    context.startActivity(Intent.makeRestartActivityTask(activity))
                    Runtime.getRuntime().exit(0)
                }
            } catch (e: Exception) {
                L.e("Couldn't restore the data folder: $e")
                withContext(Dispatchers.Main) { onError() }
            }
        }
    }

    /** Sets the old data aside and starts over. */
    fun startFresh() {
        __scope.launch {
            __lock.withLock {
                val aside = File(__dir, "previous-${System.currentTimeMillis()}")
                aside.mkdirs()
                for (name in listOf(SETTINGS, DATABASES, FILES)) {
                    File(__dir, name).renameTo(File(aside, name))
                }
                __savedState = 0
            }
            update()
        }
    }

    private fun savedFolders(): List<Uri> =
        if (!__musicFolders.isFile) emptyList()
        else __musicFolders.readText().split(';').filter { it.isNotEmpty() }.map { Uri.parse(it) }

    private fun openFolder(uri: Uri) = Location.Unopened.from(context, uri).open(context)

    private suspend fun update() {
        __lock.withLock { if (allowed && !needsChoice) mirror(false) }
    }

    private fun mirror(force: Boolean): Boolean {
        val databases: List<File> =
            context.databaseList().filter { it.endsWith(".db") }.map(context::getDatabasePath)
        val plain: Map<File, File> =
            copiesOf(File(context.dataDir, "shared_prefs"), SETTINGS) +
                copiesOf(context.filesDir, FILES)
        val watched = plain.keys + databases + databases.map { File(it.path + "-wal") }
        val state: Int = watched.map { "${it.path} ${it.lastModified()} ${it.length()}" }.hashCode()
        if (!force && state == __savedState && __dir.isDirectory) return true

        // Before anything is written, so a half done save doesn't look like old data
        __linked.createNewFile()
        var success = attempt {
            __dir.mkdirs()
            // Keeps the covers out of the gallery
            File(__dir, ".nomedia").createNewFile()
        }
        for ((source, target) in plain) {
            if (
                force ||
                    target.length() != source.length() ||
                    target.lastModified() < source.lastModified()
            )
                success = attempt { replace(source, target) } && success
        }
        val databaseCopies = mutableListOf<File>()
        for (database in databases) {
            val target = File(__dir, "$DATABASES/${database.name}")
            databaseCopies.add(target)
            val changed: Long =
                maxOf(database.lastModified(), File(database.path + "-wal").lastModified())
            if (force || target.lastModified() < changed)
                success = attempt { snapshot(database, target) } && success
        }
        // Whatever the app no longer has
        val kept: Set<File> = (plain.values + databaseCopies).toSet()
        for (name in listOf(SETTINGS, DATABASES, FILES)) {
            // Folders only get deleted once they're empty
            File(__dir, name).walkBottomUp().filter { it !in kept }.forEach { it.delete() }
        }
        if (success) __savedState = state
        return success
    }

    // App file -> where its copy goes
    private fun copiesOf(root: File, name: String): Map<File, File> =
        root
            .walk()
            .filter { it.isFile && it.extension != "bak" }
            .associateWith { File(__dir, "$name/${it.relativeTo(root).path}") }

    private fun attempt(block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: Exception) {
            L.e("Couldn't write to the data folder: $e")
            false
        }

    // Never leaves a half written file behind
    private fun replace(source: File, target: File) {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".tmp")
        source.copyTo(temp, true)
        if (!temp.renameTo(target)) throw IOException("Can't write ${target.name}")
    }

    // Copying a database that's in use can break it, SQLite makes a clean one instead
    private fun snapshot(database: File, target: File) {
        val temp = File(context.cacheDir, "data_folder.db")
        temp.delete()
        SQLiteDatabase.openDatabase(
                database.path,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
                // The default handler deletes databases it thinks are broken
                { L.e("Can't read ${database.name}") },
            )
            .use { it.execSQL("VACUUM INTO ?", arrayOf(temp.path)) }
        replace(temp, target)
        temp.delete()
    }

    companion object {
        private const val SETTINGS = "settings"
        private const val DATABASES = "databases"
        private const val FILES = "files"
        private const val STAGING = "restore"
        private const val READY = "ready"
        private const val MUSIC_FOLDERS = "restored_music_folders"
        private const val SAVE_INTERVAL_MS = 30000L

        /** Swaps in restored files. Runs at startup, before anything has opened the old ones. */
        fun applyRestore(context: Context) {
            val staging = File(context.noBackupFilesDir, STAGING)
            if (!File(staging, READY).isFile) return
            val folders: Map<String, File> =
                mapOf(
                    SETTINGS to File(context.dataDir, "shared_prefs"),
                    DATABASES to File(context.dataDir, "databases"),
                    FILES to context.filesDir,
                )
            for ((name, folder) in folders) {
                val from = File(staging, name)
                for (source in from.walk().filter { it.isFile }) {
                    val target = File(folder, source.relativeTo(from).path)
                    target.parentFile?.mkdirs()
                    // Leftovers of the old database would get replayed onto the new one
                    if (name == DATABASES) {
                        for (suffix in listOf("-wal", "-shm", "-journal")) {
                            File(target.path + suffix).delete()
                        }
                    }
                    source.renameTo(target)
                }
            }
            // Android forgot the app may read these, they go back in once allowed again
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val mode: Int =
                prefs.getInt(
                    context.getString(R.string.set_key_locations_mode),
                    IntegerTable.LOCATION_MODE_SAF,
                )
            val key: String = context.getString(R.string.set_key_music_locations)
            val picked: Boolean = mode == IntegerTable.LOCATION_MODE_SAF
            File(context.noBackupFilesDir, MUSIC_FOLDERS)
                .writeText(if (picked) prefs.getString(key, "").orEmpty() else "")
            if (picked) prefs.edit().remove(key).commit()
            staging.deleteRecursively()
        }
    }
}
