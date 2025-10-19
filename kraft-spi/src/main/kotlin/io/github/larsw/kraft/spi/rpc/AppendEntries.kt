package io.github.larsw.kraft.spi.rpc

import arrow.core.Either
import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term

/**
 * AppendEntries RPC - invoked by leader to replicate log entries and provide heartbeat.
 *
 * @property term Leader's term
 * @property leaderId Leader's identifier, so followers can redirect clients
 * @property prevLogIndex Index of log entry immediately preceding new ones
 * @property prevLogTerm Term of prevLogIndex entry
 * @property entries Log entries to store (empty for heartbeat; may send more than one for efficiency)
 * @property leaderCommit Leader's commitIndex
 */
data class AppendEntriesRequest(
    val term: Term,
    val leaderId: NodeId,
    val prevLogIndex: LogIndex,
    val prevLogTerm: Term,
    val entries: List<LogEntry>,
    val leaderCommit: LogIndex,
) {
    /**
     * Returns true if this is a heartbeat (no entries to append).
     */
    fun isHeartbeat(): Boolean = entries.isEmpty()
}

/**
 * Response to AppendEntries RPC.
 *
 * @property term Current term, for leader to update itself
 * @property success True if follower contained entry matching prevLogIndex and prevLogTerm
 * @property matchIndex The index of the highest log entry known to be replicated (for optimization)
 */
data class AppendEntriesResponse(
    val term: Term,
    val success: Boolean,
    val matchIndex: LogIndex = LogIndex.ZERO,
)

/**
 * Errors that can occur during AppendEntries RPC processing.
 */
sealed class AppendEntriesError : Error() {
    /**
     * The request was rejected because the leader's term is stale.
     */
    data class StaleTerm(
        val currentTerm: Term,
    ) : AppendEntriesError() {
        override val message: String = "Request rejected: leader term is stale (current: $currentTerm)"
    }

    /**
     * The request was rejected because log doesn't contain an entry at prevLogIndex
     * whose term matches prevLogTerm.
     */
    data class LogInconsistency(
        val conflictIndex: LogIndex,
        val conflictTerm: Term,
    ) : AppendEntriesError() {
        override val message: String = "Log inconsistency at index $conflictIndex, term $conflictTerm"
    }
}

typealias AppendEntriesResult = Either<AppendEntriesError, AppendEntriesResponse>
