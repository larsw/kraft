package io.github.larsw.kraft.core

import arrow.core.raise.either
import io.github.larsw.kraft.spi.NodeId
import io.kotest.assertions.arrow.core.shouldBeLeft
import io.kotest.assertions.arrow.core.shouldBeRight
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlin.time.Duration.Companion.milliseconds

class RaftConfigTest :
    FunSpec({
        // Legacy API tests (backward compatibility)
        test("RaftConfig.of should validate cluster contains nodeId") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()

                val result =
                    RaftConfig.of(
                        nodeId = node1,
                        clusterNodes = setOf(node2, node3),
                    )

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.NodeNotInCluster>()
            }
        }

        test("RaftConfig.of should validate cluster size") {
            either {
                val node1 = NodeId.of("node-1").bind()

                val result =
                    RaftConfig.of(
                        nodeId = node1,
                        clusterNodes = emptySet(),
                    )

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.EmptyCluster>()
            }
        }

        test("RaftConfig.of should validate election timeout range") {
            either {
                val node1 = NodeId.of("node-1").bind()

                val result =
                    RaftConfig.of(
                        nodeId = node1,
                        clusterNodes = setOf(node1),
                        electionTimeoutMin = 300.milliseconds,
                        electionTimeoutMax = 150.milliseconds,
                    )

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.InvalidElectionTimeout>()
            }
        }

        test("RaftConfig.of should validate heartbeat interval") {
            either {
                val node1 = NodeId.of("node-1").bind()

                val result =
                    RaftConfig.of(
                        nodeId = node1,
                        clusterNodes = setOf(node1),
                        heartbeatInterval = 200.milliseconds,
                        electionTimeoutMin = 150.milliseconds,
                    )

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.HeartbeatTooLarge>()
            }
        }

        test("otherNodes should return nodes excluding self") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()

                val config =
                    RaftConfig
                        .of(
                            nodeId = node1,
                            clusterNodes = setOf(node1, node2, node3),
                        ).bind()

                val others = config.otherNodes()
                others shouldBe setOf(node2, node3)
            }
        }

        test("majority should calculate correctly") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()
                val node4 = NodeId.of("node-4").bind()
                val node5 = NodeId.of("node-5").bind()

                val config3 =
                    RaftConfig
                        .of(
                            nodeId = node1,
                            clusterNodes = setOf(node1, node2, node3),
                        ).bind()
                config3.majority() shouldBe 2

                val config5 =
                    RaftConfig
                        .of(
                            nodeId = node1,
                            clusterNodes = setOf(node1, node2, node3, node4, node5),
                        ).bind()
                config5.majority() shouldBe 3
            }
        }

        // New DSL tests
        test("RaftConfig.build DSL should create valid config") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()

                val config =
                    RaftConfig
                        .build {
                            nodeId = node1
                            clusterNodes {
                                add(node1)
                                add(node2)
                                add(node3)
                            }
                            electionTimeout {
                                min = 150.milliseconds
                                max = 300.milliseconds
                            }
                            heartbeatInterval = 50.milliseconds
                            rpcTimeout = 100.milliseconds
                        }.bind()

                config.nodeId shouldBe node1
                config.clusterNodes shouldBe setOf(node1, node2, node3)
                config.electionTimeoutMin shouldBe 150.milliseconds
                config.electionTimeoutMax shouldBe 300.milliseconds
                config.heartbeatInterval shouldBe 50.milliseconds
                config.rpcTimeout shouldBe 100.milliseconds
            }
        }

        test("RaftConfig.build DSL should support unary plus operator for nodes") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()

                val config =
                    RaftConfig
                        .build {
                            nodeId = node1
                            clusterNodes {
                                +node1
                                +node2
                                +node3
                            }
                        }.bind()

                config.clusterNodes shouldBe setOf(node1, node2, node3)
            }
        }

        test("RaftConfig.build DSL should support addAll for nodes") {
            either {
                val node1 = NodeId.of("node-1").bind()
                val node2 = NodeId.of("node-2").bind()
                val node3 = NodeId.of("node-3").bind()

                val config =
                    RaftConfig
                        .build {
                            nodeId = node1
                            clusterNodes {
                                addAll(listOf(node1, node2, node3))
                            }
                        }.bind()

                config.clusterNodes shouldBe setOf(node1, node2, node3)
            }
        }

        test("RaftConfig.build DSL should use default values when not specified") {
            either {
                val node1 = NodeId.of("node-1").bind()

                val config =
                    RaftConfig
                        .build {
                            nodeId = node1
                            clusterNodes {
                                add(node1)
                            }
                        }.bind()

                config.electionTimeoutMin shouldBe 150.milliseconds
                config.electionTimeoutMax shouldBe 300.milliseconds
                config.heartbeatInterval shouldBe 50.milliseconds
                config.rpcTimeout shouldBe 100.milliseconds
            }
        }

        test("RaftConfig.build DSL should validate missing nodeId") {
            either {
                val result =
                    RaftConfig.build {
                        clusterNodes {
                            add(NodeId.of("node-1").bind())
                        }
                    }

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.MissingNodeId>()
            }
        }

        test("RaftConfig.build DSL should validate nodeId in cluster") {
            either {
                val result =
                    RaftConfig.build {
                        nodeId = NodeId.of("node-1").bind()
                        clusterNodes {
                            add(NodeId.of("node-2").bind())
                        }
                    }

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.NodeNotInCluster>()
            }
        }

        test("RaftConfig.build DSL should validate empty cluster") {
            either {
                val result =
                    RaftConfig.build {
                        nodeId = NodeId.of("node-1").bind()
                    }

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.EmptyCluster>()
            }
        }

        test("RaftConfig.build DSL should validate election timeout range") {
            either {
                val result =
                    RaftConfig.build {
                        nodeId = NodeId.of("node-1").bind()
                        clusterNodes {
                            add(NodeId.of("node-1").bind())
                        }
                        electionTimeout {
                            min = 300.milliseconds
                            max = 150.milliseconds
                        }
                    }

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.InvalidElectionTimeout>()
            }
        }

        test("RaftConfig.build DSL should validate heartbeat interval") {
            either {
                val result =
                    RaftConfig.build {
                        nodeId = NodeId.of("node-1").bind()
                        clusterNodes {
                            add(NodeId.of("node-1").bind())
                        }
                        heartbeatInterval = 200.milliseconds
                        electionTimeout {
                            min = 150.milliseconds
                            max = 300.milliseconds
                        }
                    }

                result.shouldBeLeft()
                result.leftOrNull().shouldBeInstanceOf<RaftConfigError.HeartbeatTooLarge>()
            }
        }

        test("RaftConfig.build DSL should work with Arrow Raise DSL") {
            val result =
                either {
                    RaftConfig
                        .build {
                            nodeId = NodeId.of("node-1").bind()
                            clusterNodes {
                                add(NodeId.of("node-1").bind())
                                add(NodeId.of("node-2").bind())
                                add(NodeId.of("node-3").bind())
                            }
                        }.bind()
                }

            result.shouldBeRight()
            either {
                result.bind().clusterNodes.size shouldBe 3
            }
        }
    })
