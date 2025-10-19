package io.github.larsw.kraft.spi.rpc

import arrow.core.Either
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term

/**
 * RequestVote RPC - invoked by candidates to gather votes during an election.
 *
 * @property term Candidate's term
 * @property candidateId Candidate requesting the vote
 * @property lastLogIndex Index of candidate's last log entry
 * @property lastLogTerm Term of candidate's last log entry
 */
data class RequestVoteRequest(
    val term: Term,
    val candidateId: NodeId,
    val lastLogIndex: LogIndex,
    val lastLogTerm: Term,
)

/**
 * Response to RequestVote RPC.
 *
 * @property term Current term, for candidate to update itself
 * @property voteGranted True if the candidate received the vote
 */
data class RequestVoteResponse(
    val term: Term,
    val voteGranted: Boolean,
)

/**
 * Errors that can occur during RequestVote RPC processing.
 */
sealed class RequestVoteError : Error() {
    /**
     * The request was rejected because the candidate's term is stale.
     */
    data class StaleTerm(
        val currentTerm: Term,
    ) : RequestVoteError() {
        override val message: String = "Request rejected: candidate term is stale (current: $currentTerm)"
    }

    /**
     * The request was rejected because the node already voted for another candidate.
     */
    data class AlreadyVoted(
        val votedFor: NodeId,
    ) : RequestVoteError() {
        override val message: String = "Request rejected: already voted for ${votedFor.stringValue}"
    }

    /**
     * The request was rejected because the candidate's log is not up-to-date.
     */
    object OutdatedLog : RequestVoteError() {
        override val message: String = "Request rejected: candidate's log is not up-to-date"
    }
}

typealias RequestVoteResult = Either<RequestVoteError, RequestVoteResponse>
