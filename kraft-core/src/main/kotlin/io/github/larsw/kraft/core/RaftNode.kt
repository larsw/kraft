package io.github.larsw.kraft.core

import arrow.core.Either
import arrow.core.Option
import arrow.core.none
import arrow.core.raise.either
import arrow.core.right
import arrow.core.some
import arrow.fx.coroutines.parMap
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.NodeState
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.spi.storage.LogStorage
import io.github.larsw.kraft.spi.storage.StateMachine
import io.github.larsw.kraft.spi.storage.StateStorage
import io.github.larsw.kraft.spi.storage.StateStorageError
import io.github.larsw.kraft.spi.transport.RaftTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import kotlin.random.Random

/**
 * Errors that can occur during Raft node operations.
 */
sealed class RaftNodeError : Error() {
    data class NotLeader(
        val leaderId: Option<NodeId>,
    ) : RaftNodeError() {
        override val message: String =
            leaderId.fold(
                ifEmpty = { "This node is not the leader (leader unknown)" },
                ifSome = { "This node is not the leader (leader: ${it.stringValue})" },
            )
    }

    data class StorageError(
        val errorMessage: String,
    ) : RaftNodeError() {
        override val message: String get() = "Storage error: $errorMessage"
    }

    data class TransportError(
        val errorMessage: String,
    ) : RaftNodeError() {
        override val message: String get() = "Transport error: $errorMessage"
    }

    data class TimeoutError(
        val errorMessage: String,
    ) : RaftNodeError() {
        override val message: String get() = "Timeout error: $errorMessage"
    }
}

/**
 * Main Raft node implementation.
 *
 * This class coordinates the Raft consensus algorithm, managing:
 * - Leader election
 * - Log replication
 * - State machine application
 * - Communication with other nodes
 *
 * @param config The Raft configuration
 * @param stateStorage Persistent state storage
 * @param logStorage Log storage
 * @param stateMachine The state machine to apply commands to
 * @param transport Network transport for communication
 * @param scope Coroutine scope for launching background tasks
 */
