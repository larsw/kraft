package io.github.larsw.kraft.spi

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

class NodeIdTest :
    FunSpec({
        test("NodeId.of should accept valid strings") {
            val result = NodeId.of("node-1")
            result.isRight() shouldBe true
            val nodeId = result.getOrNull()!!
            nodeId.stringValue shouldBe "node-1"
        }

        test("NodeId.of should reject blank strings") {
            val result1 = NodeId.of("")
            result1.isLeft() shouldBe true
            result1.leftOrNull().shouldBeInstanceOf<NodeIdError.BlankValue>()

            val result2 = NodeId.of("   ")
            result2.isLeft() shouldBe true
            result2.leftOrNull().shouldBeInstanceOf<NodeIdError.BlankValue>()
        }

        test("NodeIds with same value should be equal") {
            val nodeId1 = NodeId.of("node-1").getOrNull()!!
            val nodeId2 = NodeId.of("node-1").getOrNull()!!

            nodeId1 shouldBe nodeId2
        }
    })
