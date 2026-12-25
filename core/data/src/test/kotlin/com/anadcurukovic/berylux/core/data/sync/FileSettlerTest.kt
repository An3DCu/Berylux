package com.anadcurukovic.berylux.core.data.sync

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anadcurukovic.berylux.core.data.NetworkGoogleAccountRepository
import com.anadcurukovic.berylux.core.data.OfflineCaseRepository
import com.anadcurukovic.berylux.core.data.OfflineProfileRepository
import com.anadcurukovic.berylux.core.database.BeryluxDatabase
import com.anadcurukovic.berylux.core.database.seed.SeedCallback
import com.anadcurukovic.berylux.core.database.seed.SeedData
import com.anadcurukovic.berylux.core.datastore.SettingsDataSource
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
import com.anadcurukovic.berylux.core.network.GoogleAccounts
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Signing in settles which file the account keeps, by the table, and nothing syncs before that. */
@RunWith(RobolectricTestRunner::class)
class FileSettlerTest {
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
    private val session = FakeSession()
    private val settler by lazy { FileSettler(db.fileDao(), server, session, settings, time) }
    private val profiles = OfflineProfileRepository(db.profileDao(), time, db.syncDao(), server)
    private val cases = OfflineCaseRepository(db.caseDao(), time)

    private val password = AccountProof.Password("password")
    private val phone = PhoneProfile("Marlowe", 7, 42, "Europe/Sarajevo", 4)
    private val start = Instant.parse("2026-12-18T21:18:57.499713Z")
    private val startedOver = Instant.parse("2026-12-18T21:18:58.419877Z")

    @After
    fun close() = db.close()

    /** The account's side, as the check's pull reads it: a page with no changes. */
    private fun account(start: Instant, hasFile: Boolean) {
        server.pullAnswers += { after ->
            val page = PullPage(emptyList(), after, more = false, lux = null, fileStartedAt = start, hasFile = hasFile)
            PullAnswer.Page(page)
        }
    }

    private suspend fun guestWithACase(): Long {
        val profile = profiles.createGuest("Marlowe", pickSeed = 42)
        return cases.accept(profile.id, challengeId = 1, isDaily = false, at = now, on = today)
    }

    /** What a sync would see: each case's id and each waiting row. */
    private suspend fun phoneFile(): Pair<List<String>, List<String>> {
        val profileId = profiles.profile.first()!!.id
        val ids = db.caseDao().observeAll(profileId).first().map { it.case.syncId }
        val waiting = db.syncDao().waiting().map { "${it.kind}:${it.entity}" }
        return ids to waiting
    }

    private fun syncer() = Syncer(
        server = server,
        sync = db.syncDao(),
        settings = settings,
        changes = OutgoingChanges(db.profileDao(), db.pullDao(), db.syncDao()),
        pages = PageApplier(db.pullDao(), db.challengeDao(), db.syncDao(), db.profileDao()),
        time = time,
    )

    @Test
    fun `this account's ids and the same file start carry on, with nothing asked or changed`() = runTest {
        guestWithACase()
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        db.pullDao().keepFileStart(FakeSyncServer.ACCOUNT, start.toString())
        val before = phoneFile()
        account(start, hasFile = true)

        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.Done)

