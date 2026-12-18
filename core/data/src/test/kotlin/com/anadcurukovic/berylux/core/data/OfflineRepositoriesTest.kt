package com.anadcurukovic.berylux.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anadcurukovic.berylux.core.data.sync.FakeSyncServer
import com.anadcurukovic.berylux.core.database.BeryluxDatabase
import com.anadcurukovic.berylux.core.database.seed.SeedCallback
import com.anadcurukovic.berylux.core.database.seed.SeedData
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.Difficulty
import com.anadcurukovic.berylux.core.model.MY_CASES_CATEGORY_ID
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

@RunWith(RobolectricTestRunner::class)
class OfflineRepositoriesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, BeryluxDatabase::class.java)
        .addCallback(SeedCallback { context.assets.open(SeedData.ASSET_PATH).use(SeedData::parse) })
        .allowMainThreadQueries()
        .build()

    private val now = Instant.parse("2026-11-06T18:00:00Z")
    private val today = LocalDate.of(2026, 11, 6)
    private val time = object : TimeSource {
        override fun now() = now
        override fun zone(): ZoneId = ZoneId.of("Europe/Sarajevo")
    }

    private val profiles = OfflineProfileRepository(db.profileDao(), time, db.syncDao(), FakeSyncServer(account = null))
    private val challenges = OfflineChallengeRepository(db.categoryDao(), db.challengeDao(), time)
    private val cases = OfflineCaseRepository(db.caseDao(), time)
    private val achievements = OfflineAchievementRepository(db.achievementDao())

    @After
    fun close() = db.close()

    @Test
    fun `a guest profile is created with a seed of its own`() = runTest {
        assertThat(profiles.profile.first()).isNull()
        val created = profiles.createGuest("Guest", pickSeed = 42)
        val stored = profiles.profile.first()!!
        assertThat(stored).isEqualTo(created)
        assertThat(stored.createdAt).isEqualTo(now)
        profiles.addLux(created.id, 38)
        assertThat(profiles.profile.first()!!.lux).isEqualTo(38)
    }

    @Test
    fun `the seed comes through as models`() = runTest {
        assertThat(challenges.categories.first()).hasSize(8)
        assertThat(challenges.challenges.first()).hasSize(56)
        assertThat(challenges.challengesIn(7).first().all { it.difficulty == Difficulty.HARD }).isTrue()
        assertThat(challenges.challenge(1)!!.title).isEqualTo("Stretch break")
    }

    @Test
    fun `custom challenges go in My cases and take their cases with them when deleted`() = runTest {
        val profile = profiles.createGuest("Guest", pickSeed = 42)
        val id = challenges.addCustom(title = "Read a poem", description = "")
        assertThat(challenges.updateCustom(id, title = "Read two poems", description = "Out loud")).isTrue()
        assertThat(challenges.challenge(id)!!.title).isEqualTo("Read two poems")
        assertThat(challenges.updateCustom(1, title = "Not mine", description = "")).isFalse()
        assertThat(challenges.challenge(1)!!.title).isEqualTo("Stretch break")

        assertThat(challenges.challenge(id)!!.categoryId).isEqualTo(MY_CASES_CATEGORY_ID)

        cases.accept(profile.id, id, isDaily = false, at = now, on = today)
        assertThat(challenges.deleteCustom(1)).isFalse()
        assertThat(challenges.deleteCustom(id)).isTrue()
        assertThat(cases.caseFiles(profile.id).first()).isEmpty()
    }

    @Test
    fun `a case is accepted, closed once with its Lux paid, and shows up with its challenge`() = runTest {
        val profile = profiles.createGuest("Guest", pickSeed = 42)
        val caseId = cases.accept(profile.id, challengeId = 4, isDaily = true, at = now, on = today)
        assertThat(cases.close(caseId, at = now, on = today, luxEarned = 38)).isTrue()
        assertThat(cases.close(caseId, at = now, on = today, luxEarned = 38)).isFalse()
        assertThat(cases.drop(caseId, penalty = 5)).isFalse()
        assertThat(profiles.profile.first()!!.lux).isEqualTo(38)

        val file = cases.caseFilesAcceptedOn(profile.id, today).first().single()
        assertThat(file.challenge.title).isEqualTo("Brisk walk")
        assertThat(file.case.status).isEqualTo(CaseStatus.CLOSED)
        assertThat(file.case.isDaily).isTrue()
        assertThat(cases.closedDays(profile.id).first()).containsExactly(today)
    }

    @Test
    fun `an achievement unlocks once`() = runTest {
        val profile = profiles.createGuest("Guest", pickSeed = 42)
        assertThat(achievements.unlock(profile.id, "first_case", now)).isTrue()
        assertThat(achievements.unlock(profile.id, "first_case", now)).isFalse()
        assertThat(achievements.unlocked(profile.id).first()).containsExactly("first_case", now)
    }

    @Test
    fun `each change is stamped with the time source and waits, an own challenge with a fresh sync id`() = runTest {
        val profile = profiles.createGuest("Guest", pickSeed = 42)
        profiles.rename(profile.id, "Noir")
        val first = challenges.addCustom("Call grandma", "")
        val second = challenges.addCustom("Read a poem", "")
        cases.accept(profile.id, first, isDaily = false, at = now, on = today)

        val own = db.challengeDao().observeCustom().first()
        val waiting = db.syncDao().waiting().map { it.kind.name to it.entity }
        assertThat(db.profileDao().observeFirst().first()!!.updatedAt).isEqualTo(now)
        assertThat(own.map { it.updatedAt }).containsExactly(now, now)
        assertThat(own.map { it.syncId }.toSet()).hasSize(2)
        own.forEach { assertThat(it.syncId).matches(UUID_V4) }
        assertThat(waiting.map { it.first })
            .containsExactly("PROFILE", "OWN_CHALLENGE", "OWN_CHALLENGE", "CASE")
            .inOrder()
        assertThat(own.map { it.id }).containsExactly(first, second)
    }

    private companion object {
        const val UUID_V4 = "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"
    }
}
