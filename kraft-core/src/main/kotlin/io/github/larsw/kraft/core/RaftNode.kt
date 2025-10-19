package io.github.larsw.kraft.core

import arrow.core.Either
import arrow.core.Option
import arrow.core.none
import arrow.core.raise.either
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
    suspend fun start(): Either<RaftNodeError, Unit> =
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

            // Start as follower
            becomeFollower(currentTerm)

            logger.info("Raft node started: ${config.nodeId}")
        }

    /**
     * Stops the Raft node.
     */
    suspend fun stop(): Either<RaftNodeError, Unit> =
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
                becomeFollower(request.term)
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

            // Grant vote
            votedFor = request.candidateId.some()
            stateStorage.updateVotedFor(votedFor)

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
                becomeFollower(request.term)
            }

            // Reply false if term < currentTerm
            if (request.term < currentTerm) {
                return@withLock AppendEntriesResponse(currentTerm, success = false)
            }

            // Valid leader for this term
            currentLeader = request.leaderId.some()
            resetElectionTimer()

            // If we're a candidate, step down
            if (state is NodeState.Candidate) {
                becomeFollower(request.term)
            }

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

    private fun becomeFollower(term: Term) {
        logger.info("Becoming follower for term $term")
        currentTerm = term
        state = NodeState.Follower
        votedFor = none()
        currentLeader = none()

        scope.launch {
            stateStorage.updateTermAndVote(term, none())
        }

        heartbeatTimer?.cancel()
        resetElectionTimer()
    }

    private fun becomeCandidate() {
        logger.info("Becoming candidate for term ${currentTerm.value + 1}")
        currentTerm = currentTerm.inc()
        state = NodeState.Candidate
        votedFor = config.nodeId.some()
        currentLeader = none()

        scope.launch {
            stateStorage.updateTermAndVote(currentTerm, votedFor)
        }

        heartbeatTimer?.cancel()
        resetElectionTimer()

        // Start election
        scope.launch {
            startElection()
        }
    }

    private fun becomeLeader() {
        logger.info("Becoming leader for term $currentTerm")
        state = NodeState.Leader
        currentLeader = config.nodeId.some()

        // Initialize leader state
        val lastLogIndex =
            scope.launch {
                logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO
            }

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

    private suspend fun startElection() {
        val lastLogIndex = logStorage.getLastIndex().getOrNull() ?: LogIndex.ZERO
        val lastLogTerm = logStorage.getLastTerm().getOrNull() ?: Term.ZERO

        val request =
            RequestVoteRequest(
                term = currentTerm,
                candidateId = config.nodeId,
                lastLogIndex = lastLogIndex,
                lastLogTerm = lastLogTerm,
            )

        logger.info("Starting election for term $currentTerm")

        // Vote for ourselves
        var votesReceived = 1

        // Request votes from other nodes
        val responses =
            config.otherNodes().parMap { nodeId ->
                transport.sendRequestVote(nodeId, request).getOrNull()
            }

        mutex.withLock {
            // Count votes
            for (response in responses) {
                response?.let {
                    if (it.term > currentTerm) {
                        becomeFollower(it.term)
                        return@withLock
                    }
                    if (it.voteGranted) {
                        votesReceived++
                    }
                }
            }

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

        // Find highest index replicated on majority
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
