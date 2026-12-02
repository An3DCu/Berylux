package com.anadcurukovic.berylux.feature.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.AccountRules
import com.anadcurukovic.berylux.core.domain.RegisterUseCase
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.model.AccountField
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.FieldProblem
import com.anadcurukovic.berylux.core.model.SignedInBy
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CredentialsTab { SIGN_IN, REGISTER }

/** A line for the whole form, under the fields. */
sealed interface FormError {
    data object WrongCredentials : FormError

    data object EmailUnavailable : FormError

    data class TooManyTries(val waitSeconds: Long) : FormError

    data object NoConnection : FormError

    data object ServerTrouble : FormError

    /** The API found the profile wrong: a field this form doesn't have. */
    data object ProfileTurnedBack : FormError

    /** Debug builds on Android 17: the local network prompt was denied. */
    data object LocalNetworkDenied : FormError
}

/**
 * @property emailProblem and [passwordProblem] show after the first try, then follow the typing.
 * A problem the API named stays until that field changes.
 * @property confirmMismatch Register only: the confirm field doesn't match the password.
 */
data class CredentialsUiState(
    val tab: CredentialsTab,
    val emailProblem: FieldProblem? = null,
    val passwordProblem: FieldProblem? = null,
    val confirmMismatch: Boolean = false,
    val error: FormError? = null,
    val busy: Boolean = false,
)

/**
 * Sign in and register. The email and the tab survive process death. The passwords never leave
 * this ViewModel and are in no saved state. They go with the process. The form comes back quiet
 * and shows its problems again from the next try.
 */
@HiltViewModel(assistedFactory = CredentialsViewModel.Factory::class)
class CredentialsViewModel @AssistedInject constructor(
    @Assisted openOnRegister: Boolean,
    private val accounts: AccountRepository,
    private val register: RegisterUseCase,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(openOnRegister: Boolean): CredentialsViewModel
    }

    private val form = MutableStateFlow(
        Form(
            tab = savedState[TAB] ?: if (openOnRegister) CredentialsTab.REGISTER else CredentialsTab.SIGN_IN,
            email = savedState[EMAIL] ?: "",
        ),
    )
    private val events = Channel<SignedInBy>(Channel.BUFFERED)

    /** The fields' text as Compose state: a keystroke shows in the same frame. */
    var email: String by mutableStateOf(form.value.email)
        private set
    var password: String by mutableStateOf("")
        private set
    var confirm: String by mutableStateOf("")
        private set

    /** Signed in: leave the screen, and Settings says how. */
    val doneFlow: Flow<SignedInBy> = events.receiveAsFlow()

    val uiState: StateFlow<CredentialsUiState> = form
        .map(::uiStateOf)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), uiStateOf(form.value))

    fun onTab(tab: CredentialsTab) {
        if (form.value.busy) return
        savedState[TAB] = tab
        form.update { it.copy(tab = tab, tried = false, apiEmail = null, apiPassword = null, error = null) }
    }

    fun onEmailChange(email: String) {
        this.email = email
        savedState[EMAIL] = email
        form.update { it.copy(email = email, apiEmail = null) }
    }

    fun onPasswordChange(password: String) {
        this.password = password
        form.update { it.copy(password = password, apiPassword = null) }
    }

    fun onConfirmChange(confirm: String) {
        this.confirm = confirm
        form.update { it.copy(confirm = confirm) }
    }

    /** A tap on Sign in or Register: checks the form, then sends it. */
    fun onSubmit() {
        if (checkForm()) send()
    }

    /**
     * Marks the form tried and says whether it can go: not busy, and nothing wrong on the phone's
     * side. The screen asks Android 17's local network question between this and [send].
     */
    fun checkForm(): Boolean {
        val current = form.value
        if (current.busy) return false
        form.update { it.copy(tried = true) }
        return !localProblems(current)
    }

    /** Sends what's in the form now. */
    fun send() {
        val sent = form.value
        if (sent.busy || localProblems(sent)) return
        form.update { it.copy(busy = true, error = null, apiEmail = null, apiPassword = null) }
        viewModelScope.launch {
            val result = runCatching {
                when (sent.tab) {
                    CredentialsTab.REGISTER -> register(sent.email, sent.password)
                    CredentialsTab.SIGN_IN -> accounts.signIn(AccountRules.cleanEmail(sent.email), sent.password)
                }
            }.getOrDefault(AccountResult.ServerTrouble)
            form.update { it.copy(busy = false) }
            if (result == AccountResult.Done) {
                events.send(if (sent.tab == CredentialsTab.REGISTER) SignedInBy.REGISTER else SignedInBy.SIGN_IN)
            } else {
                form.update { answered(it, result) }
            }
        }
    }

    /** Android's local network prompt was denied: nothing was sent. */
    fun onLocalNetworkDenied() {
        form.update { it.copy(error = FormError.LocalNetworkDenied) }
    }

    private fun uiStateOf(f: Form) = CredentialsUiState(
        tab = f.tab,
        emailProblem = AccountRules.emailProblem(f.email).takeIf { f.tried } ?: f.apiEmail,
        passwordProblem = AccountRules.passwordProblem(f.password).takeIf { f.tried } ?: f.apiPassword,
        confirmMismatch = f.tried && f.tab == CredentialsTab.REGISTER && f.confirm != f.password,
        error = f.error,
        busy = f.busy,
    )

    private companion object {
        const val TAB = "tab"
        const val EMAIL = "email"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** What the form holds. The passwords live only here, in no saved state. */
private data class Form(
    val tab: CredentialsTab,
    val email: String,
    val password: String = "",
    val confirm: String = "",
    val tried: Boolean = false,
    val apiEmail: FieldProblem? = null,
    val apiPassword: FieldProblem? = null,
    val error: FormError? = null,
    val busy: Boolean = false,
)

private fun localProblems(f: Form): Boolean =
    AccountRules.emailProblem(f.email) != null ||
        AccountRules.passwordProblem(f.password) != null ||
        (f.tab == CredentialsTab.REGISTER && f.confirm != f.password)

/** What the form shows for an answer that isn't a sign in. */
private fun answered(f: Form, result: AccountResult): Form = when (result) {
    is AccountResult.Invalid -> f.copy(
        apiEmail = result.problems[AccountField.EMAIL],
        apiPassword = result.problems[AccountField.PASSWORD],
        error = FormError.ProfileTurnedBack.takeIf { result.problems.keys.any { it !in FORM_FIELDS } },
    )
    AccountResult.WrongCredentials -> f.copy(error = FormError.WrongCredentials)
    AccountResult.EmailUnavailable -> f.copy(error = FormError.EmailUnavailable)
    is AccountResult.TooManyTries -> f.copy(error = FormError.TooManyTries(result.waitSeconds))
    AccountResult.NoConnection -> f.copy(error = FormError.NoConnection)
    else -> f.copy(error = FormError.ServerTrouble)
}

// The fields this form has. Anything else the API names is the profile's.
private val FORM_FIELDS = setOf(AccountField.EMAIL, AccountField.PASSWORD)
