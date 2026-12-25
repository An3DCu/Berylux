package com.anadcurukovic.berylux.feature.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anadcurukovic.berylux.core.domain.AccountRules
import com.anadcurukovic.berylux.core.domain.RegisterUseCase
import com.anadcurukovic.berylux.core.domain.SignInUseCase
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.domain.repository.GoogleAccountRepository
import com.anadcurukovic.berylux.core.model.AccountField
import com.anadcurukovic.berylux.core.model.AccountProof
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

    /** Google's email has a password account. */
    data object EmailHasPassword : FormError

    /** Google couldn't answer, or the API turned its token away. */
    data object GoogleFailed : FormError

    /** Another Google account was picked to confirm this one. */
    data object GoogleOther : FormError

    data class TooManyTries(val waitSeconds: Long) : FormError

    data object NoConnection : FormError

    data object ServerTrouble : FormError

    /** The API found the profile wrong: a field this form doesn't have. */
    data object ProfileTurnedBack : FormError

    /** Debug builds on Android 17: the local network prompt was denied. */
    data object LocalNetworkDenied : FormError
}

/**
 * "Two files, one detective", open. [busy] while the choice is sent. [error] is the line for a
 * choice that didn't go: the dialog stays, with the phone as it was.
 */
data class TwoFilesState(val busy: Boolean = false, val error: FormError? = null)

/** An answer to "Two files, one detective". */
enum class TwoFilesAnswer { KEEP_PHONE, KEEP_ACCOUNT, BACK }

/**
 * @property emailProblem and [passwordProblem] show after the first try, then follow the typing.
 * A problem the API named stays until that field changes.
 * @property confirmMismatch Register only: the confirm field doesn't match the password.
 * @property twoFiles Sign in only: the phone and the account each have a file, and one is kept.
 * @property offersGoogle whether this build has "Continue with Google".
 * @property askGoogle Google's account sheet is open, and what for.
 */
data class CredentialsUiState(
    val tab: CredentialsTab,
    val emailProblem: FieldProblem? = null,
    val passwordProblem: FieldProblem? = null,
    val confirmMismatch: Boolean = false,
    val error: FormError? = null,
    val busy: Boolean = false,
    val twoFiles: TwoFilesState? = null,
    val offersGoogle: Boolean = false,
    val askGoogle: GoogleAsk? = null,
)

/**
 * Sign in and register. The email and the tab survive process death. The passwords never leave
 * this ViewModel and are in no saved state. They go with the process. The form comes back quiet
 * and shows its problems again from the next try. The password stays held while "Two files, one
 * detective" is open: keeping this phone's file asks the server again with it. A Google account has
 * none, and Google is asked again instead ([google]).
 */
