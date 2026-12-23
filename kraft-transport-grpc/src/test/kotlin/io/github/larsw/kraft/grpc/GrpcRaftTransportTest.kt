package io.github.larsw.kraft.grpc

import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.spi.transport.TransportError
import io.github.larsw.kraft.transport.grpc.GrpcAddress
import io.github.larsw.kraft.transport.grpc.GrpcRaftTransport
import io.github.larsw.kraft.transport.grpc.GrpcTransportConfig
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.assertions.arrow.core.shouldNotBeLeft
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

class GrpcRaftTransportTest :
    FunSpec({
        test("should send and receive RequestVote RPC") {
            val node1Id = NodeId.of("node-1").getOrNull()!!
            val node2Id = NodeId.of("node-2").getOrNull()!!

            val node1Config =
                GrpcTransportConfig(
                    nodeId = node1Id,
                    port = 50051,
                    peerAddresses = mapOf(node2Id to GrpcAddress("localhost", 50052)),
                )

            val node2Config =
                GrpcTransportConfig(
                    nodeId = node2Id,
                    port = 50052,
                    peerAddresses = mapOf(node1Id to GrpcAddress("localhost", 50051)),
                )

            val transport1 = GrpcRaftTransport(node1Config)
            val transport2 = GrpcRaftTransport(node2Config)

            try {
                // Register handler on node2
                transport2.onRequestVote { request ->
                    RequestVoteResponse(
                        term = request.term,
                        voteGranted = true,
                    )
                }

                // Start both transports
                transport1.start().shouldBeRight()
                transport2.start().shouldBeRight()

                // Give servers time to start
                delay(100.milliseconds)

                // Send RequestVote from node1 to node2
                val request =
                    RequestVoteRequest(
                        term = Term.of(1).getOrNull()!!,
                        candidateId = node1Id,
                        lastLogIndex = LogIndex.ZERO,
                        lastLogTerm = Term.ZERO,
                    )

                val result = transport1.sendRequestVote(node2Id, request)

                result.onRight { response ->
                    response.term shouldBe Term.of(1).getOrNull()!!
                    response.voteGranted shouldBe true
                }
            } finally {
                transport1.stop()
                transport2.stop()
            }
        }

        test("should send and receive AppendEntries RPC") {
            val node1Id = NodeId.of("node-1").getOrNull()!!
            val node2Id = NodeId.of("node-2").getOrNull()!!

            val node1Config =
                GrpcTransportConfig(
                    nodeId = node1Id,
                    port = 50053,
                    peerAddresses = mapOf(node2Id to GrpcAddress("localhost", 50054)),
                )

            val node2Config =
                GrpcTransportConfig(
                    nodeId = node2Id,
                    port = 50054,
                    peerAddresses = mapOf(node1Id to GrpcAddress("localhost", 50053)),
                )

            val transport1 = GrpcRaftTransport(node1Config)
            val transport2 = GrpcRaftTransport(node2Config)

            try {
                // Register handler on node2
                transport2.onAppendEntries { request ->
                    AppendEntriesResponse(
                        term = request.term,
                        success = true,
                        matchIndex = request.prevLogIndex + request.entries.size.toLong(),
                    )
                }

                // Start both transports
                transport1.start().shouldBeRight()
                transport2.start().shouldBeRight()

                // Give servers time to start
                delay(100.milliseconds)

                // Send AppendEntries from node1 to node2
                val request =
                    AppendEntriesRequest(
                        term = Term.of(1).getOrNull()!!,
                        leaderId = node1Id,
                        prevLogIndex = LogIndex.ZERO,
                        prevLogTerm = Term.ZERO,
                        entries =
                            listOf(
                                LogEntry(
                                    term = Term.of(1).getOrNull()!!,
                                    index = LogIndex.ONE,
                                    command = byteArrayOf(1, 2, 3),
                                ),
                            ),
                        leaderCommit = LogIndex.ZERO,
                    )

                val result = transport1.sendAppendEntries(node2Id, request)

                result.onRight { response ->
                    response.term shouldBe Term.of(1).getOrNull()!!
                    response.success shouldBe true
                    response.matchIndex shouldBe LogIndex.ONE
                }
            } finally {
                transport1.stop()
                transport2.stop()
            }
        }

        test("should send heartbeat (empty AppendEntries)") {
            val node1Id = NodeId.of("node-1").getOrNull()!!
            val node2Id = NodeId.of("node-2").getOrNull()!!

            val node1Config =
                GrpcTransportConfig(
                    nodeId = node1Id,
                    port = 50055,
                    peerAddresses = mapOf(node2Id to GrpcAddress("localhost", 50056)),
                )

            val node2Config =
                GrpcTransportConfig(
                    nodeId = node2Id,
                    port = 50056,
                    peerAddresses = mapOf(node1Id to GrpcAddress("localhost", 50055)),
                )

            val transport1 = GrpcRaftTransport(node1Config)
            val transport2 = GrpcRaftTransport(node2Config)

            try {
                // Register handler on node2
                transport2.onAppendEntries { request ->
                    AppendEntriesResponse(
                        term = request.term,
                        success = true,
                        matchIndex = request.prevLogIndex,
                    )
                }

                // Start both transports
                transport1.start().shouldBeRight()
                transport2.start().shouldBeRight()

                // Give servers time to start
                delay(100.milliseconds)

                // Send heartbeat from node1 to node2
                val request =
                    AppendEntriesRequest(
                        term = Term.of(1).getOrNull()!!,
                        leaderId = node1Id,
                        prevLogIndex = LogIndex.of(5).getOrNull()!!,
                        prevLogTerm = Term.of(1).getOrNull()!!,
                        entries = emptyList(),
                        leaderCommit = LogIndex.of(5).getOrNull()!!,
                    )

                val result = transport1.sendAppendEntries(node2Id, request)

                result.onRight { response ->
                    response.term shouldBe Term.of(1).getOrNull()!!
                    response.success shouldBe true
                }
            } finally {
                transport1.stop()
                transport2.stop()
            }
        }
    })
