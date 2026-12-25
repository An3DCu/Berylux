package com.anadcurukovic.berylux.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.AccountRules
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.google.GoogleAnswer
import com.anadcurukovic.berylux.core.model.AccountProof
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

    /** Google couldn't answer, or the API turned its token away. */
    data object GoogleFailed : DeleteError

    /** Another Google account was picked to confirm the delete. */
    data object GoogleOther : DeleteError

    data class TooManyTries(val waitSeconds: Long) : DeleteError

    data object NoConnection : DeleteError

    data object ServerTrouble : DeleteError
}

/** What Settings says once the phone is a guest again. */
enum class AccountMessage { SIGNED_OUT, DELETED, SIGNED_OUT_BY_HEADQUARTERS }

/**
 * [notSent] is how many changes the sign-out's sync left behind, for [AccountDialog.NOT_SENT].
 * [askGoogle] is while Google's account sheet is open to confirm a delete.
 */
data class AccountActionsState(
    val dialog: AccountDialog? = null,
    val error: DeleteError? = null,
    val busy: Boolean = false,
    val notSent: Int = 0,
    val askGoogle: Boolean = false,
)

/**
 * Signing out and deleting the account, from the Account card. The open dialog survives process
 * death. The password never leaves this ViewModel and is in no saved state. A Google account has
 * none: Google's account sheet confirms its delete.
 */
@HiltViewModel
class AccountActionsViewModel @Inject constructor(
    private val accounts: AccountRepository,
    google: GoogleAccountRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val state = MutableStateFlow(
        AccountActionsState(dialog = savedState[DIALOG], notSent = savedState[NOT_SENT] ?: 0),
    )
    private val messages = Channel<AccountMessage>(Channel.BUFFERED)

    val uiState: StateFlow<AccountActionsState> = state.asStateFlow()

    val googleClientId: String? = google.clientId

    /** Once the phone is a guest again: the message for Settings. */
    val messageFlow: Flow<AccountMessage> = messages.receiveAsFlow()

    /** The delete dialog's password, as Compose state: a keystroke shows in the same frame. */
    var password: String by mutableStateOf("")
        private set

    fun onSignOut() = show(AccountActionsState(AccountDialog.SIGN_OUT))

    fun onDelete() = show(AccountActionsState(AccountDialog.DELETE))

    /** Closes the dialog, unless it's waiting on the server. */
    fun onDismiss() {
        if (!state.value.busy) show(AccountActionsState())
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
            if (left > 0) {
                show(AccountActionsState(AccountDialog.NOT_SENT, notSent = left))
            } else {
                runCatching { accounts.signOut() }
                show(AccountActionsState(), AccountMessage.SIGNED_OUT)
            }
        }
    }

    /** "Sign out anyway": the changes not sent wait on this phone. */
    fun onConfirmSignOutAnyway() {
        if (state.value.busy) return
        state.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { accounts.signOut() }
            show(AccountActionsState(), AccountMessage.SIGNED_OUT)
        }
    }

    /** The dialog's red button. For a [google] account it opens Google's account sheet. */
    fun onConfirmDelete(google: Boolean = false) {
        val typed = password
        when {
            state.value.busy -> Unit
            google -> state.update { it.copy(busy = true, error = null, askGoogle = true) }
            typed.isEmpty() -> state.update { it.copy(error = DeleteError.PasswordMissing) }
            else -> {
                state.update { it.copy(busy = true, error = null) }
                viewModelScope.launch { delete(AccountProof.Password(typed)) }
            }
        }
    }

    /** What Google's sheet came to. Closing it leaves the dialog as it was. */
    fun onGoogleAnswer(answer: GoogleAnswer) {
        if (!state.value.askGoogle) return
        state.update { it.copy(askGoogle = false) }
        when (answer) {
            is GoogleAnswer.Picked -> viewModelScope.launch {
                val another = AccountRules.cleanEmail(answer.email) != accounts.signedInAs.first()
                delete(AccountProof.GoogleToken(answer.idToken), anotherAccount = another)
            }
            GoogleAnswer.Closed -> state.update { it.copy(busy = false) }
            GoogleAnswer.Failed -> state.update { it.copy(busy = false, error = DeleteError.GoogleFailed) }
        }
    }

    private suspend fun delete(proof: AccountProof, anotherAccount: Boolean = false) {
        val result = runCatching { accounts.deleteAccount(proof) }.getOrDefault(AccountResult.ServerTrouble)
        when (result) {
            AccountResult.Done -> show(AccountActionsState(), AccountMessage.DELETED)
            AccountResult.SignedOut -> show(AccountActionsState(), AccountMessage.SIGNED_OUT_BY_HEADQUARTERS)
            else -> state.update { it.copy(busy = false, error = errorFor(result, anotherAccount)) }
        }
    }

    /** Opens a dialog, or closes the one that's open, with a [message] once it's over. The password goes either way. */
    private fun show(next: AccountActionsState, message: AccountMessage? = null) {
        password = ""
        savedState[DIALOG] = next.dialog
        savedState[NOT_SENT] = next.notSent.takeIf { next.dialog == AccountDialog.NOT_SENT }
        state.value = next
        if (message != null) messages.trySend(message)
    }

    private companion object {
        const val DIALOG = "account_dialog"
        const val NOT_SENT = "not_sent"
    }
}

private fun errorFor(result: AccountResult, anotherAccount: Boolean): DeleteError = when (result) {
    AccountResult.GoogleRefused -> if (anotherAccount) DeleteError.GoogleOther else DeleteError.GoogleFailed
    AccountResult.WrongCredentials -> DeleteError.WrongPassword
    is AccountResult.TooManyTries -> DeleteError.TooManyTries(result.waitSeconds)
    AccountResult.NoConnection -> DeleteError.NoConnection
    else -> DeleteError.ServerTrouble
}
