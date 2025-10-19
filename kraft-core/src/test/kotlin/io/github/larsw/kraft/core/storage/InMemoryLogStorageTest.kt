package io.github.larsw.kraft.core.storage

import arrow.core.getOrElse
import arrow.core.raise.either
import io.github.larsw.kraft.spi.LogEntry
import io.github.larsw.kraft.spi.LogIndex
import io.github.larsw.kraft.spi.Term
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class InMemoryLogStorageTest :
    FunSpec({
        test("empty log should return zero for last index and term") {
            val storage = InMemoryLogStorage()

            storage.getLastIndex().getOrElse { LogIndex.ZERO } shouldBe LogIndex.ZERO
            storage.getLastTerm().getOrElse { Term.ZERO } shouldBe Term.ZERO
            storage.size().getOrElse { 0L } shouldBe 0L
        }

        test("append should add entries to log") {
            either {
                val storage = InMemoryLogStorage()

                val entry1 = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command1".toByteArray())
                val entry2 = LogEntry(Term.of(1).bind(), LogIndex.of(2).bind(), "command2".toByteArray())

                storage.append(entry1).getOrElse { LogIndex.ZERO } shouldBe LogIndex.ONE
                storage.append(entry2).getOrElse { LogIndex.ZERO } shouldBe LogIndex.of(2).bind()

                storage.size().getOrElse { 0L } shouldBe 2L
                storage.getLastIndex().getOrElse { LogIndex.ZERO } shouldBe LogIndex.of(2).bind()
                storage.getLastTerm().getOrElse { Term.ZERO } shouldBe Term.of(1).bind()
            }
        }

        test("getEntry should retrieve correct entry") {
            either {
                val storage = InMemoryLogStorage()

                val entry = LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command".toByteArray())
                storage.append(entry)

                val retrieved = storage.getEntry(LogIndex.ONE).getOrElse { arrow.core.None }
                retrieved.isSome() shouldBe true
                retrieved.getOrNull()!!.term shouldBe Term.of(1).bind()
            }
        }

        test("getEntries should retrieve range of entries") {
            either {
                val storage = InMemoryLogStorage()

                val entries =
                    listOf(
                        LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command1".toByteArray()),
                        LogEntry(Term.of(1).bind(), LogIndex.of(2).bind(), "command2".toByteArray()),
                        LogEntry(Term.of(2).bind(), LogIndex.of(3).bind(), "command3".toByteArray()),
                    )

                storage.appendAll(entries)

                val range = storage.getEntries(LogIndex.ONE, LogIndex.of(2).bind()).getOrElse { emptyList() }
                range.size shouldBe 2
                range[0].index shouldBe LogIndex.ONE
                range[1].index shouldBe LogIndex.of(2).bind()
            }
        }

        test("deleteFrom should remove entries from index") {
            either {
                val storage = InMemoryLogStorage()

                val entries =
                    listOf(
                        LogEntry(Term.of(1).bind(), LogIndex.of(1).bind(), "command1".toByteArray()),
                        LogEntry(Term.of(1).bind(), LogIndex.of(2).bind(), "command2".toByteArray()),
                        LogEntry(Term.of(2).bind(), LogIndex.of(3).bind(), "command3".toByteArray()),
                    )

                storage.appendAll(entries)
                storage.deleteFrom(LogIndex.of(2).bind())

                storage.size().getOrElse { 0L } shouldBe 1L
                storage.getLastIndex().getOrElse { LogIndex.ZERO } shouldBe LogIndex.ONE
            }
        }
    })
