package com.anadcurukovic.berylux.core.domain

import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeProfileRepository
import com.anadcurukovic.berylux.core.testing.FakeSettingsRepository
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class RegisterUseCaseTest {
    private val accounts = FakeAccountRepository()
    private val profiles = FakeProfileRepository(
        Profile(id = 1, name = "Marlowe", lux = 120, pickSeed = 11, createdAt = Instant.EPOCH, sigilSeed = 7),
    )
    private val settings = FakeSettingsRepository()

    // Noon in Sarajevo on 6 November.
    private val time = FakeTimeSource(Instant.parse("2026-11-06T11:00:00Z"), ZoneId.of("Europe/Sarajevo"))
    private val register = RegisterUseCase(accounts, profiles, settings, time)

    @Test
    fun `register sends the guest's profile and nothing of the game`() = runTest {
        settings.setDayStartHour(6)

        register("  Player@Example.com ", "correct horse battery")

        assertThat(accounts.registered).containsExactly(
            NewAccount(
                email = "player@example.com",
                password = "correct horse battery",
                name = "Marlowe",
                sigilSeed = 7,
                pickSeed = 11,
                timeZone = "Europe/Sarajevo",
                dayStartHour = 6,
            ),
        )
    }

    @Test
    fun `a start hour waiting for tomorrow isn't the one sent`() = runTest {
        // 7 AM from tomorrow. Today still starts at 4.
        settings.scheduleDayStartHour(current = 4, next = 7, from = Instant.parse("2026-11-07T03:00:00Z"))

        register("player@example.com", "correct horse battery")

        assertThat(accounts.registered.single().dayStartHour).isEqualTo(4)
    }

    @Test
    fun `a phone on a bare offset sends a zone the API knows`() = runTest {
        time.zoneId = ZoneId.of("GMT+02:00")

        register("player@example.com", "correct horse battery")

        assertThat(accounts.registered.single().timeZone).isEqualTo("Etc/GMT-2")
    }
}
