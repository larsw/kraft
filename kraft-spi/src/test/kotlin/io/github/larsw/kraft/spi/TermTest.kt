package io.github.larsw.kraft.spi

import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll

class TermTest :
    FunSpec({
        test("Term.ZERO should have value 0") {
            Term.ZERO.value shouldBe 0L
        }

        test("Term.of should reject negative values") {
            val result = Term.of(-1)
            result.shouldBeLeft()
            result.onLeft { it.shouldBeInstanceOf<TermError.NegativeValue>() }
        }

        test("Terms should be comparable") {
            val term1 = Term.ZERO + 1
            val term2 = Term.ZERO + 2
            val term3 = Term.ZERO + 2

            term1 shouldBeLessThan term2
            term2 shouldBeGreaterThan term1
            (term2.compareTo(term3)) shouldBe 0
        }

        test("Term increment operator should work") {
            val term = Term.ZERO + 5
            val incremented = term.inc()

            incremented.value shouldBe 6L
        }

        test("Term plus operator should work") {
            val term = Term.ZERO + 5
            val result = term + 3

            result.value shouldBe 8L
        }

        test("Property: Term values should always be non-negative") {
            checkAll(Arb.long(0..Long.MAX_VALUE)) { value ->
                val result = Term.of(value)
                result.shouldBeRight()
                result.getOrNull()?.value shouldBe value
            }
        }
    })