@HiltViewModel(assistedFactory = CredentialsViewModel.Factory::class)
class CredentialsViewModel @AssistedInject constructor(
    @Assisted openOnRegister: Boolean,
    private val accounts: AccountRepository,
    googleAccounts: GoogleAccountRepository,
    private val register: RegisterUseCase,
    private val signIn: SignInUseCase,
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
            offersGoogle = googleAccounts.clientId != null,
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

    /** "Continue with Google", on the same form. */
    val google = GoogleSteps(form, events, viewModelScope, accounts, signIn)
    val googleClientId: String? = googleAccounts.clientId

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
                    CredentialsTab.SIGN_IN -> signIn(sent.email, sent.password)
                }
            }.getOrDefault(AccountResult.ServerTrouble)
            form.update { it.copy(busy = false) }
            when (result) {
                AccountResult.Done ->
                    events.send(if (sent.tab == CredentialsTab.REGISTER) SignedInBy.REGISTER else SignedInBy.SIGN_IN)
                AccountResult.TwoFiles -> form.update { it.copy(twoFiles = TwoFilesState()) }
                else -> form.update { answered(it, result) }
            }
        }
    }

    /** Android's local network prompt was denied: nothing was sent. */
    fun onLocalNetworkDenied() {
        form.update { it.copy(error = FormError.LocalNetworkDenied) }
    }

    /**
     * An answer to "Two files, one detective", ignored while one is being sent. Keeping this
     * phone's starts the account over with this phone's file, after the password just typed or
     * Google again.
     * Keeping the account's replaces this phone's file. Back signs out again, nothing changed.
     */
    fun onTwoFiles(answer: TwoFilesAnswer) {
        if (form.value.twoFiles?.busy != false) return
        when {
            answer == TwoFilesAnswer.BACK -> {
                form.update { it.copy(twoFiles = null, googleEmail = null) }
                viewModelScope.launch { runCatching { accounts.cancelSignIn() } }
            }
            answer == TwoFilesAnswer.KEEP_PHONE && form.value.googleEmail != null -> google.keepPhones()
            else -> {
                form.update { it.copy(twoFiles = TwoFilesState(busy = true)) }
                viewModelScope.launch {
                    val result = runCatching {
                        if (answer == TwoFilesAnswer.KEEP_PHONE) {
                            signIn.keepThisPhones(AccountProof.Password(form.value.password))
                        } else {
                            accounts.keepAccountFile()
                        }
                    }.getOrDefault(AccountResult.ServerTrouble)
                    form.update { afterChoice(it, result) }
                    if (result == AccountResult.Done) events.send(SignedInBy.SIGN_IN)
                }
            }
        }
    }

    /** Gone with the question still open, as a link from a notice can do: the sign-in is ended. */
    override fun onCleared() {
        if (form.value.twoFiles != null || form.value.googleEmail != null) accounts.leaveSignIn()
    }

    private companion object {
        const val TAB = "tab"
        const val EMAIL = "email"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

private fun uiStateOf(f: Form) = CredentialsUiState(
    tab = f.tab,
    emailProblem = AccountRules.emailProblem(f.email).takeIf { f.tried } ?: f.apiEmail,
    passwordProblem = AccountRules.passwordProblem(f.password).takeIf { f.tried } ?: f.apiPassword,
    confirmMismatch = f.tried && f.tab == CredentialsTab.REGISTER && f.confirm != f.password,
    error = f.error,
    busy = f.busy,
    twoFiles = f.twoFiles,
    offersGoogle = f.offersGoogle,
    askGoogle = f.askGoogle,
)

/**
 * What the form holds. The passwords live only here, in no saved state. [googleEmail] is the
 * account a Google sign-in is for, while its file question is open.
 */
internal data class Form(
    val tab: CredentialsTab,
    val email: String,
    val password: String = "",
    val confirm: String = "",
    val tried: Boolean = false,
    val apiEmail: FieldProblem? = null,
    val apiPassword: FieldProblem? = null,
    val error: FormError? = null,
    val busy: Boolean = false,
    val twoFiles: TwoFilesState? = null,
    val offersGoogle: Boolean = false,
    val askGoogle: GoogleAsk? = null,
    val googleEmail: String? = null,
)

private fun localProblems(f: Form): Boolean =
    AccountRules.emailProblem(f.email) != null ||
        AccountRules.passwordProblem(f.password) != null ||
        (f.tab == CredentialsTab.REGISTER && f.confirm != f.password)

/** What the form shows for an answer that isn't a sign in. */
internal fun answered(f: Form, result: AccountResult): Form = when (result) {
    is AccountResult.Invalid -> f.copy(
        apiEmail = result.problems[AccountField.EMAIL],
        apiPassword = result.problems[AccountField.PASSWORD],
        error = FormError.ProfileTurnedBack.takeIf { result.problems.keys.any { it !in FORM_FIELDS } },
    )
    AccountResult.WrongCredentials -> f.copy(error = FormError.WrongCredentials)
    AccountResult.EmailUnavailable -> f.copy(error = FormError.EmailUnavailable)
    AccountResult.EmailHasPassword -> f.copy(error = FormError.EmailHasPassword)
    AccountResult.GoogleRefused -> f.copy(error = FormError.GoogleFailed)
    is AccountResult.TooManyTries -> f.copy(error = FormError.TooManyTries(result.waitSeconds))
    AccountResult.NoConnection -> f.copy(error = FormError.NoConnection)
    else -> f.copy(error = FormError.ServerTrouble)
}

/** The form once a choice was sent: settled, or the dialog again with its line. */
internal fun afterChoice(f: Form, result: AccountResult): Form = when (result) {
    AccountResult.Done -> f.copy(twoFiles = null, googleEmail = null)
    // The sign-in ended under it: back to the form, signed out.
    AccountResult.SignedOut -> f.copy(twoFiles = null, googleEmail = null, error = FormError.ServerTrouble)
    else -> f.copy(twoFiles = TwoFilesState(error = dialogError(result)))
}

/** The line for a choice that didn't go. */
internal fun dialogError(result: AccountResult): FormError = when (result) {
    is AccountResult.TooManyTries -> FormError.TooManyTries(result.waitSeconds)
    AccountResult.NoConnection -> FormError.NoConnection
    AccountResult.GoogleRefused -> FormError.GoogleFailed
    else -> FormError.ServerTrouble
}

// The fields this form has. Anything else the API names is the profile's.
private val FORM_FIELDS = setOf(AccountField.EMAIL, AccountField.PASSWORD)
