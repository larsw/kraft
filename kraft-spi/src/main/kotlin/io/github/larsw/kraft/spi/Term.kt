package io.github.larsw.kraft.spi

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure

/**
 * Represents a Raft term number.
 *
 * Terms act as a logical clock in Raft and are used to detect obsolete information.
 * Each term begins with an election.
 *
 * @property value The term number (must be non-negative)
 */
@JvmInline
value class Term private constructor(
    val value: Long,
) : Comparable<Term> {
    override fun compareTo(other: Term): Int = value.compareTo(other.value)

    operator fun plus(increment: Long): Term = Term(value + increment)

    operator fun inc(): Term = Term(value + 1)

    companion object {
        val ZERO = Term(0)

        fun of(value: Long): Either<TermError, Term> =
            either {
                ensure(value >= 0) { TermError.NegativeValue(value) }
                Term(value)
            }
    }
}

/**
 * Errors that can occur when creating a Term.
 */
sealed class TermError : Error() {
    data class NegativeValue(
        val value: Long,
    ) : TermError() {
        override val message: String = "Term must be non-negative, but was $value"
    }
}
