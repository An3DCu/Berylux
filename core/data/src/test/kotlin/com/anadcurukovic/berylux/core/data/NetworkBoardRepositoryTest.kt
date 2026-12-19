package com.anadcurukovic.berylux.core.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anadcurukovic.berylux.core.data.sync.FakeSyncServer
import com.anadcurukovic.berylux.core.data.sync.OutgoingChanges
import com.anadcurukovic.berylux.core.data.sync.PageApplier
import com.anadcurukovic.berylux.core.data.sync.Syncer
import com.anadcurukovic.berylux.core.database.BeryluxDatabase
import com.anadcurukovic.berylux.core.database.entity.ChangeKind
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.seed.SeedCallback
import com.anadcurukovic.berylux.core.database.seed.SeedData
import com.anadcurukovic.berylux.core.datastore.SettingsDataSource
import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.network.BoardServer
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Who has an online board, and where the switch goes. */
@RunWith(RobolectricTestRunner::class)
class NetworkBoardRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, BeryluxDatabase::class.java)
        .addCallback(SeedCallback { context.assets.open(SeedData.ASSET_PATH).use(SeedData::parse) })
        .allowMainThreadQueries()
        .build()

    private val now = Instant.parse("2026-12-18T12:00:00Z")
    private val time = FakeTimeSource(now)
    private val settings by lazy {
        SettingsDataSource(PreferenceDataStoreFactory.create { folder.newFile("settings.preferences_pb") })
    }
    private val server = FakeSyncServer()
    private val profiles = OfflineProfileRepository(db.profileDao(), time, db.syncDao(), server)
    private val boardServer = object : BoardServer {
        override suspend fun board(): BoardAnswer = BoardAnswer.NoConnection
    }

    private fun repository(available: Boolean = true) = NetworkBoardRepository(
        server = boardServer,
        accounts = FakeAccountRepository(available = available),
        syncDao = db.syncDao(),
        profiles = db.profileDao(),
        syncer = Syncer(
            server = server,
            sync = db.syncDao(),
            settings = settings,
            changes = OutgoingChanges(db.profileDao(), db.pullDao(), db.syncDao()),
            pages = PageApplier(db.pullDao(), db.challengeDao(), db.syncDao(), db.profileDao()),
            time = time,
        ),
        time = time,
    )

    @After
    fun close() = db.close()

    @Test
    fun `only the account that owns the ids, in a build with a server, has a board`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        val repository = repository()

        // Signed in, but the ids belong to another account.
        db.syncDao().setOwner("22222222-2222-4222-8222-222222222222")
        assertThat(repository.onBoard.first()).isNull()

        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        assertThat(repository.onBoard.first()).isFalse()
        assertThat(repository(available = false).onBoard.first()).isNull()

        server.signOut()
        assertThat(repository.onBoard.first()).isNull()
    }

    @Test
    fun `the owner's switch shows at once and goes up with the profile`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        val repository = repository()

        repository.setOnBoard(true)

        assertThat(repository.onBoard.first()).isTrue()
        val profile = JSONObject(server.pushed.last()).getJSONArray("changes").getJSONObject(0).getJSONObject("profile")
        assertThat(profile.getBoolean("onLeaderboard")).isTrue()
        assertThat(db.syncDao().waiting()).isEmpty()
    }

    @Test
    fun `a switch that couldn't go is sent before the board opens, and nothing is sent when nothing waits`() =
        runTest {
            profiles.createGuest("Marlowe", pickSeed = 42)
            db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
            val repository = repository()
            server.pushAnswers += { PushAnswer.NoConnection }
            repository.setOnBoard(true)
            assertThat(db.syncDao().waiting()).isNotEmpty()

            repository.sendWaiting()
            assertThat(server.pushed).hasSize(2)
            val profile = JSONObject(server.pushed.last()).getJSONArray("changes").getJSONObject(0)
                .getJSONObject("profile")
            assertThat(profile.getBoolean("onLeaderboard")).isTrue()
            assertThat(db.syncDao().waiting()).isEmpty()

            repository.sendWaiting()
            assertThat(server.pushed).hasSize(2)
        }

    @Test
    fun `a switch from an account that doesn't own the ids writes nothing`() = runTest {
        profiles.createGuest("Marlowe", pickSeed = 42)
        db.syncDao().setOwner("22222222-2222-4222-8222-222222222222")
        db.syncDao().forget(ChangeKind.PROFILE, OutboxEntity.PROFILE)

        repository().setOnBoard(true)

        assertThat(db.syncDao().waiting()).isEmpty()
        assertThat(db.syncDao().accountRow("22222222-2222-4222-8222-222222222222")!!.onLeaderboard).isFalse()
        assertThat(server.pushed).isEmpty()
    }
}
