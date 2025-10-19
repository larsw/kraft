package io.github.larsw.kraft.spi.storage

import arrow.core.Either
import arrow.core.Option
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term

/**
 * Errors that can occur during state storage operations.
 */
sealed class StateStorageError : Error() {
    data class IOError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : StateStorageError() {
        override val message: String get() = errorMessage
    }

    data class InvalidState(
        val errorMessage: String,
    ) : StateStorageError() {
        override val message: String get() = errorMessage
    }
}

/**
 * Represents the persistent state that must be maintained by all Raft nodes.
 *
 * This state must be updated on stable storage before responding to RPCs.
 *
 * @property currentTerm Latest term the server has seen
 * @property votedFor Candidate that received vote in current term (None if none)
 */
data class PersistentState(
    val currentTerm: Term,
    val votedFor: Option<NodeId>,
)

/**
 * Interface for persistent state storage.
 *
 * Raft requires certain state to be persisted to stable storage
 * before responding to RPCs to ensure correctness after crashes.
 */
interface StateStorage {
    /**
     * Loads the persistent state from storage.
     *
     * @return Either an error or the persistent state
     */
    suspend fun load(): Either<StateStorageError, PersistentState>

    /**
     * Saves the persistent state to storage.
     *
     * @param state The state to persist
     * @return Either an error or Unit on success
     */
    suspend fun save(state: PersistentState): Either<StateStorageError, Unit>

    /**
     * Updates the current term.
     *
     * @param term The new term
     * @return Either an error or Unit on success
     */
    suspend fun updateTerm(term: Term): Either<StateStorageError, Unit>

    /**
     * Updates the votedFor field.
     *
     * @param nodeId The node that received the vote (None to clear)
     * @return Either an error or Unit on success
     */
    suspend fun updateVotedFor(nodeId: Option<NodeId>): Either<StateStorageError, Unit>

    /**
     * Atomically updates both term and votedFor.
     *
     * @param term The new term
     * @param votedFor The node that received the vote
     * @return Either an error or Unit on success
     */
    suspend fun updateTermAndVote(
        term: Term,
        votedFor: Option<NodeId>,
    ): Either<StateStorageError, Unit>
}
