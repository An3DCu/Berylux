package com.anadcurukovic.berylux.core.database

import com.anadcurukovic.berylux.core.database.entity.AchievementUnlockEntity
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.ProfileEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchRowEntity
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * The phone's file as a whole: what it holds, new ids for an account that doesn't hold it, and
 * emptied for one that does.
 */
@RunWith(RobolectricTestRunner::class)
class FileDaoTest {
    private lateinit var db: BeryluxDatabase
    private val at = Instant.parse("2026-12-18T12:00:00Z")
    private val today = LocalDate.of(2026, 12, 18)
    private var profileId = 0L
    private var keptOwn = 0L

    @Before
    fun open() = runBlocking {
        db = seededInMemoryDatabase()
        profileId = db.profileDao()
            .insertMarked(ProfileEntity(name = "Marlowe", lux = 38, pickSeed = 42, createdAt = at))
    }

    @After
    fun close() {
        db.close()
    }

    private suspend fun own(title: String) = db.challengeDao().insertCustom(
        ChallengeEntity(
            categoryId = MY_CASES_CATEGORY_ID,
            title = title,
            description = "",
            difficulty = Difficulty.EASY,
            isCustom = true,
            syncId = UUID.randomUUID().toString(),
            updatedAt = at,
        ),
    )

    private suspend fun case(challengeId: Long) = db.caseDao().insertMarked(
        CaseEntity(
            profileId = profileId,
            challengeId = challengeId,
            status = CaseStatus.OPEN,
            isDaily = false,
            acceptedAt = at,
            acceptedOn = today,
            syncId = UUID.randomUUID().toString(),
        ),
    )

    /**
     * An own challenge with a case, a deleted own challenge, a case on a built-in, a commendation,
     * and a batch in flight.
     */
    private suspend fun fillAndSync() {
        keptOwn = own("Call grandma")
        case(keptOwn)
        db.challengeDao().deleteCustom(own("Write a letter"), at)
        case(challengeId = 1)
        db.achievementDao().unlockMarked(AchievementUnlockEntity(profileId, "first_case", at))
        db.syncDao().setOwner(OLD)
        db.syncDao().setServerLux(OLD, 58)
        db.syncDao().freeze(
            SyncBatchEntity("key-1", OLD, "{}"),
            listOf(SyncBatchRowEntity("key-1", 0, ChangeKind.PROFILE, "profile", 1)),
        )
        val waitingCase = db.syncDao().waiting().first { it.kind == ChangeKind.CASE }
        db.syncDao().park(waitingCase.kind, waitingCase.entity, waitingCase.seq)
    }

    private suspend fun caseIds() = db.caseDao().observeAll(profileId).first().map { it.case.syncId }.toSet()

    private suspend fun ownIds() = db.challengeDao().observeCustom().first().map { it.syncId }.toSet()

    @Test
    fun `a case, an own challenge or a commendation make a file, a deleted own challenge doesn't`() = runTest {
        assertThat(db.fileDao().phoneHasFile()).isFalse()
        db.challengeDao().deleteCustom(own("Gone"), at)
        assertThat(db.fileDao().phoneHasFile()).isFalse()

        db.achievementDao().unlockMarked(AchievementUnlockEntity(profileId, "first_case", at))

        assertThat(db.fileDao().phoneHasFile()).isTrue()
    }

    @Test
    fun `sent as new, every id is new and everything waits again in the order it goes up`() = runTest {
        fillAndSync()
        val oldCases = caseIds()
        val oldOwn = ownIds()
        val profileAt = Instant.parse("2026-12-18T21:18:58.419877Z")

        db.fileDao().sendAsNew(NEW, cursor = 20, fileStart = "2026-12-18T21:18:58.419877Z", profileAt = profileAt)

        val newCases = caseIds()
        val newOwn = ownIds()
        assertThat(newCases).hasSize(2)
        assertThat(newCases.intersect(oldCases)).isEmpty()
        assertThat(newOwn).hasSize(1)
        assertThat(newOwn.intersect(oldOwn)).isEmpty()
        // The deleted own challenge is gone outright: nothing on the new account ever held it.
        assertThat(db.challengeDao().observeAll().first().count { it.isCustom }).isEqualTo(1)
        val waiting = db.syncDao().waiting()
        assertThat(waiting.map { it.kind }).containsExactly(
            ChangeKind.PROFILE,
            ChangeKind.OWN_CHALLENGE,
            ChangeKind.CASE,
            ChangeKind.CASE,
            ChangeKind.COMMENDATION,
        ).inOrder()
        assertThat(waiting.none { it.parked }).isTrue()
        assertThat(waiting.filter { it.kind == ChangeKind.CASE }.map { it.entity }.toSet()).isEqualTo(newCases)
        assertThat(db.syncDao().frozen()).isNull()
        assertThat(db.syncDao().owner()).isEqualTo(NEW)
        val row = db.syncDao().accountRow(NEW)!!
        // The file start keeps its microseconds as text. The profile's time goes through Room's Instant
        // column, in milliseconds: .419, and the next push is stamped at .420, still after .419877.
        assertThat(listOf(row.cursor, row.fileStartedAt, row.serverProfileAt, row.serverLux, row.pushedSettings))
            .containsExactly(20L, "2026-12-18T21:18:58.419877Z", Instant.parse("2026-12-18T21:18:58.419Z"), null, null)
            .inOrder()
        assertThat(db.profileDao().observeFirst().first()!!.lux).isEqualTo(38)
    }

    @Test
    fun `taking the account's file empties this phone's, and the profile takes the next one pulled`() = runTest {
        fillAndSync()

        db.fileDao().takeAccounts(
            NEW,
            fileStart = "2026-12-18T21:18:57.499713Z",
            settings = "Europe/Sarajevo|4|null|null",
        )

        assertThat(caseIds()).isEmpty()
        assertThat(db.challengeDao().observeAll().first().none { it.isCustom }).isTrue()
        assertThat(db.achievementDao().observeUnlocked(profileId).first()).isEmpty()
        assertThat(db.syncDao().waiting()).isEmpty()
        assertThat(db.syncDao().frozen()).isNull()
        val profile = db.profileDao().observeFirst().first()!!
        assertThat(profile.lux).isEqualTo(0)
        assertThat(profile.updatedAt).isEqualTo(Instant.EPOCH)
        assertThat(db.syncDao().owner()).isEqualTo(NEW)
        val row = db.syncDao().accountRow(NEW)!!
        assertThat(listOf(row.cursor, row.fileStartedAt, row.serverLux, row.pushedSettings))
            .containsExactly(0L, "2026-12-18T21:18:57.499713Z", null, "Europe/Sarajevo|4|null|null")
            .inOrder()
    }

    private companion object {
        const val OLD = "11111111-1111-4111-8111-111111111111"
        const val NEW = "22222222-2222-4222-8222-222222222222"
    }
}
