package com.anadcurukovic.berylux.core.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant

/** The sign-in's one decision, row by row. The file starts carry microseconds, as the API sends them. */
class FileRulesTest {
    private val start = Instant.parse("2026-12-18T21:18:57.499713Z")
    private val started = Instant.parse("2026-12-18T21:18:58.419877Z")

    private fun step(owns: Boolean, kept: Instant?, phone: Boolean, account: Boolean) =
        FileRules.step(
            ownsIds = owns,
            keptStart = kept,
            serverStart = start,
            phoneHasFile = phone,
            accountHasFile = account,
        )

    @Test
    fun `this account's ids and the same file start carry on, files or not`() {
        for (phone in listOf(true, false)) {
            for (account in listOf(true, false)) {
                assertThat(step(owns = true, kept = start, phone = phone, account = account))
                    .isEqualTo(FileStep.CARRY_ON)
            }
        }
    }

    @Test
    fun `a file start one microsecond off is another file`() {
        val off = start.plusNanos(1_000)
        assertThat(step(owns = true, kept = off, phone = true, account = true)).isEqualTo(FileStep.ASK)
    }

    @Test
    fun `a start the phone never kept counts as changed`() {
        assertThat(step(owns = true, kept = null, phone = true, account = true)).isEqualTo(FileStep.ASK)
        assertThat(step(owns = true, kept = null, phone = true, account = false)).isEqualTo(FileStep.SEND_PHONES)
    }

    @Test
    fun `the file started over elsewhere, or another account's ids, decide by who has a file`() {
        for ((owns, kept) in listOf(true to started, false to start, false to null)) {
            assertThat(step(owns, kept, phone = true, account = true)).isEqualTo(FileStep.ASK)
            assertThat(step(owns, kept, phone = true, account = false)).isEqualTo(FileStep.SEND_PHONES)
            assertThat(step(owns, kept, phone = false, account = true)).isEqualTo(FileStep.TAKE_ACCOUNTS)
            assertThat(step(owns, kept, phone = false, account = false)).isEqualTo(FileStep.TAKE_ACCOUNTS)
        }
    }
}
