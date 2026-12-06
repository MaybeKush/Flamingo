/*
 * Copyright (c) 2026 Auxio Project
 * TaskRunner.kt is part of Auxio.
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

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber as L

sealed interface TaskState {
    data object Idle : TaskState

    /** [total] is -1 when unknown. */
    data class Running(val label: String, val done: Int, val total: Int) : TaskState

    data class Finished(val message: String) : TaskState
}

/** Runs long import/backup jobs on an app-wide scope, so leaving the screen doesn't kill them. */
@Singleton
class TaskRunner @Inject constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<TaskState>(TaskState.Idle)
    val state: StateFlow<TaskState> = _state

    fun start(label: String, block: suspend (report: (Int, Int) -> Unit) -> String) {
        if (_state.value is TaskState.Running) return
        _state.value = TaskState.Running(label, 0, -1)
        scope.launch {
            val message =
                try {
                    block { done, total -> _state.value = TaskState.Running(label, done, total) }
                } catch (e: Exception) {
                    L.e("Task failed: $e")
                    "Failed: ${e.message ?: e::class.java.simpleName}"
                }
            _state.value = TaskState.Finished(message)
        }
    }

    fun dismiss() {
        if (_state.value is TaskState.Finished) _state.value = TaskState.Idle
    }
}
