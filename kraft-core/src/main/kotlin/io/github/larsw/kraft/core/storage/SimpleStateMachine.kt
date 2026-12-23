package io.github.larsw.kraft.core.storage

import arrow.core.Either
import arrow.core.right
import io.github.larsw.kraft.spi.storage.StateMachine
import io.github.larsw.kraft.spi.storage.StateMachineError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Simple key-value state machine for testing and demonstration.
 *
 * Supports basic operations:
 * - SET key value
 * - GET key
 * - DELETE key
 */
class SimpleStateMachine : StateMachine<Map<String, String>> {
    private val state = mutableMapOf<String, String>()
    private val mutex = Mutex()

    override suspend fun apply(command: ByteArray): Either<StateMachineError, ByteArray> =
        mutex.withLock {
            val commandStr = command.decodeToString()
            val parts = commandStr.split(" ", limit = 3)

            when (parts[0].uppercase()) {
                "SET" -> {
                    if (parts.size < 3) {
                        return@withLock "ERROR: SET requires key and value".encodeToByteArray().right()
                    }
                    state[parts[1]] = parts[2]
                    "OK".encodeToByteArray().right()
                }

                "GET" -> {
                    if (parts.size < 2) {
                        return@withLock "ERROR: GET requires key".encodeToByteArray().right()
                    }
                    val value = state[parts[1]]
                    (value ?: "NULL").encodeToByteArray().right()
                }

                "DELETE" -> {
                    if (parts.size < 2) {
                        return@withLock "ERROR: DELETE requires key".encodeToByteArray().right()
                    }
                    state.remove(parts[1])
                    "OK".encodeToByteArray().right()
                }

                else -> {
                    "ERROR: Unknown command".encodeToByteArray().right()
                }
            }
        }

    override suspend fun getState(): Map<String, String> =
        mutex.withLock {
            state.toMap()
        }

    override suspend fun snapshot(): Either<StateMachineError, ByteArray> =
        mutex.withLock {
            state.entries
                .joinToString("\n") { "${it.key}=${it.value}" }
                .encodeToByteArray()
                .right()
        }

    override suspend fun restore(snapshot: ByteArray): Either<StateMachineError, Unit> =
        mutex.withLock {
            state.clear()
            val snapshotStr = snapshot.decodeToString()
            if (snapshotStr.isNotBlank()) {
                snapshotStr.lines().forEach { line ->
                    val parts = line.split("=", limit = 2)
                    if (parts.size == 2) {
                        state[parts[0]] = parts[1]
                    }
                }
            }
            Unit.right()
        }
}
