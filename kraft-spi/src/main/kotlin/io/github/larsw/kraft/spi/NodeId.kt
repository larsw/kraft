package io.github.larsw.kraft.spi

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure

/**
 * Unique identifier for a Raft node in the cluster.
 *
 * @property stringValue The unique string identifier for the node
 */
@JvmInline
value class NodeId private constructor(
    val stringValue: String,
) {
    companion object {
        fun of(value: String): Either<NodeIdError, NodeId> =
            either {
                ensure(value.isNotBlank()) { NodeIdError.BlankValue() }
                NodeId(value)
            }
    }
}

/**
 * Errors that can occur when creating a NodeId.
 */
sealed class NodeIdError : Error() {
    class BlankValue : NodeIdError() {
        override val message: String = "NodeId value must not be blank"
    }
}
