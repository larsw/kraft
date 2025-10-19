package io.github.larsw.kraft.spi

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure

/**
 * Represents an index in the Raft log.
 *
 * Log indices are 1-based, with index 0 representing "no entry".
 *
 * @property value The log index (must be non-negative)
 */
@JvmInline
value class LogIndex private constructor(
    val value: Long,
) : Comparable<LogIndex> {
    override fun compareTo(other: LogIndex): Int = value.compareTo(other.value)

    operator fun plus(increment: Long): LogIndex = LogIndex(value + increment)

    operator fun minus(decrement: Long): LogIndex = LogIndex(value - decrement)

    operator fun inc(): LogIndex = LogIndex(value + 1)

    operator fun dec(): LogIndex = LogIndex(value - 1)

    companion object {
        val ZERO = LogIndex(0)
        val ONE = LogIndex(1)

        fun of(value: Long): Either<LogIndexError, LogIndex> =
            either {
                ensure(value >= 0) { LogIndexError.NegativeValue(value) }
                LogIndex(value)
            }
    }
}

/**
 * Errors that can occur when creating a LogIndex.
 */
sealed class LogIndexError : Error() {
    data class NegativeValue(
        val value: Long,
    ) : LogIndexError() {
        override val message: String = "LogIndex must be non-negative, but was $value"
    }
}
