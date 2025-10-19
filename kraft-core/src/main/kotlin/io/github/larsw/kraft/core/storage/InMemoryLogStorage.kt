package io.github.larsw.kraft.core.storage

import arrow.core.Either
import arrow.core.Option
import arrow.core.none
import arrow.core.right
import arrow.core.some
import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.Term
import io.github.larsw.kraft.spi.storage.LogStorage
import io.github.larsw.kraft.spi.storage.LogStorageError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory implementation of LogStorage for testing and development.
 *
 * This implementation stores log entries in memory and is not suitable for production use.
 */
class InMemoryLogStorage : LogStorage {
    private val entries = mutableListOf<LogEntry>()
    private val mutex = Mutex()

    override suspend fun append(entry: LogEntry): Either<LogStorageError, LogIndex> =
        mutex.withLock {
            entries.add(entry)
            entry.index.right()
        }

    override suspend fun appendAll(entries: List<LogEntry>): Either<LogStorageError, Unit> =
        mutex.withLock {
            this.entries.addAll(entries)
            Unit.right()
        }

    override suspend fun getEntry(index: LogIndex): Either<LogStorageError, Option<LogEntry>> =
        mutex.withLock {
            if (index.value < 1 || index.value > entries.size) {
                none<LogEntry>().right()
            } else {
                entries[index.value.toInt() - 1].some().right()
            }
        }

    override suspend fun getEntries(
        fromIndex: LogIndex,
        toIndex: LogIndex,
    ): Either<LogStorageError, List<LogEntry>> =
        mutex.withLock {
            if (fromIndex.value < 1 || fromIndex > toIndex) {
                emptyList<LogEntry>().right()
            } else {
                val from = (fromIndex.value - 1).toInt()
                val to = minOf(toIndex.value.toInt(), entries.size)
                entries.subList(from, to).toList().right()
            }
        }

    override suspend fun deleteFrom(fromIndex: LogIndex): Either<LogStorageError, Unit> =
        mutex.withLock {
            if (fromIndex.value >= 1 && fromIndex.value <= entries.size + 1) {
                val deleteCount = entries.size - fromIndex.value.toInt() + 1
                repeat(deleteCount) {
                    if (entries.isNotEmpty()) {
                        entries.removeAt(entries.size - 1)
                    }
                }
            }
            Unit.right()
        }

    override suspend fun getLastIndex(): Either<LogStorageError, LogIndex> =
        mutex.withLock {
            if (entries.isEmpty()) {
                LogIndex.ZERO.right()
            } else {
                entries.last().index.right()
            }
        }

    override suspend fun getLastTerm(): Either<LogStorageError, Term> =
        mutex.withLock {
            if (entries.isEmpty()) {
                Term.ZERO.right()
            } else {
                entries.last().term.right()
            }
        }

    override suspend fun size(): Either<LogStorageError, Long> =
        mutex.withLock {
            entries.size.toLong().right()
        }
}
