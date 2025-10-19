package io.github.larsw.kraft.core.storage

import arrow.core.raise.either
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SimpleStateMachineTest :
    FunSpec({
        test("SET command should store key-value pair") {
            either {
                val sm = SimpleStateMachine()

                val result = sm.apply("SET key1 value1".toByteArray()).bind()
                result.decodeToString() shouldBe "OK"

                val state = sm.getState()
                state["key1"] shouldBe "value1"
            }
        }

        test("GET command should retrieve value") {
            either {
                val sm = SimpleStateMachine()

                sm.apply("SET key1 value1".toByteArray())
                val result = sm.apply("GET key1".toByteArray()).bind()

                result.decodeToString() shouldBe "value1"
            }
        }

        test("GET on non-existent key should return NULL") {
            either {
                val sm = SimpleStateMachine()

                val result = sm.apply("GET nonexistent".toByteArray()).bind()
                result.decodeToString() shouldBe "NULL"
            }
        }

        test("DELETE command should remove key") {
            either {
                val sm = SimpleStateMachine()

                sm.apply("SET key1 value1".toByteArray())
                sm.apply("DELETE key1".toByteArray())

                val result = sm.apply("GET key1".toByteArray()).bind()
                result.decodeToString() shouldBe "NULL"
            }
        }

        test("snapshot and restore should preserve state") {
            either {
                val sm1 = SimpleStateMachine()
                sm1.apply("SET key1 value1".toByteArray())
                sm1.apply("SET key2 value2".toByteArray())

                val snapshot = sm1.snapshot().bind()

                val sm2 = SimpleStateMachine()
                sm2.restore(snapshot)

                val state = sm2.getState()
                state["key1"] shouldBe "value1"
                state["key2"] shouldBe "value2"
            }
        }

        test("SET with multiple words in value should work") {
            either {
                val sm = SimpleStateMachine()

                sm.apply("SET key1 value with spaces".toByteArray())
                val result = sm.apply("GET key1".toByteArray()).bind()

                result.decodeToString() shouldBe "value with spaces"
            }
        }
    })
