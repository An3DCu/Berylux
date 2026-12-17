package com.anadcurukovic.berylux.core.database

import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.ProfileEntity
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate

/** Every change to a synced thing waits in the outbox, written in the change's own transaction. */
@RunWith(RobolectricTestRunner::class)
class OutboxTest {
    private lateinit var db: BeryluxDatabase
    private val created = Instant.parse("2026-11-06T09:00:00Z")
    private val later = Instant.parse("2026-11-06T18:00:00Z")
    private val today = LocalDate.of(2026, 11, 6)

    @Before
    fun open() {
        db = seededInMemoryDatabase()
    }

    @After
    fun close() {
        db.close()
    }

    private suspend fun waiting(): List<OutboxEntity> = db.syncDao().waiting()

    private suspend fun seqOf(kind: ChangeKind, entity: String): Long =
        waiting().single { it.kind == kind && it.entity == entity }.seq

    private suspend fun newProfile(): Long =
        db.profileDao().insertMarked(ProfileEntity(name = "Guest", pickSeed = 42, createdAt = created))

    private suspend fun accept(profileId: Long, challengeId: Long, syncId: String, on: LocalDate = today): Long =
        db.caseDao().insertMarked(
            CaseEntity(
                profileId = profileId,
                challengeId = challengeId,
                status = CaseStatus.OPEN,
                isDaily = false,
                acceptedAt = created,
                acceptedOn = on,
                syncId = syncId,
            ),
        )

    private suspend fun newOwn(syncId: String = OWN): Long = db.challengeDao().insertCustom(
        ChallengeEntity(
            categoryId = MY_CASES_CATEGORY_ID,
            title = "Call grandma",
            description = "",
            difficulty = Difficulty.EASY,
            isCustom = true,
            syncId = syncId,
            updatedAt = created,
        ),
    )

