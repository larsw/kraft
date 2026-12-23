package io.github.larsw.kraft.transport.grpc

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.rpc.AppendEntriesRequest
import io.github.larsw.kraft.spi.rpc.AppendEntriesResponse
import io.github.larsw.kraft.spi.rpc.RequestVoteRequest
import io.github.larsw.kraft.spi.rpc.RequestVoteResponse
import io.github.larsw.kraft.spi.transport.RaftTransport
import io.github.larsw.kraft.spi.transport.TransportError
import io.github.larsw.kraft.transport.grpc.proto.RaftServiceGrpc
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Server
import io.grpc.ServerBuilder
import io.grpc.StatusException
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Configuration for a gRPC transport node.
 *
 * @property nodeId The identifier of this node
 * @property host The host this node listens on
 * @property port The port this node listens on
 * @property peerAddresses Map of node IDs to their gRPC addresses
 * @property requestTimeout Timeout for RPC requests
 * @property shutdownTimeout Timeout for graceful shutdown
 */
data class GrpcTransportConfig(
    val nodeId: NodeId,
    val host: String = "0.0.0.0",
    val port: Int,
    val peerAddresses: Map<NodeId, GrpcAddress>,
    val requestTimeout: Duration = 5.seconds,
    val shutdownTimeout: Duration = 10.seconds,
)

/**
 * gRPC address for a peer node.
 *
 * @property host The host address
 * @property port The port number
 */
data class GrpcAddress(
    val host: String,
    val port: Int,
) {
    override fun toString(): String = "$host:$port"
}

/**
 * gRPC-based implementation of RaftTransport.
 *
 * This implementation uses gRPC for network communication between Raft nodes.
 * It provides both client and server functionality for the Raft RPC protocol.
 *
 * @property config The configuration for this transport
 */
