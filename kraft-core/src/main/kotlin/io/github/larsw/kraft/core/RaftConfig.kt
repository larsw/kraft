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
data class RaftConfig private constructor(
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
        fun of(
            nodeId: NodeId,
            clusterNodes: Set<NodeId>,
            electionTimeoutMin: Duration = 150.milliseconds,
            electionTimeoutMax: Duration = 300.milliseconds,
            heartbeatInterval: Duration = 50.milliseconds,
            rpcTimeout: Duration = 100.milliseconds,
        ): Either<RaftConfigError, RaftConfig> =
            either {
                ensure(clusterNodes.contains(nodeId)) { RaftConfigError.NodeNotInCluster }
                ensure(clusterNodes.isNotEmpty()) { RaftConfigError.EmptyCluster }
                ensure(electionTimeoutMin < electionTimeoutMax) { RaftConfigError.InvalidElectionTimeout }
                ensure(heartbeatInterval < electionTimeoutMin) { RaftConfigError.HeartbeatTooLarge }

                RaftConfig(
                    nodeId,
                    clusterNodes,
                    electionTimeoutMin,
                    electionTimeoutMax,
                    heartbeatInterval,
                    rpcTimeout,
                )
            }
    }
}

/**
 * Errors that can occur when creating a RaftConfig.
 */
sealed class RaftConfigError : Error() {
    object NodeNotInCluster : RaftConfigError() {
        override val message: String = "The nodeId must be present in clusterNodes"
    }

    object EmptyCluster : RaftConfigError() {
        override val message: String = "Cluster nodes cannot be empty"
    }

    object InvalidElectionTimeout : RaftConfigError() {
        override val message: String = "Election timeout min must be less than max"
    }

    object HeartbeatTooLarge : RaftConfigError() {
        override val message: String = "Heartbeat interval must be less than election timeout min"
    }
}
