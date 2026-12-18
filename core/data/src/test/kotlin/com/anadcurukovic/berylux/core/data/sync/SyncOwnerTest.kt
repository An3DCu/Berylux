package com.anadcurukovic.berylux.core.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anadcurukovic.berylux.core.data.OfflineCaseRepository
import com.anadcurukovic.berylux.core.data.OfflineProfileRepository
import com.anadcurukovic.berylux.core.database.BeryluxDatabase
import com.anadcurukovic.berylux.core.database.seed.SeedCallback
import com.anadcurukovic.berylux.core.database.seed.SeedData
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The waiting count is the account's that owns this phone's ids, and no other's. */
@RunWith(RobolectricTestRunner::class)
class SyncOwnerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, BeryluxDatabase::class.java)
        .addCallback(SeedCallback { context.assets.open(SeedData.ASSET_PATH).use(SeedData::parse) })
        .allowMainThreadQueries()
        .build()
    private val now = Instant.parse("2026-12-18T12:00:00Z")
    private val time = object : TimeSource {
        override fun now() = now
        override fun zone(): ZoneId = ZoneId.of("Europe/Sarajevo")
    }
    private val server = FakeSyncServer(account = null)
    private val owner = SyncOwner(server, db.syncDao())

    @After
    fun close() = db.close()

    @Test
    fun `only the account the ids belong to has changes waiting`() = runTest {
        val profile = OfflineProfileRepository(db.profileDao(), time, db.syncDao(), server).createGuest("Marlowe", 42)
        OfflineCaseRepository(db.caseDao(), time)
            .accept(profile.id, challengeId = 1, isDaily = false, at = now, on = LocalDate.of(2026, 12, 18))
        assertThat(owner.waiting.first()).isEqualTo(0)

        server.signIn("22222222-2222-4222-8222-222222222222")
        db.syncDao().setOwner(FakeSyncServer.ACCOUNT)
        assertThat(owner.waiting.first()).isEqualTo(0)

        // The profile and the case.
        server.signIn(FakeSyncServer.ACCOUNT)
        assertThat(owner.waiting.first()).isEqualTo(2)
    }
}
