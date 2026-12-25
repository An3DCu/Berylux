package com.anadcurukovic.berylux.core.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anadcurukovic.berylux.core.data.OfflineAchievementRepository
import com.anadcurukovic.berylux.core.data.OfflineCaseRepository
import com.anadcurukovic.berylux.core.data.OfflineChallengeRepository
import com.anadcurukovic.berylux.core.data.OfflineProfileRepository
import com.anadcurukovic.berylux.core.database.BeryluxDatabase
import com.anadcurukovic.berylux.core.database.entity.CaseEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchEntity
import com.anadcurukovic.berylux.core.database.seed.SeedCallback
import com.anadcurukovic.berylux.core.database.seed.SeedData
import com.anadcurukovic.berylux.core.datastore.SettingsDataSource
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.model.PushedChange
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** One sync against a server the test plays. Every count is worked out from what each test writes. */
@RunWith(RobolectricTestRunner::class)
class SyncerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, BeryluxDatabase::class.java)
        .addCallback(SeedCallback { context.assets.open(SeedData.ASSET_PATH).use(SeedData::parse) })
        .allowMainThreadQueries()
        .build()

    private val now = Instant.parse("2026-12-18T12:00:00Z")
    private val today = LocalDate.of(2026, 12, 18)
    private val time = object : TimeSource {
        override fun now() = now
        override fun zone(): ZoneId = ZoneId.of("Europe/Sarajevo")
    }
    private val settings by lazy {
        SettingsDataSource(PreferenceDataStoreFactory.create { folder.newFile("settings.preferences_pb") })
    }
    private val server = FakeSyncServer()
    private val profiles = OfflineProfileRepository(db.profileDao(), time, db.syncDao(), server)
    private val challenges = OfflineChallengeRepository(db.categoryDao(), db.challengeDao(), time)
    private val cases = OfflineCaseRepository(db.caseDao(), time)
    private val achievements = OfflineAchievementRepository(db.achievementDao())

    /** A fresh syncer over the same database: what the app has after being closed and opened again. */
    private fun syncer() = Syncer(
        server = server,
        sync = db.syncDao(),
        settings = settings,
        changes = OutgoingChanges(db.profileDao(), db.pullDao(), db.syncDao()),
        pages = PageApplier(db.pullDao(), db.challengeDao(), db.syncDao(), db.profileDao()),
        time = time,
    )

    @After
    fun close() = db.close()

    private fun kinds(body: String): List<String> {
        val changes = JSONObject(body).getJSONArray("changes")
        return List(changes.length()) { changes.getJSONObject(it).getString("kind") }
    }

    private fun key(body: String): String = JSONObject(body).getString("key")

    private fun firstProfile(body: String): JSONObject =
        JSONObject(body).getJSONArray("changes").getJSONObject(0).getJSONObject("profile")

    /** A guest with one Easy case on built-in challenge 1, signed in to the account that owns the ids. */
    private suspend fun signedInWithACase(): Long {
        val profile = profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        return cases.accept(profile.id, challengeId = 1, isDaily = false, at = now, on = today)
    }

    private suspend fun waiting() = db.syncDao().waiting()

    @Test
    fun `a guest or an account that doesn't own the ids syncs nothing`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)

        assertThat(syncer().sync()).isEqualTo(SyncRun.Stopped)
        server.signOut()
        assertThat(syncer().sync()).isEqualTo(SyncRun.Stopped)

        assertThat(server.pushed).isEmpty()
        assertThat(server.pulledAfter).isEmpty()
    }

    @Test
    fun `the syncing account is the signed-in one, only once it owns the ids`() = runTest {
        val syncer = syncer()
        profiles.createGuest("Marlowe", pickSeed = 42)
        assertThat(syncer.syncingAccount.first()).isNull()

        db.syncDao().setOwner("22222222-2222-4222-8222-222222222222")
        assertThat(syncer.syncingAccount.first()).isNull()

        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        assertThat(syncer.syncingAccount.first()).isEqualTo(FakeSyncServer.ACCOUNT)

        server.signOut()
        assertThat(syncer.syncingAccount.first()).isNull()
    }

    @Test
    fun `a new change is one that raises the outbox's number, not what waits at start or a push emptying it`() =
        runTest {
            // 3 waits at start, a push empties the outbox, then 4. A new start with nothing waiting, then 1.
            assertThat(risesOf(flowOf(3L, null, 4L, 4L, null, 6L)).toList()).containsExactly(4L, 6L).inOrder()
            assertThat(risesOf(flowOf(null, 1L)).toList()).containsExactly(1L)
        }

    @Test
    fun `a change made during the pull goes up in the same sync`() = runTest {
        signedInWithACase()
        val profileId = profiles.profile.first()!!.id
        server.pullAnswers += { after ->
            runBlocking { profiles.rename(profileId, "Spade") }
            page(after, more = false, lux = null)
        }

        assertThat(syncer().sync()).isEqualTo(SyncRun.Done)

        assertThat(server.pushed.map(::kinds)).containsExactly(listOf("profile", "case"), listOf("profile")).inOrder()
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a change made after a sync's last look is left for another run`() = runTest {
        signedInWithACase()
        val syncer = syncer()
        assertThat(syncer.sync()).isEqualTo(SyncRun.Done)
        assertThat(syncer.changesLeft()).isFalse()

        profiles.rename(profiles.profile.first()!!.id, "Spade")
        assertThat(syncer.changesLeft()).isTrue()

        assertThat(syncer.sync()).isEqualTo(SyncRun.Done)
        assertThat(syncer.changesLeft()).isFalse()
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a change made in the third round is left for another run`() = runTest {
        signedInWithACase()
        val profileId = profiles.profile.first()!!.id
        listOf("Spade", "Archer", "Marple").forEach { name ->
            server.pullAnswers += { after ->
                runBlocking { profiles.rename(profileId, name) }
                page(after, more = false, lux = null)
            }
        }
        val syncer = syncer()

        assertThat(syncer.sync()).isEqualTo(SyncRun.Done)

        // The first push has the case, then Spade and Archer go. Marple came during the third pull.
        assertThat(server.pushed).hasSize(3)
        assertThat(firstProfile(server.pushed.last()).getString("name")).isEqualTo("Archer")
        assertThat(syncer.changesLeft()).isTrue()
    }

    @Test
    fun `the board switch the server last sent goes back with the next profile`() = runTest {
        signedInWithACase()
        val later = now.plusSeconds(3600)
        server.pullAnswers += {
            page(4, more = false, lux = null, PulledChange.Profile("Marlowe", 42, 42, 4, null, null, true, later))
        }
        syncer().sync()

        profiles.rename(profiles.profile.first()!!.id, "Spade")
        syncer().sync()

        assertThat(firstProfile(server.pushed.last()).getBoolean("onLeaderboard")).isTrue()
    }

    @Test
    fun `a board switch goes up with the profile in the next sync, and nothing else waits after`() = runTest {
        signedInWithACase()
        syncer().sync()

        db.profileDao().setOnBoardMarked(FakeSyncServer.ACCOUNT, true, now.plusSeconds(60))
        syncer().sync()

        assertThat(kinds(server.pushed.last())).containsExactly("profile")
        assertThat(firstProfile(server.pushed.last()).getBoolean("onLeaderboard")).isTrue()
        assertThat(firstProfile(server.pushed.last()).getString("updatedAt")).isEqualTo("2026-12-18T12:01:00Z")
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a board switch flipped during the pull isn't undone by the page, and goes up in the same sync`() = runTest {
        signedInWithACase()
        server.pullAnswers += {
            runBlocking { db.profileDao().setOnBoardMarked(FakeSyncServer.ACCOUNT, true, now.plusSeconds(60)) }
            page(4, more = false, lux = null, PulledChange.Profile("Marlowe", 42, 42, 4, null, null, false, now))
        }

        syncer().sync()

        assertThat(db.syncDao().accountRow(FakeSyncServer.ACCOUNT)!!.onLeaderboard).isTrue()
        assertThat(firstProfile(server.pushed.last()).getBoolean("onLeaderboard")).isTrue()
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `what waits goes up, the sent rows go, and the pull runs after`() = runTest {
        signedInWithACase()

        assertThat(syncer().sync()).isEqualTo(SyncRun.Done)

        assertThat(server.pushed).hasSize(1)
        assertThat(kinds(server.pushed.single())).containsExactly("profile", "case").inOrder()
        assertThat(waiting()).isEmpty()
        assertThat(server.pulledAfter).containsExactly(0L)
    }

    @Test
    fun `a batch is sent again unchanged after the connection drops`() = runTest {
        signedInWithACase()
        server.pushAnswers += { PushAnswer.NoConnection }

        assertThat(syncer().sync()).isEqualTo(SyncRun.Retry)
        assertThat(waiting()).hasSize(2)
        // The app closed and opened again: the same key and body.
        assertThat(syncer().sync()).isEqualTo(SyncRun.Done)

        assertThat(server.pushed).hasSize(2)
        assertThat(server.pushed[1]).isEqualTo(server.pushed[0])
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a change made while its batch was in flight goes in the next batch`() = runTest {
        signedInWithACase()
        val profileId = profiles.profile.first()!!.id
        server.pushAnswers += { body ->
            runBlocking { profiles.rename(profileId, "Spade") }
            FakeSyncServer.allChanged(body)
        }

        assertThat(syncer().sync()).isEqualTo(SyncRun.Done)

        assertThat(server.pushed.map(::kinds)).containsExactly(listOf("profile", "case"), listOf("profile")).inOrder()
        assertThat(firstProfile(server.pushed[1]).getString("name")).isEqualTo("Spade")
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a change ahead of the server's clock waits for the next run, under a new key`() = runTest {
        signedInWithACase()
        server.pushAnswers += {
            PushAnswer.Answered(
                listOf(
                    PushedChange(0, PushedChange.Outcome.CHANGED),
                    PushedChange(1, PushedChange.Outcome.REFUSED, mapOf("case.acceptedAt" to "in_future")),
                ),
            )
        }

        val first = syncer()
        assertThat(first.sync()).isEqualTo(SyncRun.Done)
        assertThat(server.pushed).hasSize(1)
        assertThat(waiting().map { it.kind.name to it.parked }).containsExactly("CASE" to false)
        // Held, not newer. A run booked for it would try again every few seconds until the clocks agree.
        assertThat(first.changesLeft()).isFalse()

        syncer().sync()

        assertThat(server.pushed).hasSize(2)
        assertThat(kinds(server.pushed[1])).containsExactly("case")
        assertThat(key(server.pushed[1])).isNotEqualTo(key(server.pushed[0]))
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `any other refusal is set aside, never sent again, and not counted until the thing changes`() = runTest {
        val caseId = signedInWithACase()
        server.pushAnswers += {
            PushAnswer.Answered(
                listOf(
                    PushedChange(0, PushedChange.Outcome.CHANGED),
                    PushedChange(1, PushedChange.Outcome.REFUSED, mapOf("case.challengeId" to "unknown")),
                ),
            )
        }

        syncer().sync()
        syncer().sync()

        assertThat(server.pushed).hasSize(1)
        assertThat(waiting().single().parked).isTrue()
        assertThat(db.syncDao().observeWaitingCount().first()).isEqualTo(0)
        // Closed later, it waits again.
        cases.close(caseId, at = now, on = today, luxEarned = 10)
        assertThat(db.syncDao().observeWaitingCount().first()).isEqualTo(1)
        syncer().sync()
        assertThat(kinds(server.pushed.last())).containsExactly("case")
    }

    @Test
    fun `an own challenge goes before the cases that name it, whatever order they changed in`() = runTest {
        val profile = profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        val own = challenges.addCustom("Call grandma", "")
        cases.accept(profile.id, own, isDaily = false, at = now, on = today)
        challenges.updateCustom(own, "Call grandpa", "")

        syncer().sync()

        assertThat(kinds(server.pushed.single())).containsExactly("profile", "ownChallenge", "case").inOrder()
    }

    @Test
    fun `a batch holds at most 100 changes`() = runTest {
        val profile = profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        repeat(150) { cases.accept(profile.id, challengeId = 1, isDaily = false, at = now, on = today) }

        syncer().sync()

        // The profile and 150 cases: 100, then 51.
        assertThat(server.pushed.map { FakeSyncServer.count(it) }).containsExactly(100, 51).inOrder()
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a batch holds at most 64 KiB`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        // 200 euro signs are 600 bytes: 100 of these descriptions alone are over 58 KiB.
        repeat(100) { challenges.addCustom("Own $it", "€".repeat(200)) }

        syncer().sync()

        assertThat(server.pushed.size).isAtLeast(2)
        server.pushed.forEach { assertThat(it.toByteArray(Charsets.UTF_8).size).isAtMost(64 * 1024) }
        assertThat(server.pushed.sumOf { FakeSyncServer.count(it) }).isEqualTo(101)
    }

    @Test
    fun `a batch frozen for another account is never sent`() = runTest {
        signedInWithACase()
        db.syncDao().freeze(SyncBatchEntity("other-key", "22222222-2222-4222-8222-222222222222", "{}"), emptyList())

        syncer().sync()

        assertThat(server.pushed.map(::key)).doesNotContain("other-key")
        assertThat(db.syncDao().frozen()).isNull()
    }

    private fun page(cursor: Long, more: Boolean, lux: Int?, vararg changes: PulledChange) =
        PullAnswer.Page(PullPage(changes.toList(), cursor, more, lux))

    @Test
    fun `a pull brings another phone's things without marking them, a page at a time`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        syncer().sync()
        val own = UUID.randomUUID().toString()
        val ownCase = UUID.randomUUID().toString()
        val closed = UUID.randomUUID().toString()
        server.pullAnswers += {
            page(
                5,
                more = true,
                lux = null,
                PulledChange.OwnChallenge(own, "Call grandma", "", now),
                PulledChange.Case(ownCase, null, own, CaseStatus.OPEN, false, now, today, null, null, now),
            )
        }
        server.pullAnswers += {
            page(
                9,
                more = false,
                lux = 15,
                // Built-in challenge 1 is Easy: 15 as the daily case.
                PulledChange.Case(closed, 1, null, CaseStatus.CLOSED, true, now, today, now, today, now),
                PulledChange.Commendation("first_case", now),
            )
        }

        assertThat(syncer().sync()).isEqualTo(SyncRun.Done)

        assertThat(server.pulledAfter.drop(1)).containsExactly(0L, 5L).inOrder()
        assertThat(db.syncDao().cursor(FakeSyncServer.ACCOUNT)).isEqualTo(9L)
        assertThat(waiting()).isEmpty()
        val stored = db.caseDao().observeAll(profiles.profile.first()!!.id).first()
        assertThat(stored.map { it.case.syncId to it.case.luxEarned }).containsExactly(ownCase to 0, closed to 15)
        assertThat(stored.single { it.case.syncId == ownCase }.challenge.title).isEqualTo("Call grandma")
        assertThat(achievements.unlocked(profiles.profile.first()!!.id).first().keys).containsExactly("first_case")
    }

    @Test
    fun `the pull of this phone's own push changes nothing, and never moves a case back`() = runTest {
        val caseId = signedInWithACase()
        cases.close(caseId, at = now, on = today, luxEarned = 10)
        syncer().sync()
        val profileId = profiles.profile.first()!!.id
        val mine = db.caseDao().observeAll(profileId).first().single().case
        server.pullAnswers += {
            page(
                3,
                more = false,
                lux = 10,
                PulledChange.Case(mine.syncId, 1, null, CaseStatus.OPEN, false, now, today, null, null, now),
            )
        }

        syncer().sync()

        assertThat(db.caseDao().observeAll(profileId).first().single().case).isEqualTo(mine)
        assertThat(waiting()).isEmpty()
    }

    @Test
    fun `a sign-out ends the run, and a 429 asks for its wait`() = runTest {
        signedInWithACase()
        server.pushAnswers += { PushAnswer.SignedOut }
        assertThat(syncer().sync()).isEqualTo(SyncRun.Stopped)

        server.pullAnswers += { PullAnswer.TooMany(120) }
        assertThat(syncer().sync()).isEqualTo(SyncRun.Wait(120))
    }

    @Test
    fun `the server's Lux shows while signed in, and becomes the phone's own once nothing waits`() = runTest {
        val caseId = signedInWithACase()
        server.pullAnswers += { page(1, more = false, lux = 58) }
        syncer().sync()
        // A close not sent yet: the server's count still shows.
        server.pushAnswers += { PushAnswer.NoConnection }
        cases.close(caseId, at = now, on = today, luxEarned = 10)
        syncer().sync()

        assertThat(profiles.profile.first()!!.lux).isEqualTo(58)
        server.signOut()
        // Signed out, the phone's own: 58 from the first sync, plus the 10 paid at the close.
        assertThat(profiles.profile.first()!!.lux).isEqualTo(68)
    }

    @Test
    fun `a start-hour change marks the profile, and one pulled from the server doesn't`() = runTest {
        signedInWithACase()
        syncer().sync()
        assertThat(server.pushed).hasSize(1)

        settings.setDayStartHour(6)
        syncer().sync()
        assertThat(kinds(server.pushed.last())).containsExactly("profile")
        val sent = firstProfile(server.pushed.last())
        assertThat(sent.getInt("dayStartHour")).isEqualTo(6)
        assertThat(sent.getString("timeZone")).isEqualTo("Europe/Sarajevo")

        val later = now.plusSeconds(3600)
        server.pullAnswers += {
            page(4, more = false, lux = null, PulledChange.Profile("Spade", 9, 42, 3, null, null, true, later))
        }
        syncer().sync()
        val pushes = server.pushed.size
        syncer().sync()

        assertThat(settings.settings.first().dayStartHour).isEqualTo(3)
        assertThat(profiles.profile.first()!!.name).isEqualTo("Spade")
        assertThat(server.pushed).hasSize(pushes)
    }

    @Test
    fun `a profile edit goes up no earlier than the server's last profile`() = runTest {
        signedInWithACase()
        val later = now.plusSeconds(3600)
        server.pullAnswers += {
            page(4, more = false, lux = null, PulledChange.Profile("Marlowe", 42, 42, 4, null, null, false, later))
        }
        syncer().sync()

        profiles.rename(profiles.profile.first()!!.id, "Spade")
        syncer().sync()

        assertThat(firstProfile(server.pushed.last()).getString("updatedAt")).isEqualTo(later.plusMillis(1).toString())
    }

    @Test
    fun `a case deleted on this phone before its turn is dropped from the outbox`() = runTest {
        signedInWithACase()
        val gone = UUID.randomUUID().toString()
        db.caseDao().insertMarked(
            CaseEntity(
                profileId = profiles.profile.first()!!.id,
                challengeId = 2,
                status = CaseStatus.OPEN,
                isDaily = false,
                acceptedAt = now,
                acceptedOn = today,
                syncId = gone,
            ),
        )
        db.pullDao().deleteCase(gone)

        syncer().sync()

        assertThat(kinds(server.pushed.single())).containsExactly("profile", "case").inOrder()
        assertThat(waiting()).isEmpty()
    }
}
