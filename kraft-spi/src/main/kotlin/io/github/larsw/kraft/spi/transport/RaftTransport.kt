package io.github.larsw.kraft.spi.transport

import arrow.core.Either
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse

/**
 * Errors that can occur during transport operations.
 */
sealed class TransportError : Error() {
    data class NetworkError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : TransportError() {
        override val message: String get() = errorMessage
    }

    data class TimeoutError(
        val errorMessage: String,
    ) : TransportError() {
        override val message: String get() = errorMessage
    }

    data class NodeUnreachable(
        val nodeId: NodeId,
    ) : TransportError() {
        override val message: String = "Node unreachable: ${nodeId.stringValue}"
    }

    data class SerializationError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : TransportError() {
        override val message: String get() = errorMessage
    }
}

/**
 * Interface for network transport between Raft nodes.
 *
 * Implementations of this interface handle the actual network communication
 * between nodes in the Raft cluster.
 */
interface RaftTransport {
    /**
     * Sends a RequestVote RPC to another node.
     *
     * @param targetNode The node to send the request to
     * @param request The RequestVote request
     * @return Either a transport error or the response
     */
    suspend fun sendRequestVote(
        targetNode: NodeId,
        request: RequestVoteRequest,
    ): Either<TransportError, RequestVoteResponse>

    /**
     * Sends an AppendEntries RPC to another node.
     *
     * @param targetNode The node to send the request to
     * @param request The AppendEntries request
     * @return Either a transport error or the response
     */
    suspend fun sendAppendEntries(
        targetNode: NodeId,
        request: AppendEntriesRequest,
    ): Either<TransportError, AppendEntriesResponse>

    /**
     * Registers a handler for incoming RequestVote RPCs.
     *
     * @param handler The handler function to process incoming requests
     */
    fun onRequestVote(handler: suspend (RequestVoteRequest) -> RequestVoteResponse)

    /**
     * Registers a handler for incoming AppendEntries RPCs.
     *
     * @param handler The handler function to process incoming requests
     */
    fun onAppendEntries(handler: suspend (AppendEntriesRequest) -> AppendEntriesResponse)

    /**
     * Starts the transport layer.
     *
     * @return Either an error or Unit on success
     */
    suspend fun start(): Either<TransportError, Unit>

    /**
     * Stops the transport layer.
     *
     * @return Either an error or Unit on success
     */
    suspend fun stop(): Either<TransportError, Unit>
}