        assertThat(phoneFile()).isEqualTo(before)
        assertThat(session.decided).isEqualTo(1)
        assertThat(session.resets).isEmpty()
    }

    @Test
    fun `the owning account started over elsewhere asks, and sends and pulls nothing before the answer`() = runTest {
        guestWithACase()
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        db.pullDao().keepFileStart(FakeSyncServer.ACCOUNT, start.toString())
        val before = phoneFile()
        account(startedOver, hasFile = true)

        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.TwoFiles)

        assertThat(phoneFile()).isEqualTo(before)
        assertThat(session.decided).isEqualTo(0)
        assertThat(server.pushed).isEmpty()
        assertThat(server.pulledAfter).containsExactly(Long.MAX_VALUE)
    }

    @Test
    fun `keeping the account's empties the phone, and the first sync pulls before it sends anything`() = runTest {
        guestWithACase()
        account(start, hasFile = true)
        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.TwoFiles)

        assertThat(settler.keepAccounts()).isEqualTo(AccountResult.Done)
        assertThat(session.decided).isEqualTo(1)
        val later = Instant.parse("2026-12-18T13:00:00Z")
        server.pullAnswers += {
            val profile = PulledChange.Profile("Spade", 9, 77, 6, null, null, false, later)
            PullAnswer.Page(PullPage(listOf(profile), 3, false, 0))
        }
        syncer().sync()

        assertThat(server.pushed).isEmpty()
        val profile = profiles.profile.first()!!
        assertThat(listOf(profile.name, profile.sigilSeed, profile.pickSeed))
            .containsExactly("Spade", 9L, 77L)
            .inOrder()
        assertThat(phoneFile().first).isEmpty()
        assertThat(settings.settings.first().dayStartHour).isEqualTo(6)
    }

    @Test
    fun `an empty phone takes the account's file without asking`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        account(start, hasFile = true)

        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.Done)

        assertThat(db.syncDao().owner()).isEqualTo(FakeSyncServer.ACCOUNT)
        assertThat(db.syncDao().accountRow(FakeSyncServer.ACCOUNT)!!.fileStartedAt).isEqualTo(start.toString())
        assertThat(session.resets).isEmpty()
    }

    @Test
    fun `an empty account starts over with this phone's file, under new ids, after the password`() = runTest {
        guestWithACase()
        val (oldIds, _) = phoneFile()
        account(start, hasFile = false)
        session.resetAnswer = session.done(cursor = 9)

        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.Done)

        assertThat(session.resets).containsExactly("password" to phone)
        assertThat(session.kept).isEqualTo(1)
        val (newIds, waiting) = phoneFile()
        assertThat(newIds.intersect(oldIds.toSet())).isEmpty()
        assertThat(waiting).containsExactly("PROFILE:profile", "CASE:${newIds.single()}").inOrder()
        val row = db.syncDao().accountRow(FakeSyncServer.ACCOUNT)!!
        assertThat(listOf(row.cursor, row.fileStartedAt)).containsExactly(9L, startedOver.toString()).inOrder()
    }

    @Test
    fun `a reset that fails changes nothing on the phone`() = runTest {
        guestWithACase()
        val before = phoneFile()
        account(start, hasFile = false)
        session.resetAnswer = Reset.Failed(AccountResult.NoConnection)

        // Without a question: the sign-in ends.
        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.NoConnection)
        assertThat(session.signOuts).isEqualTo(1)
        assertThat(phoneFile()).isEqualTo(before)

        // From the question: it stays open.
        assertThat(settler.keepPhones(password, phone)).isEqualTo(AccountResult.NoConnection)
        assertThat(session.signOuts).isEqualTo(1)
        assertThat(phoneFile()).isEqualTo(before)
        assertThat(db.syncDao().owner()).isNull()
    }

    @Test
    fun `a Google sign-in to an empty account asks Google again, and starts over with the second token`() = runTest {
        guestWithACase()
        val before = phoneFile()
        account(start, hasFile = false)

        assertThat(settler.settle(proof = null, phone)).isEqualTo(AccountResult.AskGoogle)
        assertThat(phoneFile()).isEqualTo(before)
        assertThat(session.resets).isEmpty()
        assertThat(listOf(session.decided, session.signOuts)).containsExactly(0, 0)

        session.resetAnswer = session.done(cursor = 9)
        assertThat(settler.keepPhones(AccountProof.GoogleToken("second"), phone)).isEqualTo(AccountResult.Done)
        assertThat(session.resets).containsExactly("google:second" to phone)
        assertThat(session.kept).isEqualTo(1)
        assertThat(phoneFile().first.intersect(before.first.toSet())).isEmpty()
    }

    /** Google sign-in on the API, which answers [answer]. */
    private fun google(answer: AccountResult) = NetworkGoogleAccountRepository(
        source = object : GoogleAccounts {
            override val googleClientId = "web-client"
            override val withGoogle = flowOf(true)
            override suspend fun signInWithGoogle(idToken: String, email: String, profile: PhoneProfile) = answer
        },
        files = settler,
    )

    @Test
    fun `an account Google just made takes this phone's file, with no check and no question`() = runTest {
        guestWithACase()
        val before = phoneFile()

        val result = google(AccountResult.NewAccount).signIn("first", "player@example.com", phone)

        assertThat(result).isEqualTo(AccountResult.NewAccount)
        assertThat(db.syncDao().owner()).isEqualTo(FakeSyncServer.ACCOUNT)
        assertThat(session.decided).isEqualTo(1)
        assertThat(phoneFile()).isEqualTo(before)
        assertThat(server.pulledAfter).isEmpty()
    }

    @Test
    fun `a Google account that was there settles its file as by email, and a refused one settles nothing`() = runTest {
        guestWithACase()
        account(start, hasFile = true)
        assertThat(google(AccountResult.Done).signIn("first", "player@example.com", phone))
            .isEqualTo(AccountResult.TwoFiles)
        account(start, hasFile = false)
        assertThat(google(AccountResult.Done).signIn("first", "player@example.com", phone))
            .isEqualTo(AccountResult.AskGoogle)
        assertThat(server.pulledAfter).hasSize(2)

        assertThat(google(AccountResult.EmailHasPassword).signIn("first", "player@example.com", phone))
            .isEqualTo(AccountResult.EmailHasPassword)

        assertThat(server.pulledAfter).hasSize(2)
        assertThat(session.decided).isEqualTo(0)
        assertThat(db.syncDao().owner()).isNull()
    }

    @Test
    fun `a check that can't reach the server ends the sign-in, and Back on the question does too`() = runTest {
        guestWithACase()
        server.pullAnswers += { PullAnswer.NoConnection }
        assertThat(settler.settle(password, phone)).isEqualTo(AccountResult.NoConnection)
        assertThat(session.signOuts).isEqualTo(1)

        settler.cancel()

        assertThat(session.signOuts).isEqualTo(2)
    }

    @Test
    fun `register keeps a never-synced phone's ids, and gives new ones to a file another account held`() = runTest {
        guestWithACase()
        val (neverSynced, _) = phoneFile()
        settler.afterRegister(AccountResult.EmailUnavailable)
        assertThat(db.syncDao().owner()).isNull()

        settler.afterRegister(AccountResult.Done)
        assertThat(db.syncDao().owner()).isEqualTo(FakeSyncServer.ACCOUNT)
        assertThat(phoneFile().first).isEqualTo(neverSynced)

        session.account = "22222222-2222-4222-8222-222222222222"
        settler.afterRegister(AccountResult.Done)

        assertThat(db.syncDao().owner()).isEqualTo("22222222-2222-4222-8222-222222222222")
        assertThat(phoneFile().first.intersect(neverSynced.toSet())).isEmpty()
        assertThat(session.decided).isEqualTo(2)
    }

    /** The account side, played by the test. */
    private inner class FakeSession : SignInSession {
        var account: String? = FakeSyncServer.ACCOUNT
        var resetAnswer: Reset = Reset.Failed(AccountResult.ServerTrouble)
        val resets = mutableListOf<Pair<String, PhoneProfile>>()
        var decided = 0
        var signOuts = 0
        var kept = 0

        fun done(cursor: Long) = Reset.Done(account, cursor, startedOver, startedOver, keep = { kept++ })

        override suspend fun accountId() = account

        override suspend fun reset(proof: AccountProof, phone: PhoneProfile): Reset {
            val text = when (proof) {
                is AccountProof.Password -> proof.text
                is AccountProof.GoogleToken -> "google:${proof.idToken}"
            }
            resets += text to phone
            return resetAnswer
        }

        override suspend fun decided() {
            decided++
        }

        override suspend fun signOut() {
            signOuts++
        }
    }
}