class RaftNode<T>(
    private val config: RaftConfig,
    private val stateStorage: StateStorage,
    private val logStorage: LogStorage,
    private val stateMachine: StateMachine<T>,
    private val transport: RaftTransport,
    private val scope: CoroutineScope,
) {
    private val logger = LoggerFactory.getLogger(RaftNode::class.java)
    private val mutex = Mutex()

    // Persistent state (updated on stable storage before responding to RPCs)
    private var currentTerm: Term = Term.ZERO
    private var votedFor: Option<NodeId> = none()

    // Volatile state on all servers
    private var state: NodeState = NodeState.Follower
    private var commitIndex: LogIndex = LogIndex.ZERO
    private var lastApplied: LogIndex = LogIndex.ZERO
    private var currentLeader: Option<NodeId> = none()

    // Volatile state on leaders (reinitialized after election)
    private val nextIndex = mutableMapOf<NodeId, LogIndex>()
    private val matchIndex = mutableMapOf<NodeId, LogIndex>()

    // Background jobs
    private var electionTimer: Job? = null
    private var heartbeatTimer: Job? = null

    /**
     * Starts the Raft node.
     */
    suspend fun start(): Either<RaftNodeError, RaftNode<T>> =
        either {
            logger.info("Starting Raft node: ${config.nodeId}")

            // Load persistent state
            stateStorage
                .load()
                .mapLeft { error ->
                    RaftNodeError.StorageError("Failed to load state: $error")
                }.bind()
                .also { state ->
                    currentTerm = state.currentTerm
                    votedFor = state.votedFor
                }

            // Register RPC handlers
            transport.onRequestVote { request -> handleRequestVote(request) }
            transport.onAppendEntries { request -> handleAppendEntries(request) }

            // Start transport
            transport
                .start()
                .mapLeft { error ->
                    RaftNodeError.TransportError("Failed to start transport: $error")
                }.bind()

            // Start as follower. The term is unchanged, so the restored votedFor is kept.
            becomeFollower(currentTerm)

            logger.info("Raft node started: ${config.nodeId}")

            this@RaftNode
        }

    /**
     * Stops the Raft node.
     */
    suspend fun stop(): Either<RaftNodeError, RaftNode<T>> =
        either {
            logger.info("Stopping Raft node: ${config.nodeId}")

            electionTimer?.cancel()
            heartbeatTimer?.cancel()

            transport
                .stop()
                .mapLeft { error ->
                    RaftNodeError.TransportError("Failed to stop transport: $error")
                }.bind()

            logger.info("Raft node stopped: ${config.nodeId}")

            this@RaftNode
        }

    /**
     * Submits a command to be replicated via Raft consensus.
     *
     * This can only be called on the leader. If this node is not the leader,
     * returns NotLeader error with the current leader ID if known.
     */
    suspend fun submitCommand(command: ByteArray): Either<RaftNodeError, ByteArray> =
        either {
            mutex.withLock {
                when (state) {
                    is NodeState.Leader -> {
                        // Leader handles the command
                        replicateCommand(command).bind()
                    }

                    else -> {
                        raise(RaftNodeError.NotLeader(currentLeader))
                    }
                }
            }
        }

    /**
     * Gets the current state of the node.
     */
    suspend fun getState(): NodeState = mutex.withLock { state }

    /**
     * Gets the current term.
     */
    suspend fun getCurrentTerm(): Term = mutex.withLock { currentTerm }

    /**
     * Gets the current leader ID if known.
     */
    suspend fun getCurrentLeader(): Option<NodeId> = mutex.withLock { currentLeader }

    // === Private Implementation ===

    private suspend fun handleRequestVote(request: RequestVoteRequest): RequestVoteResponse {
        return mutex.withLock {
            logger.debug("Received RequestVote from ${request.candidateId}, term=${request.term}")

            // If request term is greater, update our term
            if (request.term > currentTerm) {
                // If the new term cannot be made durable we must not take part in it
                if (becomeFollower(request.term).isLeft()) {
                    return@withLock RequestVoteResponse(currentTerm, voteGranted = false)
                }
            }

            // Reply false if term < currentTerm
            if (request.term < currentTerm) {
                return@withLock RequestVoteResponse(currentTerm, voteGranted = false)
            }

            // Check if we can vote for this candidate
            val canVote =
                votedFor.fold(
                    ifEmpty = { true },
                    ifSome = { it == request.candidateId },
                )

            if (!canVote) {
                return@withLock RequestVoteResponse(currentTerm, voteGranted = false)
            }

            // Check if candidate's log is at least as up-to-date as ours
            val lastLogTerm = logStorage.getLastTerm().getOrNull() ?: Term.ZERO
            val lastLogIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO

            val candidateLogUpToDate =
                request.lastLogTerm > lastLogTerm ||
                    (request.lastLogTerm == lastLogTerm && request.lastLogIndex >= lastLogIndex)

            if (!candidateLogUpToDate) {
                return@withLock RequestVoteResponse(currentTerm, voteGranted = false)
            }

            // Grant vote: only after the vote is durable (a failed write means no vote is granted)
            if (persistTermAndVote(currentTerm, request.candidateId.some()).isLeft()) {
                return@withLock RequestVoteResponse(currentTerm, voteGranted = false)
            }
            votedFor = request.candidateId.some()

            // Reset election timer since we granted a vote
            resetElectionTimer()

            logger.info("Granted vote to ${request.candidateId} for term ${request.term}")
            RequestVoteResponse(currentTerm, voteGranted = true)
        }
    }

    private suspend fun handleAppendEntries(request: AppendEntriesRequest): AppendEntriesResponse {
        return mutex.withLock {
            logger.debug("Received AppendEntries from ${request.leaderId}, term=${request.term}, entries=${request.entries.size}")

            // If request term is greater, update our term
            if (request.term > currentTerm) {
                if (becomeFollower(request.term).isLeft()) {
                    return@withLock AppendEntriesResponse(currentTerm, success = false)
                }
            }

            // Reply false if term < currentTerm
            if (request.term < currentTerm) {
                return@withLock AppendEntriesResponse(currentTerm, success = false)
            }

            // If we're a candidate, step down (same term, so the self-vote is kept)
            if (state is NodeState.Candidate) {
                becomeFollower(request.term)
            }

            // Valid leader for this term
            currentLeader = request.leaderId.some()
            resetElectionTimer()

            // Check log consistency
            if (request.prevLogIndex > LogIndex.ZERO) {
                val prevEntry = logStorage.getEntry(request.prevLogIndex).getOrNull()
                if (prevEntry == null || prevEntry.isNone() || prevEntry.getOrNull()?.term != request.prevLogTerm) {
                    logger.debug("Log inconsistency at index ${request.prevLogIndex}")
                    return@withLock AppendEntriesResponse(currentTerm, success = false)
                }
            }

            // Append new entries
            if (request.entries.isNotEmpty()) {
                // Delete conflicting entries and append new ones
                val firstNewIndex = request.prevLogIndex + 1
                logStorage.deleteFrom(firstNewIndex)
                logStorage.appendAll(request.entries)
            }

            // Update commit index
            if (request.leaderCommit > commitIndex) {
                val lastNewIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO
                commitIndex = minOf(request.leaderCommit, lastNewIndex)

                // Apply committed entries
                applyCommittedEntries()
            }

            val matchIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO
            AppendEntriesResponse(currentTerm, success = true, matchIndex = matchIndex)
        }
    }

    /**
     * Persists term and vote to stable storage; callers must await this before replying to an RPC
     * or sending a vote request.
     */
    private suspend fun persistTermAndVote(
        term: Term,
        vote: Option<NodeId>,
    ): Either<StateStorageError, Unit> =
        stateStorage.updateTermAndVote(term, vote).onLeft {
            logger.error("Failed to persist term=$term votedFor=$vote: $it")
        }

    /**
     * Steps down to follower. The vote is cleared (and persisted) only when [term] is newer than the
     * current term. The in-memory step-down always happens; the result reports whether the new term
     * could be persisted, and callers that reply to an RPC must not proceed on failure.
     */
    private suspend fun becomeFollower(term: Term): Either<StateStorageError, Unit> {
        logger.info("Becoming follower for term $term")
        val newTerm = term > currentTerm
        if (newTerm) {
            currentTerm = term
            votedFor = none()
        }
        state = NodeState.Follower
        currentLeader = none()

        val persisted = if (newTerm) persistTermAndVote(term, none()) else Unit.right()

        heartbeatTimer?.cancel()
        resetElectionTimer()
        return persisted
    }

    private suspend fun becomeCandidate() {
        val newTerm = currentTerm.inc()
        logger.info("Becoming candidate for term ${newTerm.value}")

        // The new term and self-vote must be durable before any RequestVote is sent.
        // If that fails, stay as we are and retry at the next election timeout.
        if (persistTermAndVote(newTerm, config.nodeId.some()).isLeft()) {
            resetElectionTimer()
            return
        }

        currentTerm = newTerm
        state = NodeState.Candidate
        votedFor = config.nodeId.some()
        currentLeader = none()

        heartbeatTimer?.cancel()
        resetElectionTimer()

        // Start election
        scope.launch {
            startElection(newTerm)
        }
    }

    private fun becomeLeader() {
        logger.info("Becoming leader for term $currentTerm")
        state = NodeState.Leader
        currentLeader = config.nodeId.some()

        // Initialize leader state
        for (node in config.otherNodes()) {
            nextIndex[node] = LogIndex.ONE // Will be updated after first heartbeat
            matchIndex[node] = LogIndex.ZERO
        }

        electionTimer?.cancel()
        startHeartbeat()

        // Send initial heartbeat
        scope.launch {
            sendHeartbeats()
        }
    }

    private fun resetElectionTimer() {
        electionTimer?.cancel()
        electionTimer =
            scope.launch {
                val timeout =
                    Random.nextLong(
                        config.electionTimeoutMin.inWholeMilliseconds,
                        config.electionTimeoutMax.inWholeMilliseconds,
                    )
                delay(timeout)

                // Election timeout - start election
                mutex.withLock {
                    if (state != NodeState.Leader) {
                        logger.info("Election timeout - starting election")
                        becomeCandidate()
                    }
                }
            }
    }

    private fun startHeartbeat() {
        heartbeatTimer?.cancel()
        heartbeatTimer =
            scope.launch {
                while (true) {
                    delay(config.heartbeatInterval.inWholeMilliseconds)
                    sendHeartbeats()
                }
            }
    }

    private suspend fun startElection(electionTerm: Term) {
        val lastLogIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO
        val lastLogTerm = logStorage.getLastTerm().getOrNull() ?: Term.ZERO

        val request =
            RequestVoteRequest(
                term = electionTerm,
                candidateId = config.nodeId,
                lastLogIndex = lastLogIndex,
                lastLogTerm = lastLogTerm,
            )

        logger.info("Starting election for term $electionTerm")

        // Vote for ourselves
        var votesReceived = 1

        // Request votes from other nodes
        val responses =
            config.otherNodes().parMap { nodeId ->
                transport.sendRequestVote(nodeId, request).getOrNull()
            }

        mutex.withLock {
            // A newer term seen in any response always makes us step down
            val newerTerm = responses.filterNotNull().map { it.term }.maxOrNull()
            if (newerTerm != null && newerTerm > currentTerm) {
                becomeFollower(newerTerm)
                return@withLock
            }

            // Ignore the responses if this election is stale (we moved on in the meantime)
            if (state != NodeState.Candidate || currentTerm != electionTerm) {
                logger.debug("Ignoring stale election results for term $electionTerm")
                return@withLock
            }

            // Count votes granted for this election's term
            votesReceived += responses.count { it != null && it.voteGranted && it.term == electionTerm }

            // Check if we won the election
            if (votesReceived >= config.majority()) {
                logger.info("Won election with $votesReceived votes")
                becomeLeader()
            }
        }
    }

    private suspend fun sendHeartbeats() {
        mutex.withLock {
            if (state != NodeState.Leader) return

            for (nodeId in config.otherNodes()) {
                scope.launch {
                    sendAppendEntriesToNode(nodeId)
                }
            }
        }
    }

    private suspend fun sendAppendEntriesToNode(nodeId: NodeId) {
        val prevLogIndex = nextIndex[nodeId]?.dec() ?: LogIndex.ZERO
        val prevLogTerm =
            if (prevLogIndex > LogIndex.ZERO) {
                logStorage
                    .getEntry(prevLogIndex)
                    .getOrNull()
                    ?.getOrNull()
                    ?.term ?: Term.ZERO
            } else {
                Term.ZERO
            }

        val nextIdx = nextIndex[nodeId] ?: LogIndex.ONE
        val lastLogIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO

        val entries =
            if (lastLogIndex >= nextIdx) {
                logStorage.getEntries(nextIdx, lastLogIndex).getOrNull() ?: emptyList()
            } else {
                emptyList()
            }

        val request =
            AppendEntriesRequest(
                term = currentTerm,
                leaderId = config.nodeId,
                prevLogIndex = prevLogIndex,
                prevLogTerm = prevLogTerm,
                entries = entries,
                leaderCommit = commitIndex,
            )

        transport.sendAppendEntries(nodeId, request).onRight { response ->
            mutex.withLock {
                if (response.term > currentTerm) {
                    becomeFollower(response.term)
                    return@withLock
                }

                if (response.success) {
                    // Update nextIndex and matchIndex
                    matchIndex[nodeId] = response.matchIndex
                    nextIndex[nodeId] = response.matchIndex + 1

                    // Update commit index
                    updateCommitIndex()
                } else {
                    // Decrement nextIndex and retry
                    nextIndex[nodeId] = (nextIndex[nodeId] ?: LogIndex.ONE).dec()
                }
            }
        }
    }

    private suspend fun updateCommitIndex() {
        if (state != NodeState.Leader) return

        val lastLogIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO

        // Find the highest index replicated on majority
        for (n in (commitIndex.value + 1)..lastLogIndex.value) {
            val index = LogIndex.of(n).getOrNull() ?: continue
            val replicationCount = 1 + matchIndex.values.count { it >= index }

            if (replicationCount >= config.majority()) {
                // Only commit entries from current term
                val entry = logStorage.getEntry(index).getOrNull()?.getOrNull()
                if (entry != null && entry.term == currentTerm) {
                    commitIndex = index
                    applyCommittedEntries()
                }
            }
        }
    }

    private suspend fun applyCommittedEntries() {
        while (lastApplied < commitIndex) {
            lastApplied = lastApplied.inc()
            val entry = logStorage.getEntry(lastApplied).getOrNull()?.getOrNull()
            entry?.let {
                stateMachine.apply(it.command)
                logger.debug("Applied entry at index $lastApplied")
            }
        }
    }

    private suspend fun replicateCommand(command: ByteArray): Either<RaftNodeError, ByteArray> =
        either {
            // Append to local log
            val lastIndex =
                logStorage
                    .getLastIndex()
                    .mapLeft { RaftNodeError.StorageError("Failed to get last index: $it") }
                    .bind()

            val entry =
                io.github.larsw.kraft.spi.LogEntry(
                    term = currentTerm,
                    index = lastIndex + 1,
                    command = command,
                )

            logStorage
                .append(entry)
                .mapLeft { RaftNodeError.StorageError("Failed to append entry: $it") }
                .bind()

            // Replicate to followers
            sendHeartbeats()

            // Wait for replication (simplified - should use a better mechanism)
            // In production, this should wait for the entry to be committed
            delay(config.heartbeatInterval.inWholeMilliseconds * 2)

            // Apply to state machine
            stateMachine
                .apply(command)
                .mapLeft { RaftNodeError.StorageError("Failed to apply command: $it") }
                .bind()
        }
}
