package io.github.larsw.kraft.spi

/**
 * Represents the possible states a Raft node can be in.
 *
 * A Raft node is always in one of three states:
 * - [Follower]: Passive state that responds to leaders and candidates
 * - [Candidate]: Actively seeking election as leader
 * - [Leader]: Handles all client interactions and log replication
 */
sealed interface NodeState {
    /**
     * Follower state - the initial state of all nodes.
     * Followers are passive and respond to RPCs from leaders and candidates.
     */
    data object Follower : NodeState

    /**
     * Candidate state - node is attempting to become the leader.
     * If a follower doesn't hear from a leader, it becomes a candidate and starts an election.
     */
    data object Candidate : NodeState

    /**
     * Leader state - handles all client requests and replicates log to followers.
     * Only one leader can exist per term.
     */
    data object Leader : NodeState
}
