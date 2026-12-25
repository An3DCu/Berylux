package com.anadcurukovic.berylux.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.anadcurukovic.berylux.core.domain.RegisterUseCase
import com.anadcurukovic.berylux.core.domain.SignInUseCase
import com.anadcurukovic.berylux.core.google.GoogleAnswer
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.model.SignedInBy
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeGoogleAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeProfileRepository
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
import java.time.Instant

/** "Continue with Google", with the test in place of Google's account sheet. */
class GoogleStepsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val accounts = FakeAccountRepository()
    private val google = FakeGoogleAccountRepository(accounts)
    private val profiles = FakeProfileRepository(
        Profile(id = 1, name = "Marlowe", lux = 0, pickSeed = 11, createdAt = Instant.EPOCH),
    )
    private val done = mutableListOf<SignedInBy>()

    private fun viewModel(google: FakeGoogleAccountRepository = this.google) = CredentialsViewModel(
        openOnRegister = false,
        accounts = accounts,
        googleAccounts = google,
        register = RegisterUseCase(accounts, profiles, FakeSettingsRepository(), FakeTimeSource()),
        signIn = SignInUseCase(accounts, profiles, FakeSettingsRepository(), FakeTimeSource(), google),
        savedState = SavedStateHandle(),
    )

    private fun TestScope.watched(): CredentialsViewModel = viewModel().also { vm ->
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.doneFlow.collect { done += it } }
    }

    private fun picked(token: String, email: String = "Player@Example.com") = GoogleAnswer.Picked(token, email)

    private fun CredentialsViewModel.state() = uiState.value

    /** Taps the button and picks an account, to [answer]. */
    private fun CredentialsViewModel.continueTo(answer: AccountResult) {
        accounts.answer = answer
        google.onContinue()
        google.onAnswer(picked("first"))
    }

    @Test
    fun `the button opens Google's sheet over an unchecked form, and the pick signs in`() = runTest {
        val vm = watched()
        vm.onSubmit()

        vm.google.onContinue()

        assertThat(vm.state().askGoogle).isEqualTo(GoogleAsk.SIGN_IN)
        assertThat(vm.state().busy).isTrue()
        assertThat(vm.state().emailProblem).isNull()
        vm.google.onAnswer(picked("first"))
        assertThat(google.signIns).containsExactly("first" to "player@example.com")
        assertThat(vm.state().askGoogle).isNull()
        assertThat(vm.state().busy).isFalse()
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `an account Google just made is told as a register`() = runTest {
        watched().continueTo(AccountResult.NewAccount)
        assertThat(done).containsExactly(SignedInBy.REGISTER)
    }

    @Test
    fun `closing the sheet changes nothing, and Google failing has a line`() = runTest {
        val vm = watched()
        val before = vm.state()
        vm.google.onContinue()
        vm.google.onAnswer(GoogleAnswer.Closed)
        assertThat(vm.state()).isEqualTo(before)

        vm.google.onContinue()
        vm.google.onAnswer(GoogleAnswer.Failed)
        assertThat(vm.state()).isEqualTo(before.copy(error = FormError.GoogleFailed))
        assertThat(google.signIns).isEmpty()
        // An answer nobody asked for is dropped.
        vm.google.onAnswer(picked("late"))
        assertThat(google.signIns).isEmpty()
    }

    @Test
    fun `each answer that isn't a sign-in has its line`() = runTest {
        val vm = watched()
        val lines = listOf(
            AccountResult.EmailHasPassword to FormError.EmailHasPassword,
            AccountResult.EmailUnavailable to FormError.EmailUnavailable,
            AccountResult.GoogleRefused to FormError.GoogleFailed,
            AccountResult.NoConnection to FormError.NoConnection,
            AccountResult.TooManyTries(60) to FormError.TooManyTries(60),
            AccountResult.ServerTrouble to FormError.ServerTrouble,
        )
        for ((answer, line) in lines) {
            vm.continueTo(answer)
            assertThat(vm.state().error).isEqualTo(line)
            assertThat(vm.state().busy).isFalse()
        }
        assertThat(done).isEmpty()
    }

    @Test
    fun `an empty account asks Google again at once, and takes this phone's file with the second token`() = runTest {
        val vm = watched()

        vm.continueTo(AccountResult.AskGoogle)

        assertThat(vm.state().askGoogle).isEqualTo(GoogleAsk.EMPTY_ACCOUNT)
        assertThat(vm.state().busy).isTrue()
        assertThat(done).isEmpty()
        vm.google.onAnswer(picked("second"))
        assertThat(accounts.kept).containsExactly("phone:google:second")
        assertThat(vm.state().busy).isFalse()
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `an empty account's second sheet closed or failed signs out again`() = runTest {
        val vm = watched()
        vm.continueTo(AccountResult.AskGoogle)
        vm.google.onAnswer(GoogleAnswer.Closed)
        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(vm.state().error).isNull()
        assertThat(vm.state().busy).isFalse()

        vm.continueTo(AccountResult.AskGoogle)
        accounts.fileAnswer = AccountResult.NoConnection
        vm.google.onAnswer(picked("second"))
        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(vm.state().error).isEqualTo(FormError.NoConnection)
        assertThat(done).isEmpty()
    }

    @Test
    fun `keeping this phone's asks Google again, and closing that sheet brings the question back`() = runTest {
        val vm = watched()
        vm.continueTo(AccountResult.TwoFiles)
        assertThat(vm.state().twoFiles).isEqualTo(TwoFilesState())
        assertThat(vm.state().busy).isFalse()

        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        assertThat(vm.state().twoFiles).isEqualTo(TwoFilesState(busy = true))
        assertThat(vm.state().askGoogle).isEqualTo(GoogleAsk.KEEP_PHONE)
        assertThat(accounts.kept).isEmpty()
        vm.google.onAnswer(GoogleAnswer.Closed)
        assertThat(vm.state().twoFiles).isEqualTo(TwoFilesState())
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")

        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        vm.google.onAnswer(picked("second"))
        assertThat(accounts.kept).containsExactly("phone:google:second")
        assertThat(vm.state().twoFiles).isNull()
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `a refused token says whether another account was picked`() = runTest {
        val vm = watched()
        vm.continueTo(AccountResult.TwoFiles)
        accounts.fileAnswer = AccountResult.GoogleRefused

        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        vm.google.onAnswer(picked("second", email = "someone.else@example.com"))
        assertThat(vm.state().twoFiles).isEqualTo(TwoFilesState(error = FormError.GoogleOther))

        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        vm.google.onAnswer(picked("third"))
        assertThat(vm.state().twoFiles).isEqualTo(TwoFilesState(error = FormError.GoogleFailed))
    }

    @Test
    fun `keeping the account's needs no second token`() = runTest {
        val vm = watched()
        vm.continueTo(AccountResult.TwoFiles)
        vm.onTwoFiles(TwoFilesAnswer.KEEP_ACCOUNT)
        assertThat(accounts.kept).containsExactly("account")
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `a screen gone while Google is asked again ends the sign-in`() = runTest {
        val vm = watched()
        vm.continueTo(AccountResult.AskGoogle)
        ViewModelStore().apply { put("credentials", vm) }.clear()
        assertThat(accounts.signedInAs.first()).isNull()
    }

    @Test
    fun `without a client ID the button isn't offered`() {
        assertThat(viewModel().state().offersGoogle).isTrue()
        val none = FakeGoogleAccountRepository(accounts, clientId = null)
        assertThat(viewModel(none).state().offersGoogle).isFalse()
    }
}
