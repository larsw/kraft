package io.github.larsw.kraft.spi.transport

import java.nio.file.ProviderNotFoundException
import java.util.ServiceLoader

class RaftTransportFactory {
    private val serviceLoader: ServiceLoader<RaftTransport> = ServiceLoader.load(RaftTransport::class.java)

    fun createTransport(): RaftTransport {
        val transports = serviceLoader.toList()
        if (transports.isEmpty()) {
            throw ProviderNotFoundException(
                "No RaftTransport implementation found. Make sure to include a transport implementation in the classpath.",
            )
        }
        if (transports.size > 1) {
            throw IllegalStateException(
                "Multiple RaftTransport implementations found: ${transports.map {
                    it::class.java.name
                }}. Only one implementation should be present.",
            )
        }
        return transports.first()
    }
}