    private fun long(sql: String, vararg args: Any): Long? = db.query(sql, args).use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }

    @Test
    fun `a new profile, its rename and its new sigil wait, and Lux doesn't`() = runTest {
        val id = newProfile()
        val first = seqOf(ChangeKind.PROFILE, OutboxEntity.PROFILE)

        db.profileDao().renameMarked(id, "Noir", later)
        val renamed = seqOf(ChangeKind.PROFILE, OutboxEntity.PROFILE)
        db.profileDao().addLux(id, 25)
        val afterLux = seqOf(ChangeKind.PROFILE, OutboxEntity.PROFILE)
        db.profileDao().setSigilSeedMarked(id, 7, later.plusSeconds(60))

        assertThat(waiting()).hasSize(1)
        assertThat(renamed).isGreaterThan(first)
        assertThat(afterLux).isEqualTo(renamed)
        assertThat(seqOf(ChangeKind.PROFILE, OutboxEntity.PROFILE)).isGreaterThan(afterLux)
        assertThat(db.profileDao().observeFirst().first()!!.updatedAt).isEqualTo(later.plusSeconds(60))
    }

    @Test
    fun `each change to a case waits, with its time`() = runTest {
        val profileId = newProfile()
        val closing = accept(profileId, challengeId = 1, syncId = CASE_A)
        val dropping = accept(profileId, challengeId = 2, syncId = CASE_B)
        val accepted = seqOf(ChangeKind.CASE, CASE_A)

        db.caseDao().closeAndPay(closing, at = later, on = today, lux = 10)
        db.caseDao().dropAndCharge(dropping, penalty = 5, at = later.plusSeconds(60))

        val cases = db.caseDao().observeAll(profileId).first().associate { it.case.syncId to it.case }
        assertThat(cases.getValue(CASE_A).updatedAt).isEqualTo(later)
        assertThat(cases.getValue(CASE_B).updatedAt).isEqualTo(later.plusSeconds(60))
        assertThat(seqOf(ChangeKind.CASE, CASE_A)).isGreaterThan(accepted)
        assertThat(waiting().map { it.kind to it.entity }).containsExactly(
            ChangeKind.PROFILE to OutboxEntity.PROFILE,
            ChangeKind.CASE to CASE_A,
            ChangeKind.CASE to CASE_B,
        ).inOrder()
    }

    @Test
    fun `a close or a drop that doesn't happen marks nothing`() = runTest {
        val profileId = newProfile()
        val caseId = accept(profileId, challengeId = 1, syncId = CASE_A)
        db.caseDao().closeAndPay(caseId, at = later, on = today, lux = 10)
        val closed = seqOf(ChangeKind.CASE, CASE_A)

        assertThat(db.caseDao().closeAndPay(caseId, at = later, on = today, lux = 10)).isFalse()
        assertThat(db.caseDao().dropAndCharge(caseId, penalty = 5, at = later)).isFalse()

        assertThat(seqOf(ChangeKind.CASE, CASE_A)).isEqualTo(closed)
    }

    @Test
    fun `going cold marks exactly the cases that went cold`() = runTest {
        val profileId = newProfile()
        accept(profileId, challengeId = 1, syncId = CASE_A, on = today.minusDays(1))
        val closedYesterday = accept(profileId, challengeId = 2, syncId = CASE_B, on = today.minusDays(1))
        db.caseDao().closeAndPay(closedYesterday, at = created, on = today.minusDays(1), lux = 10)
        accept(profileId, challengeId = 3, syncId = CASE_C)
        accept(profileId, challengeId = 4, syncId = CASE_D, on = today.minusDays(2))
        val before = waiting().maxOf { it.seq }

        assertThat(db.caseDao().markColdBefore(profileId, today, later)).isEqualTo(2)

        assertThat(waiting().filter { it.seq > before }.map { it.entity }).containsExactly(CASE_A, CASE_D)
        val cold = db.caseDao().observeAll(profileId).first().filter { it.case.status == CaseStatus.COLD }
        assertThat(cold.map { it.case.updatedAt }.distinct()).containsExactly(later)
    }

    @Test
    fun `a new or edited own challenge waits, and an edit to a built-in one changes nothing`() = runTest {
        val id = newOwn()
        val added = seqOf(ChangeKind.OWN_CHALLENGE, OWN)

        assertThat(db.challengeDao().updateCustomMarked(id, "Call grandpa", "", later)).isEqualTo(1)
        assertThat(db.challengeDao().updateCustomMarked(1, "Not mine", "", later)).isEqualTo(0)

        assertThat(seqOf(ChangeKind.OWN_CHALLENGE, OWN)).isGreaterThan(added)
        assertThat(waiting().map { it.kind }).containsExactly(ChangeKind.OWN_CHALLENGE)
        assertThat(long("SELECT updated_at FROM challenges WHERE id = ?", id)).isEqualTo(later.toEpochMilli())
    }

    @Test
    fun `deleting an own challenge marks it, and its cases go with their waiting rows`() = runTest {
        val profileId = newProfile()
        val own = newOwn()
        accept(profileId, own, syncId = CASE_A)
        accept(profileId, own, syncId = CASE_B)
        accept(profileId, challengeId = 1, syncId = CASE_C)

        assertThat(db.challengeDao().deleteCustom(own, later)).isEqualTo(1)

        assertThat(waiting().map { it.kind to it.entity }).containsExactly(
            ChangeKind.PROFILE to OutboxEntity.PROFILE,
            ChangeKind.CASE to CASE_C,
            ChangeKind.OWN_CHALLENGE to OWN,
        ).inOrder()
        assertThat(db.caseDao().observeAll(profileId).first().map { it.case.syncId }).containsExactly(CASE_C)
        assertThat(long("SELECT deleted_at FROM challenges WHERE id = ?", own)).isEqualTo(later.toEpochMilli())
        // Gone to every reader, and it can't be edited or deleted again.
        assertThat(db.challengeDao().get(own)).isNull()
        assertThat(db.challengeDao().observeCustom().first()).isEmpty()
        assertThat(db.challengeDao().observeAll().first().map { it.id }).doesNotContain(own)
        assertThat(db.challengeDao().updateCustomMarked(own, "Back", "", later)).isEqualTo(0)
        assertThat(db.challengeDao().deleteCustom(own, later)).isEqualTo(0)
    }

    @Test
    fun `a commendation waits once, when it's first unlocked`() = runTest {
        val profileId = newProfile()
        db.achievementDao().unlockMarked(AchievementUnlockEntity(profileId, "first_case", created))
        val first = seqOf(ChangeKind.COMMENDATION, "first_case")

        val again = db.achievementDao().unlockMarked(AchievementUnlockEntity(profileId, "first_case", later))

        assertThat(again).isEqualTo(-1L)
        assertThat(seqOf(ChangeKind.COMMENDATION, "first_case")).isEqualTo(first)
    }

    @Test
    fun `the sync ids belong to one account at a time, and each account keeps its cursor`() = runTest {
        val sync = db.syncDao()
        assertThat(sync.owner()).isNull()
        assertThat(sync.cursor(ACCOUNT_A)).isNull()

        sync.setOwner(ACCOUNT_A)
        sync.setCursor(ACCOUNT_A, 41)
        sync.setOwner(ACCOUNT_B)
        sync.setCursor(ACCOUNT_B, 7)

        assertThat(sync.owner()).isEqualTo(ACCOUNT_B)
        assertThat(sync.cursor(ACCOUNT_A)).isEqualTo(41)
        assertThat(sync.cursor(ACCOUNT_B)).isEqualTo(7)
        sync.setOwner(ACCOUNT_A)
        assertThat(sync.owner()).isEqualTo(ACCOUNT_A)
        assertThat(sync.cursor(ACCOUNT_A)).isEqualTo(41)
    }

    @Test
    fun `the waiting count follows the outbox`() = runTest {
        assertThat(db.syncDao().observeWaitingCount().first()).isEqualTo(0)
        val profileId = newProfile()
        accept(profileId, challengeId = 1, syncId = CASE_A)

        assertThat(db.syncDao().observeWaitingCount().first()).isEqualTo(2)
    }

    private companion object {
        const val OWN = "00000000-0000-4000-8000-0000000000a1"
        const val CASE_A = "00000000-0000-4000-8000-0000000000c1"
        const val CASE_B = "00000000-0000-4000-8000-0000000000c2"
        const val CASE_C = "00000000-0000-4000-8000-0000000000c3"
        const val CASE_D = "00000000-0000-4000-8000-0000000000c4"
        const val ACCOUNT_A = "11111111-1111-4111-8111-111111111111"
        const val ACCOUNT_B = "22222222-2222-4222-8222-222222222222"
    }
}
