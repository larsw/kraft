package io.github.larsw.kraft.spi

import arrow.core.raise.either
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

class NodeIdTest :
    FunSpec({
        test("NodeId.of should accept valid strings") {
            either {
                val result = NodeId.of("node-1")
                result.shouldBeRight()
                val nodeId = result.bind()
                nodeId.stringValue shouldBe "node-1"
            }
        }

        test("NodeId.of should reject blank strings") {
            val result1 = NodeId.of("")
            result1.shouldBeLeft()
            result1.leftOrNull().shouldBeInstanceOf<NodeIdError.BlankValue>()

            val result2 = NodeId.of("   ")
            result2.shouldBeLeft()
            result2.leftOrNull().shouldBeInstanceOf<NodeIdError.BlankValue>()
        }

        test("NodeIds with same value should be equal") {
            either {
                val nodeId1 = NodeId.of("node-1").bind()
                val nodeId2 = NodeId.of("node-1").bind()

                nodeId1 shouldBe nodeId2
            }
        }
    })
