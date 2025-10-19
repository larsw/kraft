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

class LogIndexTest :
    FunSpec({
        test("LogIndex.ZERO should have value 0") {
            LogIndex.ZERO.value shouldBe 0L
        }

        test("LogIndex.ONE should have value 1") {
            LogIndex.ONE.value shouldBe 1L
        }

        test("LogIndex.of should reject negative values") {
            val result = LogIndex.of(-1)
            result.shouldBeLeft()
            result.onLeft { it.shouldBeInstanceOf<LogIndexError.NegativeValue>() }
        }

        test("LogIndex should be comparable") {
            val index1 = LogIndex.ONE
            val index2 = LogIndex.ONE + 1
            val index3 = LogIndex.ONE + 1

            index1 shouldBeLessThan index2
            index2 shouldBeGreaterThan index1
            (index2.compareTo(index3)) shouldBe 0
        }

        test("LogIndex increment and decrement operators should work") {
            val index = LogIndex.ZERO + 5

            val incremented = index.inc()
            incremented.value shouldBe 6L

            val decremented = index.dec()
            decremented.value shouldBe 4L
        }

        test("LogIndex arithmetic operators should work") {
            val index = LogIndex.ZERO + 10

            (index + 5).value shouldBe 15L
            (index - 3).value shouldBe 7L
        }

        test("Property: LogIndex values should always be non-negative") {
            checkAll(Arb.long(0..Long.MAX_VALUE)) { value ->
                val result = LogIndex.of(value)
                result.shouldBeRight()
                result.getOrNull()?.value shouldBe value
            }
        }
    })
