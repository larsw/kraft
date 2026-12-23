package io.github.larsw.kraft.grpc

import io.github.larsw.kraft.spi.NodeId
import io.github.larsw.kraft.spi.transport.RaftTransportFactory
import io.github.larsw.kraft.transport.grpc.GrpcAddress
import io.github.larsw.kraft.transport.grpc.GrpcRaftTransport
import io.github.larsw.kraft.transport.grpc.GrpcTransportConfig
import io.github.larsw.kraft.transport.grpc.GrpcTransportConfigError
import io.github.larsw.kraft.transport.grpc.GrpcTransportProperties
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import java.net.ServerSocket
import java.util.ServiceConfigurationError

private val valid =
    mapOf(
        GrpcTransportProperties.NODE_ID to "node-1",
        GrpcTransportProperties.PORT to "50051",
        GrpcTransportProperties.PEERS to "node-2=localhost:50052, node-3=[::1]:50053",
    )

private fun nodeId(value: String) = NodeId.of(value).shouldBeRight()

private suspend fun withProperties(
    properties: Map<String, String>,
    block: suspend () -> Unit,
) {
    val previous = properties.mapValues { (key, value) -> System.setProperty(key, value) }
    try {
        block()
    } finally {
        previous.forEach { (key, value) ->
            if (value == null) System.clearProperty(key) else System.setProperty(key, value)
        }
    }
}

class GrpcTransportPropertiesTest :
    FunSpec({
        test("load should read all properties") {
            val properties = valid + (GrpcTransportProperties.HOST to "127.0.0.1")

            GrpcTransportProperties.load(properties::get).shouldBeRight() shouldBe
                GrpcTransportConfig(
                    nodeId = nodeId("node-1"),
                    host = "127.0.0.1",
                    port = 50051,
                    peerAddresses =
                        mapOf(
                            nodeId("node-2") to GrpcAddress("localhost", 50052),
                            nodeId("node-3") to GrpcAddress("[::1]", 50053),
                        ),
                )
        }

        test("load should use the default host and accept empty peers") {
            val config =
                GrpcTransportProperties.load((valid + (GrpcTransportProperties.PEERS to ""))::get).shouldBeRight()

            config.host shouldBe "0.0.0.0"
            config.peerAddresses shouldBe emptyMap()
        }

        valid.keys.forEach { property ->
            test("load should reject missing $property") {
                GrpcTransportProperties.load((valid - property)::get).shouldBeLeft() shouldBe
                    GrpcTransportConfigError.MissingProperty(property)
            }
        }

        listOf(
            GrpcTransportProperties.NODE_ID to " ",
            GrpcTransportProperties.PORT to "abc",
            GrpcTransportProperties.PORT to "65536",
            GrpcTransportProperties.PEERS to "node-2",
            GrpcTransportProperties.PEERS to "node-2=localhost",
            GrpcTransportProperties.PEERS to "node-2=:50052",
            GrpcTransportProperties.PEERS to "node-2=localhost:abc",
            GrpcTransportProperties.PEERS to "=localhost:50052",
            GrpcTransportProperties.PEERS to "node-2=a:1,node-2=b:2",
        ).forEach { (property, value) ->
            test("load should reject '$value' for $property") {
                GrpcTransportProperties.load((valid + (property to value))::get).shouldBeLeft() shouldBe
                    GrpcTransportConfigError.InvalidProperty(property, value)
            }
        }

        test("RaftTransportFactory should create a working gRPC transport") {
            val port = ServerSocket(0).use { it.localPort }
            withProperties(valid + (GrpcTransportProperties.PORT to "$port")) {
                val transport = RaftTransportFactory().createTransport()

                transport.shouldBeInstanceOf<GrpcRaftTransport>()
                try {
                    transport.start().shouldBeRight()
                } finally {
                    transport.stop().shouldBeRight()
                }
            }
        }

        test("RaftTransportFactory should report missing configuration") {
            val error = shouldThrow<ServiceConfigurationError> { RaftTransportFactory().createTransport() }

            error.cause?.message shouldContain GrpcTransportProperties.NODE_ID
        }
    })
