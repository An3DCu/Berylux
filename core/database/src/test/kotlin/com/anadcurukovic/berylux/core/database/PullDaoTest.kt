package com.anadcurukovic.berylux.core.database

import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.ChallengeEntity
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.ProfileEntity
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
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

/** What a pull writes. None of it goes in the outbox: that holds this phone's own changes. */
@RunWith(RobolectricTestRunner::class)
class PullDaoTest {
    private lateinit var db: BeryluxDatabase
    private val earlier = Instant.parse("2026-12-18T09:00:00Z")
    private val later = Instant.parse("2026-12-18T18:00:00Z")
    private val today = LocalDate.of(2026, 12, 18)
    private var profileId = 0L

    @Before
    fun open() = kotlinx.coroutines.runBlocking {
        db = seededInMemoryDatabase()
        profileId = db.profileDao().insert(ProfileEntity(name = "Guest", pickSeed = 42, createdAt = earlier))
    }

    @After
    fun close() {
        db.close()
    }

    private suspend fun apply(vararg changes: PulledChange): PulledChange.Profile? {
        val page = PullPage(changes.toList(), cursor = 7, more = false, lux = 25)
        return db.pullDao().applyPage(ACCOUNT, page, emptyMap(), later)
    }

    private suspend fun ownHere(title: String = "Call grandma") = db.challengeDao().insertCustom(
        ChallengeEntity(
            categoryId = MY_CASES_CATEGORY_ID,
            title = title,
            description = "",
            difficulty = Difficulty.EASY,
            isCustom = true,
            syncId = OWN,
            updatedAt = earlier,
        ),
    )

    private suspend fun caseHere(challengeId: Long, syncId: String) = db.caseDao().insertMarked(
        CaseEntity(
            profileId = profileId,
            challengeId = challengeId,
            status = CaseStatus.OPEN,
            isDaily = false,
            acceptedAt = earlier,
            acceptedOn = today,
            syncId = syncId,
        ),
    )

    @Test
    fun `a page moves the cursor and keeps the server's Lux`() = runTest {
        apply()

        assertThat(db.syncDao().cursor(ACCOUNT)).isEqualTo(7L)
        assertThat(db.syncDao().accountRow(ACCOUNT)!!.serverLux).isEqualTo(25)
    }

    @Test
    fun `an own challenge takes the later edit, and one deleted here stays deleted`() = runTest {
        val id = ownHere()

        apply(PulledChange.OwnChallenge(OWN, "Older", "", earlier.minusSeconds(60)))
        assertThat(db.challengeDao().get(id)!!.title).isEqualTo("Call grandma")
        apply(PulledChange.OwnChallenge(OWN, "Call grandpa", "", later))
        assertThat(db.challengeDao().get(id)!!.title).isEqualTo("Call grandpa")

        db.challengeDao().deleteCustom(id, later)
        apply(PulledChange.OwnChallenge(OWN, "Back again", "", later.plusSeconds(60)))
        assertThat(db.challengeDao().get(id)).isNull()
    }

    @Test
    fun `a gone case goes with its waiting row`() = runTest {
        caseHere(challengeId = 1, syncId = CASE)

        apply(PulledChange.Gone(PulledChange.Kind.CASE, CASE))

        assertThat(db.caseDao().observeAll(profileId).first()).isEmpty()
        assertThat(db.syncDao().waiting().map { it.entity }).doesNotContain(CASE)
    }

    @Test
    fun `a gone own challenge is marked deleted, and its cases go with their waiting rows`() = runTest {
        val id = ownHere()
        caseHere(challengeId = id, syncId = CASE)
        caseHere(challengeId = 1, syncId = OTHER_CASE)

        apply(PulledChange.Gone(PulledChange.Kind.OWN_CHALLENGE, OWN))

        assertThat(db.challengeDao().get(id)).isNull()
        assertThat(db.caseDao().observeAll(profileId).first().map { it.case.syncId }).containsExactly(OTHER_CASE)
        assertThat(db.syncDao().waiting().map { it.entity }).containsExactly(OTHER_CASE)
    }

    @Test
    fun `a case on an own challenge this phone doesn't have is left for a later page`() = runTest {
        apply(PulledChange.Case(CASE, null, OWN, CaseStatus.OPEN, false, earlier, today, null, null, earlier))

        assertThat(db.caseDao().observeAll(profileId).first()).isEmpty()
    }

    @Test
    fun `a pulled profile is taken only when it's newer, with the board switch kept`() = runTest {
        db.syncDao().remember(ACCOUNT)

        val older = apply(PulledChange.Profile("Old name", 1, 42, 4, null, null, true, earlier.minusSeconds(60)))
        val newer = apply(PulledChange.Profile("Spade", 9, 42, 4, null, null, true, later))

        assertThat(older).isNull()
        assertThat(newer!!.name).isEqualTo("Spade")
        val profile = db.profileDao().observeFirst().first()!!
        assertThat(profile.name).isEqualTo("Spade")
        assertThat(profile.sigilSeed).isEqualTo(9)
        assertThat(db.syncDao().accountRow(ACCOUNT)!!.onLeaderboard).isTrue()
        assertThat(db.syncDao().waiting()).isEmpty()
    }

    @Test
    fun `a board switch waiting to go isn't undone by a pull, and the server's is taken once nothing waits`() =
        runTest {
            db.syncDao().remember(ACCOUNT)

            db.profileDao().setOnBoardMarked(ACCOUNT, true, later)

            // The switch is the profile's change: its time moves to the flip, and it waits to go up.
            assertThat(db.profileDao().observeFirst().first()!!.updatedAt).isEqualTo(later)
            assertThat(db.syncDao().waiting().map { it.kind }).containsExactly(ChangeKind.PROFILE)
            apply(PulledChange.Profile("Guest", 0, 42, 4, null, null, false, earlier))
            assertThat(db.syncDao().accountRow(ACCOUNT)!!.onLeaderboard).isTrue()
            assertThat(db.syncDao().accountRow(ACCOUNT)!!.serverProfileAt).isEqualTo(earlier)

            db.syncDao().forget(ChangeKind.PROFILE, OutboxEntity.PROFILE)
            apply(PulledChange.Profile("Guest", 0, 42, 4, null, null, false, earlier))
            assertThat(db.syncDao().accountRow(ACCOUNT)!!.onLeaderboard).isFalse()
        }

    @Test
    fun `a newer pulled profile brings its pick seed`() = runTest {
        apply(PulledChange.Profile("Spade", 9, 77, 4, null, null, false, later))

        assertThat(db.profileDao().observeFirst().first()!!.pickSeed).isEqualTo(77)
    }

    @Test
    fun `the file start is kept from the first page that brings it, and not moved by a later one`() = runTest {
        val first = Instant.parse("2026-12-18T21:18:57.499713Z")
        db.pullDao().applyPage(ACCOUNT, PullPage(emptyList(), 1, false, null, fileStartedAt = first), emptyMap(), later)
        db.pullDao().applyPage(
            ACCOUNT,
            PullPage(emptyList(), 2, false, null, fileStartedAt = first.plusSeconds(1)),
            emptyMap(),
            later,
        )

        assertThat(db.syncDao().accountRow(ACCOUNT)!!.fileStartedAt).isEqualTo("2026-12-18T21:18:57.499713Z")
    }

    private companion object {
        const val ACCOUNT = "11111111-1111-4111-8111-111111111111"
        const val OWN = "00000000-0000-4000-8000-0000000000a1"
        const val CASE = "00000000-0000-4000-8000-0000000000c1"
        const val OTHER_CASE = "00000000-0000-4000-8000-0000000000c2"
    }
}
