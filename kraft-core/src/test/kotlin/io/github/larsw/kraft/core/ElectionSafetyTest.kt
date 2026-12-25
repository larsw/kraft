package io.github.larsw.kraft.core

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import arrow.core.some
import io.github.larsw.kraft.core.storage.InMemoryLogStorage
import io.github.larsw.kraft.core.storage.InMemoryStateStorage
import io.github.larsw.kraft.core.storage.SimpleStateMachine
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.NodeState
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.spi.storage.StateStorage
import io.github.larsw.kraft.spi.transport.RaftTransport
import io.github.larsw.kraft.spi.transport.TransportError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.milliseconds

/**
 * Regression tests for the election-safety bugs found by the Alloy model in alloy/
 * (GitHub issue #1): each test reproduces a counterexample against the real [RaftNode].
 */

private fun id(value: String): NodeId = NodeId.of(value).getOrNull()!!

private fun term(value: Long): Term = Term.of(value).getOrNull()!!

private val a = id("A")
private val b = id("B")
private val c = id("C")
private val y = id("Y")
private val x = id("X")

/** Election timeout in the virtual-time tests; nothing but the test advances the clock. */
private const val TIMEOUT_MS = 1000L

private fun config(
    self: NodeId,
    all: Set<NodeId>,
): RaftConfig =
    RaftConfig
        .of(
            nodeId = self,
            clusterNodes = all,
            electionTimeoutMin = TIMEOUT_MS.milliseconds,
            electionTimeoutMax = (TIMEOUT_MS + 1).milliseconds,
            heartbeatInterval = 50.milliseconds,
        ).getOrNull()!!

private fun voteRequest(
    from: NodeId,
    inTerm: Long,
) = RequestVoteRequest(term(inTerm), from, LogIndex.ZERO, Term.ZERO)

private fun heartbeat(
    from: NodeId,
    inTerm: Long,
) = AppendEntriesRequest(term(inTerm), from, LogIndex.ZERO, Term.ZERO, emptyList(), LogIndex.ZERO)

/**
 * Fake transport: captures the handlers RaftNode registers (so tests can deliver incoming RPCs
 * directly) and holds every outgoing RequestVote until the test releases it.
 */
private class ControlledTransport : RaftTransport {
    lateinit var voteHandler: suspend (RequestVoteRequest) -> RequestVoteResponse
    lateinit var appendHandler: suspend (AppendEntriesRequest) -> AppendEntriesResponse

    /** Outgoing RequestVotes in send order; complete the deferred to release the response. */
    val pendingVotes = mutableListOf<Triple<NodeId, RequestVoteRequest, CompletableDeferred<Either<TransportError, RequestVoteResponse>>>>()

    override suspend fun sendRequestVote(
        targetNode: NodeId,
        request: RequestVoteRequest,
    ): Either<TransportError, RequestVoteResponse> {
        val gate = CompletableDeferred<Either<TransportError, RequestVoteResponse>>()
        pendingVotes += Triple(targetNode, request, gate)
        return gate.await()
    }

    override suspend fun sendAppendEntries(
        targetNode: NodeId,
        request: AppendEntriesRequest,
    ): Either<TransportError, AppendEntriesResponse> = TransportError.NodeUnreachable(targetNode).left()

    override fun onRequestVote(handler: suspend (RequestVoteRequest) -> RequestVoteResponse) {
        voteHandler = handler
    }

    override fun onAppendEntries(handler: suspend (AppendEntriesRequest) -> AppendEntriesResponse) {
        appendHandler = handler
    }

    override suspend fun start(): Either<TransportError, Unit> = Unit.right()

    override suspend fun stop(): Either<TransportError, Unit> = Unit.right()
}

private fun newNode(
    self: NodeId,
    all: Set<NodeId>,
    transport: RaftTransport,
    storage: StateStorage,
    scope: CoroutineScope,
) = RaftNode(config(self, all), storage, InMemoryLogStorage(), SimpleStateMachine(), transport, scope)

