package io.github.larsw.kraft.core.storage

import arrow.core.getOrElse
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
            val storage = InMemoryLogStorage()

            val entry1 = LogEntry(Term(1), LogIndex(1), "command1".toByteArray())
            val entry2 = LogEntry(Term(1), LogIndex(2), "command2".toByteArray())

            storage.append(entry1).getOrElse { LogIndex.ZERO } shouldBe LogIndex(1)
            storage.append(entry2).getOrElse { LogIndex.ZERO } shouldBe LogIndex(2)

            storage.size().getOrElse { 0L } shouldBe 2L
            storage.getLastIndex().getOrElse { LogIndex.ZERO } shouldBe LogIndex(2)
            storage.getLastTerm().getOrElse { Term.ZERO } shouldBe Term(1)
        }

        test("getEntry should retrieve correct entry") {
            val storage = InMemoryLogStorage()

            val entry = LogEntry(Term(1), LogIndex(1), "command".toByteArray())
            storage.append(entry)

            val retrieved = storage.getEntry(LogIndex(1)).getOrElse { arrow.core.None }
            retrieved.isSome() shouldBe true
            retrieved.getOrNull()!!.term shouldBe Term(1)
        }

        test("getEntries should retrieve range of entries") {
            val storage = InMemoryLogStorage()

            val entries =
                listOf(
                    LogEntry(Term(1), LogIndex(1), "command1".toByteArray()),
                    LogEntry(Term(1), LogIndex(2), "command2".toByteArray()),
                    LogEntry(Term(2), LogIndex(3), "command3".toByteArray()),
                )

            storage.appendAll(entries)

            val range = storage.getEntries(LogIndex(1), LogIndex(2)).getOrElse { emptyList() }
            range.size shouldBe 2
            range[0].index shouldBe LogIndex(1)
            range[1].index shouldBe LogIndex(2)
        }

        test("deleteFrom should remove entries from index") {
            val storage = InMemoryLogStorage()

            val entries =
                listOf(
                    LogEntry(Term(1), LogIndex(1), "command1".toByteArray()),
                    LogEntry(Term(1), LogIndex(2), "command2".toByteArray()),
                    LogEntry(Term(2), LogIndex(3), "command3".toByteArray()),
                )

            storage.appendAll(entries)
            storage.deleteFrom(LogIndex(2))

            storage.size().getOrElse { 0L } shouldBe 1L
            storage.getLastIndex().getOrElse { LogIndex.ZERO } shouldBe LogIndex(1)
        }
    })
