package com.anadcurukovic.berylux.feature.settings

import com.anadcurukovic.berylux.core.domain.ChangeDayStartHourUseCase
import com.anadcurukovic.berylux.core.model.MotionMode
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.anadcurukovic.berylux.core.model.ThemeMode
import com.anadcurukovic.berylux.core.model.UserSettings
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeGoogleAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeSettingsRepository
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.anadcurukovic.berylux.core.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

class SettingsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val time = FakeTimeSource()
    private val settings = FakeSettingsRepository()
    private val accounts = FakeAccountRepository(available = false)

    // Built lazily: the main dispatcher rule has to be in place first.
    private val viewModel by lazy { viewModel(accounts) }

    private fun viewModel(accounts: FakeAccountRepository, google: Boolean = false) = SettingsViewModel(
        settings = settings,
        changeDayStartHour = ChangeDayStartHourUseCase(settings, time),
        time = time,
        accounts = accounts,
        google = FakeGoogleAccountRepository(accounts, signedIn = google),
    )

    private fun TestScope.keepCollecting() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
    }

    private fun content() = viewModel.uiState.value as SettingsUiState.Content

    @Test
    fun `it opens with the hour, the docket, the theme, the effects and the motion in force`() = runTest {
        keepCollecting()
        assertThat(content()).isEqualTo(
            SettingsUiState.Content(
                hour = 4,
                pendingHour = null,
                theme = ThemeMode.DARK,
                effectsLevel = 3,
                motion = MotionMode.FOLLOW_PHONE,
                reminderOn = false,
                reminderTime = LocalTime.of(9, 0),
            ),
        )
    }

    @Test
    fun `a later hour waits for tomorrow, and the buttons move from it`() = runTest {
        keepCollecting()
        viewModel.onLater()
        assertThat(content().hour).isEqualTo(4)
        assertThat(content().pendingHour).isEqualTo(5)

        viewModel.onLater()
        assertThat(content().pendingHour).isEqualTo(6)
    }

    @Test
    fun `going back to the hour in force cancels the wait`() = runTest {
        keepCollecting()
        viewModel.onLater()
        viewModel.onEarlier()
        assertThat(content().pendingHour).isNull()
        assertThat(settings.settings.first().nextDayStartHour).isNull()
    }

    @Test
    fun `the hour wraps around midnight`() = runTest {
        settings.setDayStartHour(0)
        keepCollecting()
        viewModel.onEarlier()
        assertThat(content().pendingHour).isEqualTo(23)
    }

    @Test
    fun `the theme and the effects are kept at once, and a level out of range is ignored`() = runTest {
        keepCollecting()
        viewModel.onTheme(ThemeMode.DAYLIGHT)
        viewModel.onEffectsLevel(5)
        viewModel.onEffectsLevel(9)
        assertThat(settings.settings.first()).isEqualTo(UserSettings(theme = ThemeMode.DAYLIGHT, effectsLevel = 5))
    }

    @Test
    fun `the morning docket is turned on and moved at once`() = runTest {
        keepCollecting()
        viewModel.onReminderOn(true)
        viewModel.onReminderTime(LocalTime.of(7, 30))
        assertThat(content().reminderOn).isTrue()
        assertThat(content().reminderTime).isEqualTo(LocalTime.of(7, 30))

        viewModel.onReminderOn(false)
        assertThat(settings.settings.first().reminderOn).isFalse()
    }

    @Test
    fun `a motion pick is kept at once and shows as picked`() = runTest {
        keepCollecting()
        viewModel.onMotion(MotionMode.REDUCED)
        assertThat(settings.settings.first().motion).isEqualTo(MotionMode.REDUCED)
        assertThat(content().motion).isEqualTo(MotionMode.REDUCED)
    }

    @Test
    fun `a build without a server has no Account card`() = runTest {
        keepCollecting()
        assertThat(content().account).isNull()
    }

    @Test
    fun `the Account card shows a guest, then the email the phone signed in with`() = runTest {
        val accounts = FakeAccountRepository(available = true)
        val viewModel = viewModel(accounts)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        val account = { (viewModel.uiState.value as SettingsUiState.Content).account }
        assertThat(account()).isEqualTo(AccountState(email = null))

        accounts.signIn("player@example.com", "correct horse battery", PHONE)

        assertThat(account()).isEqualTo(AccountState(email = "player@example.com"))
    }

    @Test
    fun `the Account card counts the changes waiting to be sent`() = runTest {
        val accounts = FakeAccountRepository(available = true)
        val viewModel = viewModel(accounts)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        val account = { (viewModel.uiState.value as SettingsUiState.Content).account }
        accounts.signIn("player@example.com", "correct horse battery", PHONE)

        accounts.waiting.value = 3

        assertThat(account()).isEqualTo(AccountState(email = "player@example.com", waiting = 3))
    }

    @Test
    fun `the card knows a Google account, whose delete has no password`() = runTest {
        val accounts = FakeAccountRepository(available = true, signedInAs = "player@example.com")
        val viewModel = viewModel(accounts, google = true)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        assertThat((viewModel.uiState.value as SettingsUiState.Content).account)
            .isEqualTo(AccountState(email = "player@example.com", google = true))
    }

    @Test
    fun `the Account card says when a sign-in the app closed was ended`() = runTest {
        val accounts = FakeAccountRepository(available = true)
        val viewModel = viewModel(accounts)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }

        accounts.unfinished.value = true

        assertThat((viewModel.uiState.value as SettingsUiState.Content).account)
            .isEqualTo(AccountState(email = null, unfinished = true))
    }

    private companion object {
        val PHONE = PhoneProfile("Marlowe", 7, 11, "Europe/Sarajevo", 4)
    }
}