@OptIn(ExperimentalCoroutinesApi::class)
class ElectionSafetyTest :
    FunSpec({
        // Bug A: RaftNode.kt start() ends with becomeFollower(currentTerm) (line ~138), which clears
        // the votedFor that was just loaded from durable storage (line ~312).
        test("A: a vote granted in term T survives a restart (no second vote in T)") {
            // Unconfined: the un-awaited persistence launches in becomeFollower run inline, so the
            // durable state really is (T, X) before the restart (see test D for why this matters).
            val storage = InMemoryStateStorage()
            val scope = CoroutineScope(Dispatchers.Unconfined)
            try {
                val t1 = ControlledTransport()
                val node1 = newNode(b, setOf(a, b, c), t1, storage, scope)
                node1.start()
                t1.voteHandler(voteRequest(x, 5)).voteGranted shouldBe true
                storage.load().getOrNull()!!.votedFor shouldBe x.some()
                node1.stop()

                // Restart on the same durable storage.
                val t2 = ControlledTransport()
                val node2 = newNode(b, setOf(a, b, c), t2, storage, scope)
                node2.start()
                node2.getCurrentTerm() shouldBe term(5)

                // Correct Raft: already voted for X in term 5, so Y must be denied.
                t2.voteHandler(voteRequest(y, 5)).voteGranted shouldBe false
            } finally {
                scope.cancel()
            }
        }

        // Same as A, but with the post-grant durable state seeded directly, isolating start().
        test("A2: restart from durable (term 5, votedFor X) denies a different candidate in term 5") {
            val storage = InMemoryStateStorage(term(5), x.some())
            val scope = CoroutineScope(Dispatchers.Unconfined)
            try {
                val transport = ControlledTransport()
                newNode(b, setOf(a, b, c), transport, storage, scope).start()
                transport.voteHandler(voteRequest(y, 5)).voteGranted shouldBe false
            } finally {
                scope.cancel()
            }
        }

        // Bug B: startElection (lines ~395-438) counts the response batch without checking that the
        // node is still a Candidate in the election's term.
        test("B: a stale RequestVote batch must not make a node leader after it moved to a newer term") {
            runTest {
                val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
                try {
                    val transport = ControlledTransport()
                    val node = newNode(b, setOf(a, b, c), transport, InMemoryStateStorage(), scope)
                    node.start()
                    runCurrent()

                    // Election timeout fires: B becomes candidate in term 1; both RequestVotes are held.
                    advanceTimeBy(TIMEOUT_MS + 2)
                    runCurrent()
                    node.getState() shouldBe NodeState.Candidate
                    node.getCurrentTerm() shouldBe term(1)
                    transport.pendingVotes.size shouldBe 2

                    // C (candidate in term 2) asks B; B steps down to term 2 and votes for C.
                    val grant = transport.voteHandler(voteRequest(c, 2))
                    grant.voteGranted shouldBe true
                    node.getCurrentTerm() shouldBe term(2)
                    node.getState() shouldBe NodeState.Follower

                    // Now B's late term-1 batch completes: C granted term 1, A is unreachable.
                    for ((target, _, gate) in transport.pendingVotes) {
                        gate.complete(
                            if (target == c) {
                                RequestVoteResponse(term(1), voteGranted = true).right()
                            } else {
                                TransportError.NodeUnreachable(target).left()
                            },
                        )
                    }
                    runCurrent()

                    // B voted for C in term 2; it must not become leader of term 2 from a term-1 election.
                    node.getState() shouldBe NodeState.Follower
                } finally {
                    scope.cancel()
                }
            }
        }

        // Quirk (i): AppendEntries handling calls becomeFollower(term) for a same-term candidate
        // (line ~274 -> ~312), clearing its self-vote. Alloy found this harmless at 3 nodes, but it
        // does allow a second vote in the same term.
        test("C: a candidate that steps down on a same-term AppendEntries still denies another candidate in that term") {
            runTest {
                val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
                try {
                    val transport = ControlledTransport()
                    val node = newNode(b, setOf(a, b, c), transport, InMemoryStateStorage(), scope)
                    node.start()
                    runCurrent()
                    advanceTimeBy(TIMEOUT_MS + 2)
                    runCurrent()
                    node.getState() shouldBe NodeState.Candidate
                    node.getCurrentTerm() shouldBe term(1)

                    // Leader A of term 1 sends a heartbeat; B steps down but already voted for itself in term 1.
                    transport.appendHandler(heartbeat(a, 1)).success shouldBe true
                    node.getState() shouldBe NodeState.Follower

                    transport.voteHandler(voteRequest(c, 1)).voteGranted shouldBe false
                } finally {
                    scope.cancel()
                }
            }
        }

        // Extra finding D: becomeFollower persists (term, none) in an un-awaited scope.launch, which can
        // run AFTER handleRequestVote's updateVotedFor(X) and overwrite the vote on durable storage.
        test("D: durable votedFor is X after granting a vote in a newer term, once pending work has run") {
            runTest {
                val storage = InMemoryStateStorage()
                val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
                try {
                    val transport = ControlledTransport()
                    newNode(b, setOf(a, b, c), transport, storage, scope).start()
                    runCurrent()
                    transport.voteHandler(voteRequest(x, 5)).voteGranted shouldBe true
                    runCurrent()
                    storage.load().getOrNull()!!.votedFor shouldBe x.some()
                } finally {
                    scope.cancel()
                }
            }
        }
    })
