package io.github.larsw.kraft.core

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import io.github.larsw.kraft.spi.NodeId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Configuration for a Raft node.
 *
 * @property nodeId The unique identifier for this node
 * @property clusterNodes The set of all nodes in the cluster (including this node)
 * @property electionTimeoutMin Minimum election timeout
 * @property electionTimeoutMax Maximum election timeout
 * @property heartbeatInterval Interval at which leader sends heartbeats
 * @property rpcTimeout Timeout for RPC calls
 */
@ConsistentCopyVisibility
data class RaftConfig internal constructor(
    val nodeId: NodeId,
    val clusterNodes: Set<NodeId>,
    val electionTimeoutMin: Duration,
    val electionTimeoutMax: Duration,
    val heartbeatInterval: Duration,
    val rpcTimeout: Duration,
) {
    /**
     * Returns the set of all other nodes in the cluster (excluding this node).
     */
    fun otherNodes(): Set<NodeId> = clusterNodes - nodeId

    /**
     * Returns the number of nodes required for a majority.
     */
    fun majority(): Int = (clusterNodes.size / 2) + 1

    companion object {
        /**
         * Creates a RaftConfig using a type-safe builder DSL.
         *
         * Example:
         * ```
         * val config = RaftConfig.build {
         *     nodeId = NodeId.of("node-1").bind()
         *     clusterNodes {
         *         add(NodeId.of("node-1").bind())
         *         add(NodeId.of("node-2").bind())
         *         add(NodeId.of("node-3").bind())
         *     }
         *     electionTimeout {
         *         min = 150.milliseconds
         *         max = 300.milliseconds
         *     }
         *     heartbeatInterval = 50.milliseconds
         *     rpcTimeout = 100.milliseconds
         * }
         * ```
         */
        fun build(block: RaftConfigBuilder.() -> Unit): Either<RaftConfigError, RaftConfig> =
            either {
                val builder = RaftConfigBuilder()
                builder.block()
                builder.build().bind()
            }

        /**
         * Legacy factory method for backward compatibility.
         */
        fun of(
            nodeId: NodeId,
            clusterNodes: Set<NodeId>,
            electionTimeoutMin: Duration = 150.milliseconds,
            electionTimeoutMax: Duration = 300.milliseconds,
            heartbeatInterval: Duration = 50.milliseconds,
            rpcTimeout: Duration = 100.milliseconds,
        ): Either<RaftConfigError, RaftConfig> =
            build {
                this.nodeId = nodeId
                this.clusterNodes = clusterNodes.toMutableSet()
                electionTimeout {
                    min = electionTimeoutMin
                    max = electionTimeoutMax
                }
                this.heartbeatInterval = heartbeatInterval
                this.rpcTimeout = rpcTimeout
            }
    }
}

/**
 * Builder for RaftConfig using a type-safe DSL.
 */
@RaftConfigDsl
class RaftConfigBuilder {
    var nodeId: NodeId? = null
    var clusterNodes: MutableSet<NodeId> = mutableSetOf()
    var electionTimeoutMin: Duration = 150.milliseconds
    var electionTimeoutMax: Duration = 300.milliseconds
    var heartbeatInterval: Duration = 50.milliseconds
    var rpcTimeout: Duration = 100.milliseconds

    /**
     * Configure cluster nodes using a DSL.
     */
    fun clusterNodes(block: ClusterNodesBuilder.() -> Unit) {
        val builder = ClusterNodesBuilder()
        builder.block()
        clusterNodes = builder.nodes
    }

    /**
     * Configure election timeout range using a DSL.
     */
    fun electionTimeout(block: ElectionTimeoutBuilder.() -> Unit) {
        val builder = ElectionTimeoutBuilder()
        builder.block()
        electionTimeoutMin = builder.min
        electionTimeoutMax = builder.max
    }

    internal fun build(): Either<RaftConfigError, RaftConfig> =
        either {
            val id = nodeId ?: raise(RaftConfigError.MissingNodeId)
            val nodes = clusterNodes.toSet()

            ensure(nodes.contains(id)) { RaftConfigError.NodeNotInCluster }
            ensure(nodes.isNotEmpty()) { RaftConfigError.EmptyCluster }
            ensure(electionTimeoutMin < electionTimeoutMax) { RaftConfigError.InvalidElectionTimeout }
            ensure(heartbeatInterval < electionTimeoutMin) { RaftConfigError.HeartbeatTooLarge }

            RaftConfig(
                id,
                nodes,
                electionTimeoutMin,
                electionTimeoutMax,
                heartbeatInterval,
                rpcTimeout,
            )
        }
}

/**
 * Builder for cluster nodes.
 */
@RaftConfigDsl
class ClusterNodesBuilder {
    internal val nodes: MutableSet<NodeId> = mutableSetOf()

    /**
     * Add a node to the cluster.
     */
    fun add(nodeId: NodeId) {
        nodes.add(nodeId)
    }

    /**
     * Add multiple nodes to the cluster.
     */
    fun addAll(nodeIds: Iterable<NodeId>) {
        nodes.addAll(nodeIds)
    }

    /**
     * Operator overload to add nodes using unary plus.
     */
    operator fun NodeId.unaryPlus() {
        nodes.add(this)
    }
}

/**
 * Builder for election timeout configuration.
 */
@RaftConfigDsl
class ElectionTimeoutBuilder {
    var min: Duration = 150.milliseconds
    var max: Duration = 300.milliseconds
}

/**
 * DSL marker for RaftConfig builder.
 */
@DslMarker
annotation class RaftConfigDsl

/**
 * Errors that can occur when creating a RaftConfig.
 */
sealed class RaftConfigError : Error() {
    data object NodeNotInCluster : RaftConfigError() {
        override val message: String = "The nodeId must be present in clusterNodes"
    }

    data object EmptyCluster : RaftConfigError() {
        override val message: String = "Cluster nodes cannot be empty"
    }

    data object InvalidElectionTimeout : RaftConfigError() {
        override val message: String = "Election timeout min must be less than max"
    }

    data object HeartbeatTooLarge : RaftConfigError() {
        override val message: String = "Heartbeat interval must be less than election timeout min"
    }

    data object MissingNodeId : RaftConfigError() {
        override val message: String = "nodeId must be specified"
    }
}
