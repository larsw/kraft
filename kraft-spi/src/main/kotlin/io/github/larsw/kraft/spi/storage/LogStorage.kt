package io.github.larsw.kraft.spi.storage

import arrow.core.Either
import arrow.core.Option
import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.Term

/**
 * Errors that can occur during log storage operations.
 */
sealed class LogStorageError : Error() {
    data class IOError(
        val errorMessage: String,
        override val cause: Throwable? = null,
    ) : LogStorageError() {
        override val message: String get() = errorMessage
    }

    data class IndexOutOfBounds(
        val index: LogIndex,
    ) : LogStorageError() {
        override val message: String = "Log index out of bounds: $index"
    }

    data class CorruptedEntry(
        val index: LogIndex,
        val errorMessage: String,
    ) : LogStorageError() {
        override val message: String = "Corrupted entry at index $index: $errorMessage"
    }
}

/**
 * Interface for persistent log storage.
 *
 * The log is the heart of Raft - it contains the sequence of commands
 * that will be applied to the state machine in order.
 */
interface LogStorage {
    /**
     * Appends a new entry to the log.
     *
     * @param entry The log entry to append
     * @return Either an error or the index at which the entry was appended
     */
    suspend fun append(entry: LogEntry): Either<LogStorageError, LogIndex>

    /**
     * Appends multiple entries to the log.
     *
     * @param entries The log entries to append
     * @return Either an error or Unit on success
     */
    suspend fun appendAll(entries: List<LogEntry>): Either<LogStorageError, Unit>

    /**
     * Retrieves a log entry at the specified index.
     *
     * @param index The index of the entry to retrieve
     * @return Either an error or an Option containing the entry if it exists
     */
    suspend fun getEntry(index: LogIndex): Either<LogStorageError, Option<LogEntry>>

    /**
     * Retrieves a range of log entries.
     *
     * @param fromIndex The starting index (inclusive)
     * @param toIndex The ending index (inclusive)
     * @return Either an error or a list of entries in the range
     */
    suspend fun getEntries(
        fromIndex: LogIndex,
        toIndex: LogIndex,
    ): Either<LogStorageError, List<LogEntry>>

    /**
     * Deletes log entries starting from the specified index.
     *
     * This is used when a leader sends entries that conflict with existing ones.
     *
     * @param fromIndex The index from which to start deletion (inclusive)
     * @return Either an error or Unit on success
     */
    suspend fun deleteFrom(fromIndex: LogIndex): Either<LogStorageError, Unit>

    /**
     * Gets the index of the last entry in the log.
     *
     * @return Either an error or the last log index (0 if log is empty)
     */
    suspend fun getLastIndex(): Either<LogStorageError, LogIndex>

    /**
     * Gets the term of the last entry in the log.
     *
     * @return Either an error or the last log term (0 if log is empty)
     */
    suspend fun getLastTerm(): Either<LogStorageError, Term>

    /**
     * Gets the total number of entries in the log.
     *
     * @return Either an error or the log size
     */
    suspend fun size(): Either<LogStorageError, Long>
}
