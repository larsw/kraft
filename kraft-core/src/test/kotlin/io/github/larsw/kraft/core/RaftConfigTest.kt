package io.github.larsw.kraft.core

import io.github.larsw.kraft.spi.NodeId
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration.Companion.milliseconds

class RaftConfigTest :
    FunSpec({
        test("RaftConfig.of should validate cluster contains nodeId") {
            val node1 = NodeId.of("node-1").getOrNull()!!
            val node2 = NodeId.of("node-2").getOrNull()!!
            val node3 = NodeId.of("node-3").getOrNull()!!

            val result =
                RaftConfig.of(
                    nodeId = node1,
                    clusterNodes = setOf(node2, node3),
                )

            result.isLeft() shouldBe true
            result.leftOrNull().shouldBeInstanceOf<RaftConfigError.NodeNotInCluster>()
        }

        test("RaftConfig.of should validate cluster size") {
            val node1 = NodeId.of("node-1").getOrNull()!!

            val result =
                RaftConfig.of(
                    nodeId = node1,
                    clusterNodes = emptySet(),
                )

            result.isLeft() shouldBe true
            result.leftOrNull().shouldBeInstanceOf<RaftConfigError.EmptyCluster>()
        }

        test("RaftConfig.of should validate election timeout range") {
            val node1 = NodeId.of("node-1").getOrNull()!!

            val result =
                RaftConfig.of(
                    nodeId = node1,
                    clusterNodes = setOf(node1),
                    electionTimeoutMin = 300.milliseconds,
                    electionTimeoutMax = 150.milliseconds,
                )

            result.isLeft() shouldBe true
            result.leftOrNull().shouldBeInstanceOf<RaftConfigError.InvalidElectionTimeout>()
        }

        test("RaftConfig.of should validate heartbeat interval") {
            val node1 = NodeId.of("node-1").getOrNull()!!

            val result =
                RaftConfig.of(
                    nodeId = node1,
                    clusterNodes = setOf(node1),
                    heartbeatInterval = 200.milliseconds,
                    electionTimeoutMin = 150.milliseconds,
                )

            result.isLeft() shouldBe true
            result.leftOrNull().shouldBeInstanceOf<RaftConfigError.HeartbeatTooLarge>()
        }

        test("otherNodes should return nodes excluding self") {
            val node1 = NodeId.of("node-1").getOrNull()!!
            val node2 = NodeId.of("node-2").getOrNull()!!
            val node3 = NodeId.of("node-3").getOrNull()!!

            val config =
                RaftConfig
                    .of(
                        nodeId = node1,
                        clusterNodes = setOf(node1, node2, node3),
                    ).getOrNull()!!

            val others = config.otherNodes()
            others shouldBe setOf(node2, node3)
        }

        test("majority should calculate correctly") {
            val node1 = NodeId.of("node-1").getOrNull()!!
            val node2 = NodeId.of("node-2").getOrNull()!!
            val node3 = NodeId.of("node-3").getOrNull()!!
            val node4 = NodeId.of("node-4").getOrNull()!!
            val node5 = NodeId.of("node-5").getOrNull()!!

            val config3 =
                RaftConfig
                    .of(
                        nodeId = node1,
                        clusterNodes = setOf(node1, node2, node3),
                    ).getOrNull()!!
            config3.majority() shouldBe 2

            val config5 =
                RaftConfig
                    .of(
                        nodeId = node1,
                        clusterNodes = setOf(node1, node2, node3, node4, node5),
                    ).getOrNull()!!
            config5.majority() shouldBe 3
        }
    })
