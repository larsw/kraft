package io.github.larsw.kraft.spi.storage

import arrow.core.Either

/**
 * Interface for the state machine that applies committed log entries.
 *
 * The state machine is the application-specific component that processes
 * the commands in the Raft log.
 *
 * @param T The type of the state machine's state
 */
interface StateMachine<T> {
    /**
     * Applies a command to the state machine.
     *
     * @param command The command to apply (as a byte array)
     * @return Either an error or the result of applying the command
     */
    suspend fun apply(command: ByteArray): Either<StateMachineError, ByteArray>

    /**
     * Gets the current state of the state machine.
     *
     * @return The current state
     */
    suspend fun getState(): T

    /**
     * Creates a snapshot of the current state.
     *
     * @return Either an error or the snapshot data
     */
    suspend fun snapshot(): Either<StateMachineError, ByteArray>

    /**
     * Restores the state machine from a snapshot.
     *
     * @param snapshot The snapshot data
     * @return Either an error or Unit on success
     */
    suspend fun restore(snapshot: ByteArray): Either<StateMachineError, Unit>
}

/**
 * Errors that can occur during state machine operations.
 */
sealed class StateMachineError : Error() {
    data class ApplicationError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : StateMachineError() {
        override val message: String get() = errorMessage
    }

    data class SnapshotError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : StateMachineError() {
        override val message: String get() = errorMessage
    }

    data class InvalidCommand(
        val errorMessage: String,
    ) : StateMachineError() {
        override val message: String get() = errorMessage
    }
}
