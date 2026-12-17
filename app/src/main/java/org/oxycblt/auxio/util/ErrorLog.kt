/*
 * Copyright (c) 2024 Auxio Project
 * ErrorLog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import timber.log.Timber

/** Everything that went wrong, kept in a file so it can be read in settings later. */
object ErrorLog {
    private const val FILE_NAME = "errors.log"
    private const val MAX_CHARS = 200_000
    private const val DIVIDER = "\n=====\n"
    private var __file: File? = null

    fun attach(context: Context) {
        __file = File(context.filesDir, FILE_NAME)
        Timber.plant(ErrorLogTree())
        val previous: Thread.UncaughtExceptionHandler? = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            add("CRASH", "Uncaught on thread ${thread.name}\n${error.stackTraceToString()}")
            previous?.uncaughtException(thread, error)
        }
    }

    @Synchronized
    fun add(source: String?, message: String) {
        val file: File = __file ?: return
        try {
            val time: String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file.appendText("[$time] ${source ?: "?"}: $message$DIVIDER")
            if (file.length() > MAX_CHARS) trim(file)
        } catch (e: Exception) {
            // Logging must never be what breaks the app
        }
    }

    /** Newest first. */
    @Synchronized
    fun read(): String {
        val file: File = __file ?: return ""
        if (!file.exists()) return ""
        return file
            .readText()
            .split(DIVIDER)
            .filter { it.isNotBlank() }
            .asReversed()
            .joinToString("\n\n")
    }

    @Synchronized
    fun clear() {
        __file?.delete()
    }

    // Drops the older half
    private fun trim(file: File) {
        val entries: List<String> = file.readText().split(DIVIDER).filter { it.isNotBlank() }
        val kept: List<String> = entries.drop(entries.size / 2)
        file.writeText(kept.joinToString(separator = DIVIDER, postfix = DIVIDER))
    }

    private class ErrorLogTree : Timber.DebugTree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority < Log.ERROR) return
            add(tag, if (message.isEmpty() && t != null) t.stackTraceToString() else message)
        }
    }
}
