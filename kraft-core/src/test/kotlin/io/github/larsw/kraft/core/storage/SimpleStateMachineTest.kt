package io.github.larsw.kraft.core.storage

import arrow.core.getOrElse
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SimpleStateMachineTest : FunSpec({
    test("SET command should store key-value pair") {
        val sm = SimpleStateMachine()

        val result = sm.apply("SET key1 value1".toByteArray()).getOrElse { byteArrayOf() }
        result.decodeToString() shouldBe "OK"

        val state = sm.getState()
        state["key1"] shouldBe "value1"
    }

    test("GET command should retrieve value") {
        val sm = SimpleStateMachine()

        sm.apply("SET key1 value1".toByteArray())
        val result = sm.apply("GET key1".toByteArray()).getOrElse { byteArrayOf() }

        result.decodeToString() shouldBe "value1"
    }

    test("GET on non-existent key should return NULL") {
        val sm = SimpleStateMachine()

        val result = sm.apply("GET nonexistent".toByteArray()).getOrElse { byteArrayOf() }
        result.decodeToString() shouldBe "NULL"
    }

    test("DELETE command should remove key") {
        val sm = SimpleStateMachine()

        sm.apply("SET key1 value1".toByteArray())
        sm.apply("DELETE key1".toByteArray())

        val result = sm.apply("GET key1".toByteArray()).getOrElse { byteArrayOf() }
        result.decodeToString() shouldBe "NULL"
    }

    test("snapshot and restore should preserve state") {
        val sm1 = SimpleStateMachine()
        sm1.apply("SET key1 value1".toByteArray())
        sm1.apply("SET key2 value2".toByteArray())

        val snapshot = sm1.snapshot().getOrElse { byteArrayOf() }

        val sm2 = SimpleStateMachine()
        sm2.restore(snapshot)

        val state = sm2.getState()
        state["key1"] shouldBe "value1"
        state["key2"] shouldBe "value2"
    }

    test("SET with multiple words in value should work") {
        val sm = SimpleStateMachine()

        sm.apply("SET key1 value with spaces".toByteArray())
        val result = sm.apply("GET key1".toByteArray()).getOrElse { byteArrayOf() }

        result.decodeToString() shouldBe "value with spaces"
    }
})
package io.github.larsw.kraft.core

import io.github.larsw.kraft.spi.NodeId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.milliseconds

class RaftConfigTest : FunSpec({
    test("RaftConfig should validate cluster contains nodeId") {
        shouldThrow<IllegalArgumentException> {
            RaftConfig(
                nodeId = NodeId("node-1"),
                clusterNodes = setOf(NodeId("node-2"), NodeId("node-3"))
            )
        }
    }

    test("RaftConfig should validate cluster size") {
        shouldThrow<IllegalArgumentException> {
            RaftConfig(
                nodeId = NodeId("node-1"),
                clusterNodes = emptySet()
            )
        }
    }

    test("RaftConfig should validate election timeout range") {
        shouldThrow<IllegalArgumentException> {
            RaftConfig(
                nodeId = NodeId("node-1"),
                clusterNodes = setOf(NodeId("node-1")),
                electionTimeoutMin = 300.milliseconds,
                electionTimeoutMax = 150.milliseconds
            )
        }
    }

    test("RaftConfig should validate heartbeat interval") {
        shouldThrow<IllegalArgumentException> {
            RaftConfig(
                nodeId = NodeId("node-1"),
                clusterNodes = setOf(NodeId("node-1")),
                heartbeatInterval = 200.milliseconds,
                electionTimeoutMin = 150.milliseconds
            )
        }
    }

    test("otherNodes should return nodes excluding self") {
        val config = RaftConfig(
            nodeId = NodeId("node-1"),
            clusterNodes = setOf(NodeId("node-1"), NodeId("node-2"), NodeId("node-3"))
        )

        val others = config.otherNodes()
        others shouldBe setOf(NodeId("node-2"), NodeId("node-3"))
    }

    test("majority should calculate correctly") {
        val config3 = RaftConfig(
            nodeId = NodeId("node-1"),
            clusterNodes = setOf(NodeId("node-1"), NodeId("node-2"), NodeId("node-3"))
        )
        config3.majority() shouldBe 2

        val config5 = RaftConfig(
            nodeId = NodeId("node-1"),
            clusterNodes = setOf(
                NodeId("node-1"),
                NodeId("node-2"),
                NodeId("node-3"),
                NodeId("node-4"),
                NodeId("node-5")
            )
        )
        config5.majority() shouldBe 3
    }
})

