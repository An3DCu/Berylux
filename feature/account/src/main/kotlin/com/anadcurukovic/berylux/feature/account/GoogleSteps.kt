package com.anadcurukovic.berylux.feature.account

import com.anadcurukovic.berylux.core.domain.AccountRules
import com.anadcurukovic.berylux.core.domain.SignInUseCase
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.core.google.GoogleAnswer
import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.SignedInBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Google's account sheet is open for. */
enum class GoogleAsk {
    SIGN_IN,

    /** The account is empty and takes this phone's file. That starts it over, which asks Google again. */
    EMPTY_ACCOUNT,

    /** "Keep this phone's", which starts the account over too. */
    KEEP_PHONE,
}

/**
 * "Continue with Google", on [CredentialsViewModel]'s form. The API takes each Google token once:
 * the one that signs in can't also start the account over, and the sheet comes up again for that.
 */
class GoogleSteps internal constructor(
    private val form: MutableStateFlow<Form>,
    private val events: SendChannel<SignedInBy>,
    private val scope: CoroutineScope,
    private val accounts: AccountRepository,
    private val signIn: SignInUseCase,
) {
    /** A tap on the button. The email form isn't checked: nothing in it is sent. */
    fun onContinue() {
        if (form.value.busy) return
        form.update {
            it.copy(
                busy = true,
                tried = false,
                apiEmail = null,
                apiPassword = null,
                error = null,
                askGoogle = GoogleAsk.SIGN_IN,
            )
        }
    }

    /** "Keep this phone's", for a Google account: the dialog waits while Google is asked again. */
    internal fun keepPhones() =
        form.update { it.copy(twoFiles = TwoFilesState(busy = true), askGoogle = GoogleAsk.KEEP_PHONE) }

    /** What the sheet came to. Closing it is no error. */
    fun onAnswer(answer: GoogleAnswer) {
        val ask = form.value.askGoogle ?: return
        form.update { it.copy(askGoogle = null) }
        when (answer) {
            is GoogleAnswer.Picked -> scope.launch { if (ask == GoogleAsk.SIGN_IN) send(answer) else keep(ask, answer) }
            GoogleAnswer.Closed -> stop(ask, error = null)
            GoogleAnswer.Failed -> stop(ask, FormError.GoogleFailed)
        }
    }

    private suspend fun send(picked: GoogleAnswer.Picked) {
        val email = AccountRules.cleanEmail(picked.email)
        val result = runCatching { signIn.withGoogle(picked.idToken, email) }.getOrDefault(AccountResult.ServerTrouble)
        form.update {
            when (result) {
                AccountResult.Done, AccountResult.NewAccount -> it.copy(busy = false)
                AccountResult.TwoFiles -> it.copy(busy = false, twoFiles = TwoFilesState(), googleEmail = email)
                AccountResult.AskGoogle -> it.copy(askGoogle = GoogleAsk.EMPTY_ACCOUNT, googleEmail = email)
                else -> answered(it, result).copy(busy = false)
            }
        }
        if (result == AccountResult.Done) events.send(SignedInBy.SIGN_IN)
        if (result == AccountResult.NewAccount) events.send(SignedInBy.REGISTER)
    }

    /** The second token, which starts the account over with this phone's file. */
    private suspend fun keep(ask: GoogleAsk, picked: GoogleAnswer.Picked) {
        val result = runCatching { signIn.keepThisPhones(AccountProof.GoogleToken(picked.idToken)) }
            .getOrDefault(AccountResult.ServerTrouble)
        when (result) {
            AccountResult.Done -> {
                form.update { afterChoice(it, result).copy(busy = false) }
                events.send(SignedInBy.SIGN_IN)
            }
            AccountResult.SignedOut -> form.update { afterChoice(it, result).copy(busy = false) }
            else -> {
                val another = AccountRules.cleanEmail(picked.email) != form.value.googleEmail
                val refused = result == AccountResult.GoogleRefused
                stop(ask, if (refused && another) FormError.GoogleOther else dialogError(result))
            }
        }
    }

    /** Nothing changed. The dialog stays open. An empty account's sign-in ends, as it does by email. */
    private fun stop(ask: GoogleAsk, error: FormError?) {
        if (ask == GoogleAsk.KEEP_PHONE) {
            form.update { it.copy(twoFiles = TwoFilesState(error = error)) }
            return
        }
        form.update { it.copy(busy = false, error = error, googleEmail = null) }
        if (ask == GoogleAsk.EMPTY_ACCOUNT) scope.launch { runCatching { accounts.cancelSignIn() } }
    }
}
