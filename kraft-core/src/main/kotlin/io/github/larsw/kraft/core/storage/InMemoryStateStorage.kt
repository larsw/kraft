package io.github.larsw.kraft.core.storage

import arrow.core.Either
import arrow.core.Option
import arrow.core.none
import arrow.core.right
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.storage.PersistentState
import io.github.larsw.kraft.spi.storage.StateStorage
import io.github.larsw.kraft.spi.storage.StateStorageError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory implementation of StateStorage for testing and development.
 *
 * This implementation stores state in memory and is not suitable for production use.
 */
class InMemoryStateStorage(
    initialTerm: Term = Term.ZERO,
    initialVotedFor: Option<NodeId> = none(),
) : StateStorage {
    private var state = PersistentState(initialTerm, initialVotedFor)
    private val mutex = Mutex()

    override suspend fun load(): Either<StateStorageError, PersistentState> =
        mutex.withLock {
            state.right()
        }

    override suspend fun save(state: PersistentState): Either<StateStorageError, Unit> =
        mutex.withLock {
            this.state = state
            Unit.right()
        }

    override suspend fun updateTerm(term: Term): Either<StateStorageError, Unit> =
        mutex.withLock {
            state = state.copy(currentTerm = term)
            Unit.right()
        }

    override suspend fun updateVotedFor(nodeId: Option<NodeId>): Either<StateStorageError, Unit> =
        mutex.withLock {
            state = state.copy(votedFor = nodeId)
            Unit.right()
        }

    override suspend fun updateTermAndVote(
        term: Term,
        votedFor: Option<NodeId>,
    ): Either<StateStorageError, Unit> =
        mutex.withLock {
            state = PersistentState(term, votedFor)
            Unit.right()
        }
}
