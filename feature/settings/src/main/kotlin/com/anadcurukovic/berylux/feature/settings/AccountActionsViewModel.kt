package com.anadcurukovic.berylux.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.model.AccountResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [NOT_SENT] comes after a sign-out's sync left changes behind. */
enum class AccountDialog { SIGN_OUT, NOT_SENT, DELETE }

/** A line in the delete dialog. */
sealed interface DeleteError {
    data object PasswordMissing : DeleteError

    data object WrongPassword : DeleteError

    data class TooManyTries(val waitSeconds: Long) : DeleteError

    data object NoConnection : DeleteError

    data object ServerTrouble : DeleteError
}

/** What Settings says once the phone is a guest again. */
enum class AccountMessage { SIGNED_OUT, DELETED, SIGNED_OUT_BY_HEADQUARTERS }

/** [notSent] is how many changes the sign-out's sync left behind, for [AccountDialog.NOT_SENT]. */
data class AccountActionsState(
    val dialog: AccountDialog? = null,
    val error: DeleteError? = null,
    val busy: Boolean = false,
    val notSent: Int = 0,
)

/**
 * Signing out and deleting the account, from the Account card. The open dialog survives process
 * death. The password never leaves this ViewModel and is in no saved state.
 */
@HiltViewModel
class AccountActionsViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val state = MutableStateFlow(
        AccountActionsState(dialog = savedState[DIALOG], notSent = savedState[NOT_SENT] ?: 0),
    )
    private val messages = Channel<AccountMessage>(Channel.BUFFERED)

    val uiState: StateFlow<AccountActionsState> = state.asStateFlow()

    /** Once the phone is a guest again: the message for Settings. */
    val messageFlow: Flow<AccountMessage> = messages.receiveAsFlow()

    /** The delete dialog's password, as Compose state: a keystroke shows in the same frame. */
    var password: String by mutableStateOf("")
        private set

    fun onSignOut() = open(AccountDialog.SIGN_OUT)

    fun onDelete() = open(AccountDialog.DELETE)

    /** Closes the dialog, unless it's waiting on the server. */
    fun onDismiss() {
        if (state.value.busy) return
        password = ""
        savedState[DIALOG] = null
        savedState[NOT_SENT] = null
        state.value = AccountActionsState()
    }

    fun onPasswordChange(password: String) {
        this.password = password
        state.update { it.copy(error = it.error.takeUnless { e -> e == DeleteError.PasswordMissing }) }
    }

    /** Sends what waits first. Signed out once everything went, or asks with how many didn't. */
    fun onConfirmSignOut() {
        if (state.value.busy) return
        state.update { it.copy(busy = true) }
        viewModelScope.launch {
            // A sync that fails outright counts what waits as it stands: nothing is assumed sent.
            val left = runCatching { accounts.sendWaiting() }.getOrElse { accounts.waitingChanges.first() }
            if (left == 0) {
                signOut()
            } else {
                savedState[DIALOG] = AccountDialog.NOT_SENT
                savedState[NOT_SENT] = left
                state.value = AccountActionsState(dialog = AccountDialog.NOT_SENT, notSent = left)
            }
        }
    }

    /** "Sign out anyway": the changes not sent wait on this phone. */
    fun onConfirmSignOutAnyway() {
        if (state.value.busy) return
        state.update { it.copy(busy = true) }
        viewModelScope.launch { signOut() }
    }

    private suspend fun signOut() {
        runCatching { accounts.signOut() }
        finish(AccountMessage.SIGNED_OUT)
    }

    fun onConfirmDelete() {
        if (state.value.busy) return
        val typed = password
        if (typed.isEmpty()) {
            state.update { it.copy(error = DeleteError.PasswordMissing) }
            return
        }
        state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = runCatching { accounts.deleteAccount(typed) }.getOrDefault(AccountResult.ServerTrouble)
            when (result) {
                AccountResult.Done -> finish(AccountMessage.DELETED)
                AccountResult.SignedOut -> finish(AccountMessage.SIGNED_OUT_BY_HEADQUARTERS)
                else -> state.update { it.copy(busy = false, error = errorFor(result)) }
            }
        }
    }

    private fun open(dialog: AccountDialog) {
        password = ""
        savedState[DIALOG] = dialog
        state.value = AccountActionsState(dialog = dialog)
    }

    private suspend fun finish(message: AccountMessage) {
        password = ""
        savedState[DIALOG] = null
        savedState[NOT_SENT] = null
        state.value = AccountActionsState()
        messages.send(message)
    }

    private companion object {
        const val DIALOG = "account_dialog"
        const val NOT_SENT = "not_sent"
    }
}

private fun errorFor(result: AccountResult): DeleteError = when (result) {
    AccountResult.WrongCredentials -> DeleteError.WrongPassword
    is AccountResult.TooManyTries -> DeleteError.TooManyTries(result.waitSeconds)
    AccountResult.NoConnection -> DeleteError.NoConnection
    else -> DeleteError.ServerTrouble
}
