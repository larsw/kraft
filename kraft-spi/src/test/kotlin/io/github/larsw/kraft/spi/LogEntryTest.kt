package io.github.larsw.kraft.spi

import arrow.core.raise.either
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class LogEntryTest :
    FunSpec({
        test("LogEntry equality should consider all fields") {
            either {
                val command = "test-command".toByteArray()
                val entry1 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), command)
                val entry2 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), command.copyOf())

                entry1 shouldBe entry2
            }
        }

        test("LogEntry equality should handle different commands") {
            either {
                val entry1 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command1".toByteArray())
                val entry2 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command2".toByteArray())

                entry1 shouldNotBe entry2
            }
        }

        test("LogEntry should have consistent hashCode") {
            either {
                val command = "test-command".toByteArray()
                val entry1 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), command)
                val entry2 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), command.copyOf())

                entry1.hashCode() shouldBe entry2.hashCode()
            }
        }
    })