class GrpcRaftTransport(
    private val config: GrpcTransportConfig,
) : RaftTransport {
    /**
     * Creates a transport configured from the system properties in [GrpcTransportProperties].
     *
     * `ServiceLoader`, and therefore `RaftTransportFactory`, requires this constructor.
     *
     * @throws IllegalStateException if a property is missing or invalid
     */
    constructor() : this(
        GrpcTransportProperties.load().getOrElse { throw IllegalStateException(it.message, it) },
    )

    private val logger = LoggerFactory.getLogger(GrpcRaftTransport::class.java)

    private var server: Server? = null
    private val channels = mutableMapOf<NodeId, ManagedChannel>()
    private val stubs = mutableMapOf<NodeId, RaftServiceGrpc.RaftServiceBlockingStub>()
    private val mutex = Mutex()
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var requestVoteHandler: (suspend (RequestVoteRequest) -> RequestVoteResponse)? = null
    private var appendEntriesHandler: (suspend (AppendEntriesRequest) -> AppendEntriesResponse)? = null

    override suspend fun sendRequestVote(
        targetNode: NodeId,
        request: RequestVoteRequest,
    ): Either<TransportError, RequestVoteResponse> =
        either {
            logger.debug("Sending RequestVote to {} for term {}", targetNode.stringValue, request.term.value)

            val stub = getOrCreateStub(targetNode).bind()
            val protoRequest = request.toProto()

            try {
                val protoResponse =
                    stub
                        .withDeadlineAfter(config.requestTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                        .requestVote(protoRequest)

                protoResponse
                    .toKraft()
                    .mapLeft { error ->
                        TransportError.SerializationError(
                            "Failed to convert response from proto: ${error.message}",
                            error,
                        )
                    }.bind()
            } catch (e: StatusException) {
                logger.warn("RequestVote RPC failed to {}: {}", targetNode.stringValue, e.status, e)
                raise(TransportError.NetworkError("gRPC call failed: ${e.status}", e))
            } catch (e: Exception) {
                logger.error("Unexpected error during RequestVote to {}", targetNode.stringValue, e)
                raise(TransportError.NetworkError("Unexpected error: ${e.message}", e))
            }
        }

    override suspend fun sendAppendEntries(
        targetNode: NodeId,
        request: AppendEntriesRequest,
    ): Either<TransportError, AppendEntriesResponse> =
        either {
            logger.debug(
                "Sending AppendEntries to {} for term {} with {} entries",
                targetNode.stringValue,
                request.term.value,
                request.entries.size,
            )

            val stub = getOrCreateStub(targetNode).bind()
            val protoRequest = request.toProto()

            try {
                val protoResponse =
                    stub
                        .withDeadlineAfter(config.requestTimeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                        .appendEntries(protoRequest)

                protoResponse
                    .toKraft()
                    .mapLeft { error ->
                        TransportError.SerializationError(
                            "Failed to convert response from proto: ${error.message}",
                            error,
                        )
                    }.bind()
            } catch (e: StatusException) {
                logger.warn("AppendEntries RPC failed to {}: {}", targetNode.stringValue, e.status, e)
                raise(TransportError.NetworkError("gRPC call failed: ${e.status}", e))
            } catch (e: Exception) {
                logger.error("Unexpected error during AppendEntries to {}", targetNode.stringValue, e)
                raise(TransportError.NetworkError("Unexpected error: ${e.message}", e))
            }
        }

    override fun onRequestVote(handler: suspend (RequestVoteRequest) -> RequestVoteResponse) {
        requestVoteHandler = handler
    }

    override fun onAppendEntries(handler: suspend (AppendEntriesRequest) -> AppendEntriesResponse) {
        appendEntriesHandler = handler
    }

    override suspend fun start(): Either<TransportError, Unit> =
        either {
            mutex.withLock {
                if (server != null) {
                    logger.warn("Transport already started")
                    return@either
                }

                logger.info("Starting gRPC transport on {}:{}", config.host, config.port)

                try {
                    server =
                        ServerBuilder
                            .forPort(config.port)
                            .addService(RaftServiceImpl())
                            .build()
                            .start()

                    logger.info("gRPC server started successfully on port {}", config.port)
                } catch (e: Exception) {
                    logger.error("Failed to start gRPC server", e)
                    raise(TransportError.NetworkError("Failed to start server: ${e.message}", e))
                }
            }
        }

    override suspend fun stop(): Either<TransportError, Unit> =
        either {
            mutex.withLock {
                logger.info("Stopping gRPC transport")

                // Shutdown server
                server?.let {
                    try {
                        it.shutdown()
                        if (!it.awaitTermination(config.shutdownTimeout.inWholeSeconds, TimeUnit.SECONDS)) {
                            logger.warn("Server did not terminate gracefully, forcing shutdown")
                            it.shutdownNow()
                        }
                        server = null
                    } catch (e: Exception) {
                        logger.error("Error shutting down server", e)
                        raise(TransportError.NetworkError("Failed to stop server: ${e.message}", e))
                    }
                }

                // Shutdown all client channels
                channels.values.forEach { channel ->
                    try {
                        channel.shutdown()
                        if (!channel.awaitTermination(config.shutdownTimeout.inWholeSeconds, TimeUnit.SECONDS)) {
                            logger.warn("Channel did not terminate gracefully, forcing shutdown")
                            channel.shutdownNow()
                        }
                    } catch (e: Exception) {
                        logger.warn("Error shutting down channel", e)
                    }
                }
                channels.clear()
                stubs.clear()

                logger.info("gRPC transport stopped")
            }
        }

    private suspend fun getOrCreateStub(nodeId: NodeId): Either<TransportError, RaftServiceGrpc.RaftServiceBlockingStub> =
        either {
            mutex.withLock {
                val existing = stubs[nodeId]
                if (existing != null) return@withLock existing

                val address = config.peerAddresses[nodeId] ?: raise(TransportError.NodeUnreachable(nodeId))
                logger.debug("Creating gRPC channel to {} at {}", nodeId.stringValue, address)

                val channel =
                    ManagedChannelBuilder
                        .forAddress(address.host, address.port)
                        .usePlaintext()
                        .build()

                channels[nodeId] = channel
                val stub = RaftServiceGrpc.newBlockingStub(channel)
                stubs[nodeId] = stub
                stub
            }
        }

    /**
     * Implementation of the gRPC service for handling incoming RPC requests.
     */
    private inner class RaftServiceImpl : RaftServiceGrpc.RaftServiceImplBase() {
        override fun requestVote(
            request: io.github.larsw.kraft.transport.grpc.proto.RequestVoteRequest,
            responseObserver: StreamObserver<io.github.larsw.kraft.transport.grpc.proto.RequestVoteResponse>,
        ) {
            val handler = requestVoteHandler
            if (handler == null) {
                responseObserver.onError(IllegalStateException("RequestVote handler not registered"))
                return
            }
            serverScope.launch {
                try {
                    val kraftRequest =
                        request.toKraft().getOrElse { error ->
                            logger.error("Failed to convert RequestVote from proto: {}", error.message)
                            throw IllegalArgumentException("Invalid request: ${error.message}")
                        }
                    val kraftResponse = handler(kraftRequest)
                    responseObserver.onNext(kraftResponse.toProto())
                    responseObserver.onCompleted()
                } catch (t: Throwable) {
                    responseObserver.onError(t)
                }
            }
        }

        override fun appendEntries(
            request: io.github.larsw.kraft.transport.grpc.proto.AppendEntriesRequest,
            responseObserver: StreamObserver<io.github.larsw.kraft.transport.grpc.proto.AppendEntriesResponse>,
        ) {
            val handler = appendEntriesHandler
            if (handler == null) {
                responseObserver.onError(IllegalStateException("AppendEntries handler not registered"))
                return
            }
            serverScope.launch {
                try {
                    val kraftRequest =
                        request.toKraft().getOrElse { error ->
                            logger.error("Failed to convert AppendEntries from proto: {}", error.message)
                            throw IllegalArgumentException("Invalid request: ${error.message}")
                        }
                    val kraftResponse = handler(kraftRequest)
                    responseObserver.onNext(kraftResponse.toProto())
                    responseObserver.onCompleted()
                } catch (t: Throwable) {
                    responseObserver.onError(t)
                }
            }
        }
    }
}
