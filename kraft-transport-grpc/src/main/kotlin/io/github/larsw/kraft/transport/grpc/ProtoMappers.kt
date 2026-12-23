package io.github.larsw.kraft.transport.grpc

import arrow.core.Either
import arrow.core.raise.either
import com.google.protobuf.ByteString
import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.transport.grpc.proto.AppendEntriesRequest as ProtoAppendEntriesRequest
import io.github.larsw.kraft.transport.grpc.proto.AppendEntriesResponse as ProtoAppendEntriesResponse
import io.github.larsw.kraft.transport.grpc.proto.LogEntry as ProtoLogEntry
import io.github.larsw.kraft.transport.grpc.proto.RequestVoteRequest as ProtoRequestVoteRequest
import io.github.larsw.kraft.transport.grpc.proto.RequestVoteResponse as ProtoRequestVoteResponse

/**
 * Errors that can occur during protocol buffer conversion.
 */
sealed class ProtoConversionError : Error() {
    data class InvalidNodeId(
        val value: String,
        override val cause: Throwable? = null,
    ) : ProtoConversionError() {
        override val message: String = "Invalid node ID: $value"
    }

    data class InvalidTerm(
        val value: Long,
    ) : ProtoConversionError() {
        override val message: String = "Invalid term: $value"
    }

    data class InvalidLogIndex(
        val value: Long,
    ) : ProtoConversionError() {
        override val message: String = "Invalid log index: $value"
    }

    data class MissingField(
        val fieldName: String,
    ) : ProtoConversionError() {
        override val message: String = "Missing required field: $fieldName"
    }
}

/**
 * Converts a Kraft RequestVoteRequest to a Protocol Buffer message.
 */
fun RequestVoteRequest.toProto(): ProtoRequestVoteRequest =
    ProtoRequestVoteRequest
        .newBuilder()
        .setTerm(term.value)
        .setCandidateId(candidateId.stringValue)
        .setLastLogIndex(lastLogIndex.value)
        .setLastLogTerm(lastLogTerm.value)
        .build()

/**
 * Converts a Protocol Buffer RequestVoteRequest to a Kraft RequestVoteRequest.
 */
fun ProtoRequestVoteRequest.toKraft(): Either<ProtoConversionError, RequestVoteRequest> =
    either {
        RequestVoteRequest(
            term = Term.of(term).mapLeft { ProtoConversionError.InvalidTerm(term) }.bind(),
            candidateId = NodeId.of(candidateId).mapLeft { ProtoConversionError.InvalidNodeId(candidateId) }.bind(),
            lastLogIndex = LogIndex.of(lastLogIndex).mapLeft { ProtoConversionError.InvalidLogIndex(lastLogIndex) }.bind(),
            lastLogTerm = Term.of(lastLogTerm).mapLeft { ProtoConversionError.InvalidTerm(lastLogTerm) }.bind(),
        )
    }

/**
 * Converts a Kraft RequestVoteResponse to a Protocol Buffer message.
 */
fun RequestVoteResponse.toProto(): ProtoRequestVoteResponse =
    ProtoRequestVoteResponse
        .newBuilder()
        .setTerm(term.value)
        .setVoteGranted(voteGranted)
        .build()

/**
 * Converts a Protocol Buffer RequestVoteResponse to a Kraft RequestVoteResponse.
 */
fun ProtoRequestVoteResponse.toKraft(): Either<ProtoConversionError, RequestVoteResponse> =
    either {
        RequestVoteResponse(
            term = Term.of(term).mapLeft { ProtoConversionError.InvalidTerm(term) }.bind(),
            voteGranted = voteGranted,
        )
    }

/**
 * Converts a Kraft AppendEntriesRequest to a Protocol Buffer message.
 */
fun AppendEntriesRequest.toProto(): ProtoAppendEntriesRequest =
    ProtoAppendEntriesRequest
        .newBuilder()
        .setTerm(term.value)
        .setLeaderId(leaderId.stringValue)
        .setPrevLogIndex(prevLogIndex.value)
        .setPrevLogTerm(prevLogTerm.value)
        .addAllEntries(entries.map { it.toProto() })
        .setLeaderCommit(leaderCommit.value)
        .build()

/**
 * Converts a Protocol Buffer AppendEntriesRequest to a Kraft AppendEntriesRequest.
 */
fun ProtoAppendEntriesRequest.toKraft(): Either<ProtoConversionError, AppendEntriesRequest> =
    either {
        AppendEntriesRequest(
            term = Term.of(term).mapLeft { ProtoConversionError.InvalidTerm(term) }.bind(),
            leaderId = NodeId.of(leaderId).mapLeft { ProtoConversionError.InvalidNodeId(leaderId) }.bind(),
            prevLogIndex = LogIndex.of(prevLogIndex).mapLeft { ProtoConversionError.InvalidLogIndex(prevLogIndex) }.bind(),
            prevLogTerm = Term.of(prevLogTerm).mapLeft { ProtoConversionError.InvalidTerm(prevLogTerm) }.bind(),
            entries = entriesList.map { it.toKraft().bind() },
            leaderCommit = LogIndex.of(leaderCommit).mapLeft { ProtoConversionError.InvalidLogIndex(leaderCommit) }.bind(),
        )
    }

/**
 * Converts a Kraft AppendEntriesResponse to a Protocol Buffer message.
 */
fun AppendEntriesResponse.toProto(): ProtoAppendEntriesResponse =
    ProtoAppendEntriesResponse
        .newBuilder()
        .setTerm(term.value)
        .setSuccess(success)
        .setMatchIndex(matchIndex.value)
        .build()

/**
 * Converts a Protocol Buffer AppendEntriesResponse to a Kraft AppendEntriesResponse.
 */
fun ProtoAppendEntriesResponse.toKraft(): Either<ProtoConversionError, AppendEntriesResponse> =
    either {
        AppendEntriesResponse(
            term = Term.of(term).mapLeft { ProtoConversionError.InvalidTerm(term) }.bind(),
            success = success,
            matchIndex = LogIndex.of(matchIndex).mapLeft { ProtoConversionError.InvalidLogIndex(matchIndex) }.bind(),
        )
    }

/**
 * Converts a Kraft LogEntry to a Protocol Buffer message.
 */
fun LogEntry.toProto(): ProtoLogEntry =
    ProtoLogEntry
        .newBuilder()
        .setTerm(term.value)
        .setIndex(index.value)
        .setCommand(ByteString.copyFrom(command))
        .build()

/**
 * Converts a Protocol Buffer LogEntry to a Kraft LogEntry.
 */
fun ProtoLogEntry.toKraft(): Either<ProtoConversionError, LogEntry> =
    either {
        LogEntry(
            term = Term.of(term).mapLeft { ProtoConversionError.InvalidTerm(term) }.bind(),
            index = LogIndex.of(index).mapLeft { ProtoConversionError.InvalidLogIndex(index) }.bind(),
            command = command.toByteArray(),
        )
    }
