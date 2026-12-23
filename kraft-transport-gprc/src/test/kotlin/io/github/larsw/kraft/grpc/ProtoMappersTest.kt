package io.github.larsw.kraft.grpc

import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.transport.gprc.toKraft
import io.github.larsw.kraft.transport.gprc.toProto
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class ProtoMappersTest :
    FunSpec({
        context("RequestVoteRequest mapping") {
            test("should convert from Kraft to Proto and back") {
                val kraftRequest =
                    RequestVoteRequest(
                        term = Term.of(5).getOrNull()!!,
                        candidateId = NodeId.of("node-1").getOrNull()!!,
                        lastLogIndex = LogIndex.of(10).getOrNull()!!,
                        lastLogTerm = Term.of(3).getOrNull()!!,
                    )

                val proto = kraftRequest.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftRequest)
            }

            test("should set all fields correctly in proto") {
                val kraftRequest =
                    RequestVoteRequest(
                        term = Term.of(5).getOrNull()!!,
                        candidateId = NodeId.of("node-1").getOrNull()!!,
                        lastLogIndex = LogIndex.of(10).getOrNull()!!,
                        lastLogTerm = Term.of(3).getOrNull()!!,
                    )

                val proto = kraftRequest.toProto()

                proto.term shouldBe 5L
                proto.candidateId shouldBe "node-1"
                proto.lastLogIndex shouldBe 10L
                proto.lastLogTerm shouldBe 3L
            }
        }

        context("RequestVoteResponse mapping") {
            test("should convert from Kraft to Proto and back") {
                val kraftResponse =
                    RequestVoteResponse(
                        term = Term.of(5).getOrNull()!!,
                        voteGranted = true,
                    )

                val proto = kraftResponse.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftResponse)
            }
        }

        context("AppendEntriesRequest mapping") {
            test("should convert from Kraft to Proto and back with entries") {
                val kraftRequest =
                    AppendEntriesRequest(
                        term = Term.of(5).getOrNull()!!,
                        leaderId = NodeId.of("leader-1").getOrNull()!!,
                        prevLogIndex = LogIndex.of(10).getOrNull()!!,
                        prevLogTerm = Term.of(3).getOrNull()!!,
                        entries =
                            listOf(
                                LogEntry(
                                    term = Term.of(5).getOrNull()!!,
                                    index = LogIndex.of(11).getOrNull()!!,
                                    command = byteArrayOf(1, 2, 3),
                                ),
                            ),
                        leaderCommit = LogIndex.of(9).getOrNull()!!,
                    )

                val proto = kraftRequest.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftRequest)
            }

            test("should convert heartbeat (empty entries)") {
                val kraftRequest =
                    AppendEntriesRequest(
                        term = Term.of(5).getOrNull()!!,
                        leaderId = NodeId.of("leader-1").getOrNull()!!,
                        prevLogIndex = LogIndex.of(10).getOrNull()!!,
                        prevLogTerm = Term.of(3).getOrNull()!!,
                        entries = emptyList(),
                        leaderCommit = LogIndex.of(9).getOrNull()!!,
                    )

                val proto = kraftRequest.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftRequest)
            }
        }

        context("AppendEntriesResponse mapping") {
            test("should convert from Kraft to Proto and back") {
                val kraftResponse =
                    AppendEntriesResponse(
                        term = Term.of(5).getOrNull()!!,
                        success = true,
                        matchIndex = LogIndex.of(10).getOrNull()!!,
                    )

                val proto = kraftResponse.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftResponse)
            }
        }

        context("LogEntry mapping") {
            test("should convert from Kraft to Proto and back") {
                val kraftEntry =
                    LogEntry(
                        term = Term.of(5).getOrNull()!!,
                        index = LogIndex.of(11).getOrNull()!!,
                        command = byteArrayOf(1, 2, 3, 4, 5),
                    )

                val proto = kraftEntry.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftEntry)
            }

            test("should handle empty command") {
                val kraftEntry =
                    LogEntry(
                        term = Term.of(5).getOrNull()!!,
                        index = LogIndex.of(11).getOrNull()!!,
                        command = byteArrayOf(),
                    )

                val proto = kraftEntry.toProto()
                val converted = proto.toKraft()

                converted.shouldBeRight(kraftEntry)
            }
        }
    })
