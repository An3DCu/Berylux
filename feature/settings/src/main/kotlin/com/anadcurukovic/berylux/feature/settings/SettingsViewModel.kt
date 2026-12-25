package com.anadcurukovic.berylux.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.ChangeDayStartHourUseCase
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.domain.repository.SettingsRepository
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.MotionMode
import com.anadcurukovic.berylux.core.model.ThemeMode
import com.anadcurukovic.berylux.core.model.UserSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

sealed interface SettingsUiState {
    data object Loading : SettingsUiState

    /**
     * @property hour the hour the game day starts now.
     * @property pendingHour a new hour waiting for tomorrow, or null.
     */
    data class Content(
        val hour: Int,
        val pendingHour: Int?,
        val theme: ThemeMode,
        val effectsLevel: Int,
        val motion: MotionMode,
        val reminderOn: Boolean,
        val reminderTime: LocalTime,
        val account: AccountState? = null,
    ) : SettingsUiState {
        /** The hour the − and + buttons move from: the waiting one, if there is one. */
        val shownHour: Int get() = pendingHour ?: hour
    }

    data object Error : SettingsUiState
}

/**
 * The Account card: [email] is who the phone signed in as, null for a guest. The card is null,
 * and hidden, in a build without a server.
 */
/**
 * [waiting] is how many changes wait to be sent: shown only when signed in, and only when some do.
 * [unfinished] says a sign-in this app closed was ended: shown to a guest until the next sign-in.
 */
data class AccountState(
    val email: String?,
    val waiting: Int = 0,
    val unfinished: Boolean = false,
    val google: Boolean = false,
)

/**
 * The account, the start hour, the morning docket, the theme, the grain and scanlines, and motion.
 * Every change is kept at once.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val changeDayStartHour: ChangeDayStartHourUseCase,
    private val time: TimeSource,
    accounts: AccountRepository,
    google: GoogleAccountRepository,
) : ViewModel() {
    private val account: Flow<AccountState?> =
        if (accounts.available) {
            combine(
                accounts.signedInAs,
                accounts.waitingChanges,
                accounts.signInUnfinished,
                google.signedIn,
                ::AccountState,
            )
        } else {
            flowOf(null)
        }

    val uiState: StateFlow<SettingsUiState> = combine(settings.settings, account) { userSettings, card ->
        content(userSettings).copy(account = card) as SettingsUiState
    }
        .catch { emit(SettingsUiState.Error) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState.Loading)

    /** One hour earlier, wrapping from midnight to 11 PM. */
    fun onEarlier() = moveHour(-1)

    /** One hour later, wrapping from 11 PM to midnight. */
    fun onLater() = moveHour(1)

    fun onTheme(theme: ThemeMode) {
        viewModelScope.launch { settings.setTheme(theme) }
    }

    fun onEffectsLevel(level: Int) {
        if (level !in UserSettings.EFFECTS_LEVELS) return
        viewModelScope.launch { settings.setEffectsLevel(level) }
    }

    fun onMotion(motion: MotionMode) {
        viewModelScope.launch { settings.setMotion(motion) }
    }

    fun onReminderOn(on: Boolean) {
        viewModelScope.launch { settings.setReminderOn(on) }
    }

    fun onReminderTime(time: LocalTime) {
        viewModelScope.launch { settings.setReminderTime(time) }
    }

    private fun moveHour(by: Int) {
        val content = uiState.value as? SettingsUiState.Content ?: return
        val hours = UserSettings.DAY_START_HOURS.count()
        viewModelScope.launch { changeDayStartHour((content.shownHour + by + hours) % hours) }
    }

    private fun content(userSettings: UserSettings): SettingsUiState.Content {
        val now = time.now()
        return SettingsUiState.Content(
            hour = userSettings.startHourAt(now),
            pendingHour = userSettings.pendingStartHourAt(now),
            theme = userSettings.theme,
            effectsLevel = userSettings.effectsLevel,
            motion = userSettings.motion,
            reminderOn = userSettings.reminderOn,
            reminderTime = userSettings.reminderTime,
        )
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
