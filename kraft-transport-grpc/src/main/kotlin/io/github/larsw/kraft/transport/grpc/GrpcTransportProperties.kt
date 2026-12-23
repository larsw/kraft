package io.github.larsw.kraft.transport.grpc

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import io.github.larsw.kraft.spi.NodeId

/**
 * Names of the system properties that configure a [GrpcRaftTransport] created without an
 * explicit [GrpcTransportConfig], for example through `RaftTransportFactory`.
 */
object GrpcTransportProperties {
    /** Identifier of this node. Required. */
    const val NODE_ID = "kraft.transport.grpc.node-id"

    /** Host this node listens on. Optional. */
    const val HOST = "kraft.transport.grpc.host"

    /** Port this node listens on. Required. */
    const val PORT = "kraft.transport.grpc.port"

    /** Peers as `nodeId=host:port`, separated by commas. Required, but may be empty. */
    const val PEERS = "kraft.transport.grpc.peers"

    /**
     * Reads a [GrpcTransportConfig] using [lookup], which defaults to the system properties.
     */
    fun load(lookup: (String) -> String? = System::getProperty): Either<GrpcTransportConfigError, GrpcTransportConfig> =
        either {
            val config =
                GrpcTransportConfig(
                    nodeId = parseNodeId(NODE_ID, required(NODE_ID, lookup)),
                    port = parsePort(PORT, required(PORT, lookup)),
                    peerAddresses = parsePeers(required(PEERS, lookup)),
                )
            lookup(HOST)?.let { config.copy(host = it) } ?: config
        }

    private fun Raise<GrpcTransportConfigError>.required(
        property: String,
        lookup: (String) -> String?,
    ): String = ensureNotNull(lookup(property)) { GrpcTransportConfigError.MissingProperty(property) }

    private fun Raise<GrpcTransportConfigError>.parseNodeId(
        property: String,
        value: String,
        text: String = value,
    ): NodeId =
        NodeId
            .of(text.trim())
            .mapLeft { GrpcTransportConfigError.InvalidProperty(property, value) }
            .bind()

    private fun Raise<GrpcTransportConfigError>.parsePort(
        property: String,
        value: String,
        text: String = value,
    ): Int =
        ensureNotNull(text.trim().toIntOrNull()?.takeIf { it in 1..65535 }) {
            GrpcTransportConfigError.InvalidProperty(property, value)
        }

    private fun Raise<GrpcTransportConfigError>.parsePeers(value: String): Map<NodeId, GrpcAddress> {
        if (value.isBlank()) return emptyMap()
        val peers =
            value.split(',').map { peer ->
                val address = peer.substringAfter('=', "")
                val host = address.substringBeforeLast(':', "").trim()
                ensure(host.isNotEmpty()) { GrpcTransportConfigError.InvalidProperty(PEERS, value) }
                parseNodeId(PEERS, value, peer.substringBefore('=')) to
                    GrpcAddress(host, parsePort(PEERS, value, address.substringAfterLast(':')))
            }
        return peers.toMap().also {
            ensure(it.size == peers.size) { GrpcTransportConfigError.InvalidProperty(PEERS, value) }
        }
    }
}

/**
 * Errors that can occur when reading a [GrpcTransportConfig] from properties.
 */
sealed class GrpcTransportConfigError : Error() {
    data class MissingProperty(
        val property: String,
    ) : GrpcTransportConfigError() {
        override val message: String = "Missing required property '$property'"
    }

    data class InvalidProperty(
        val property: String,
        val value: String,
    ) : GrpcTransportConfigError() {
        override val message: String = "Invalid value '$value' for property '$property'"
    }
}
