package io.github.larsw.kraft.spi

/**
 * Represents a single entry in the Raft log.
 *
 * Each log entry contains:
 * - The term when the entry was created
 * - The index of the entry in the log
 * - The command to be applied to the state machine
 *
 * @property term The term when this entry was created by the leader
 * @property index The position of this entry in the log
 * @property command The command to be applied to the state machine
 */
data class LogEntry(
    val term: Term,
    val index: LogIndex,
    val command: ByteArray,
) {
    // Custom equals/hashCode for ByteArray since Kotlin data class doesn't handle it properly
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as LogEntry

        if (term != other.term) return false
        if (index != other.index) return false
        if (!command.contentEquals(other.command)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = term.hashCode()
        result = 31 * result + index.hashCode()
        result = 31 * result + command.contentHashCode()
        return result
    }
}
