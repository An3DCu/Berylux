package com.anadcurukovic.berylux.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.anadcurukovic.berylux.core.domain.RegisterUseCase
import com.anadcurukovic.berylux.core.domain.SignInUseCase
import com.anadcurukovic.berylux.core.model.AccountField
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.FieldProblem
import com.anadcurukovic.berylux.core.model.Profile
import com.anadcurukovic.berylux.core.model.SignedInBy
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeGoogleAccountRepository
import com.anadcurukovic.berylux.core.testing.FakeProfileRepository
import com.anadcurukovic.berylux.core.testing.FakeSettingsRepository
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.anadcurukovic.berylux.core.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class CredentialsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val accounts = FakeAccountRepository()
    private val profiles = FakeProfileRepository(
        Profile(id = 1, name = "Marlowe", lux = 0, pickSeed = 11, createdAt = Instant.EPOCH),
    )
    private val register = RegisterUseCase(accounts, profiles, FakeSettingsRepository(), FakeTimeSource())

    // Email alone, as in a build without Google. GoogleStepsTest has the other.
    private val google = FakeGoogleAccountRepository(accounts, clientId = null)
    private val signIn = SignInUseCase(accounts, profiles, FakeSettingsRepository(), FakeTimeSource(), google)
    private val savedState = SavedStateHandle()
    private val done = mutableListOf<SignedInBy>()

    private fun viewModel(openOnRegister: Boolean = false) =
        CredentialsViewModel(openOnRegister, accounts, google, register, signIn, savedState)

    private fun TestScope.watch(viewModel: CredentialsViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.doneFlow.collect { done += it } }
    }

    private fun CredentialsViewModel.fill(email: String, password: String, confirm: String = password) {
        onEmailChange(email)
        onPasswordChange(password)
        onConfirmChange(confirm)
    }

    @Test
    fun `it opens on the tab the card asked for`() {
        assertThat(viewModel(openOnRegister = false).uiState.value.tab).isEqualTo(CredentialsTab.SIGN_IN)
        assertThat(CredentialsViewModel(true, accounts, google, register, signIn, SavedStateHandle()).uiState.value.tab)
            .isEqualTo(CredentialsTab.REGISTER)
    }

    @Test
    fun `problems show after the first try, then follow the typing`() = runTest {
        val vm = viewModel()
        watch(vm)
        assertThat(vm.uiState.value.emailProblem).isNull()

        vm.onSubmit()

        assertThat(vm.uiState.value.emailProblem).isEqualTo(FieldProblem.MISSING)
        assertThat(vm.uiState.value.passwordProblem).isEqualTo(FieldProblem.MISSING)
        vm.onEmailChange("player@example")
        assertThat(vm.uiState.value.emailProblem).isEqualTo(FieldProblem.INVALID)
        vm.onEmailChange("player@example.com")
        assertThat(vm.uiState.value.emailProblem).isNull()
        vm.onPasswordChange("too short")
        assertThat(vm.uiState.value.passwordProblem).isEqualTo(FieldProblem.TOO_SHORT)
        assertThat(accounts.signIns).isEmpty()
    }

    @Test
    fun `sign in sends the email cleaned and the password as typed, then leaves`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("  Player@Example.com ", " correct horse ")

        vm.onSubmit()

        assertThat(accounts.signIns).containsExactly("player@example.com" to " correct horse ")
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `register waits for the two passwords to agree`() = runTest {
        val vm = viewModel(openOnRegister = true)
        watch(vm)
        vm.fill("player@example.com", "correct horse battery", confirm = "correct horse batery")

        vm.onSubmit()

        assertThat(vm.uiState.value.confirmMismatch).isTrue()
        assertThat(accounts.registered).isEmpty()

        vm.onConfirmChange("correct horse battery")
        assertThat(vm.uiState.value.confirmMismatch).isFalse()
        vm.onSubmit()

        assertThat(accounts.registered.single().email).isEqualTo("player@example.com")
        assertThat(accounts.registered.single().name).isEqualTo("Marlowe")
        assertThat(done).containsExactly(SignedInBy.REGISTER)
    }

    @Test
    fun `each answer that isn't a sign in has its line`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")
        val lines = mapOf(
            AccountResult.WrongCredentials to FormError.WrongCredentials,
            AccountResult.EmailUnavailable to FormError.EmailUnavailable,
            AccountResult.TooManyTries(900) to FormError.TooManyTries(900),
            AccountResult.NoConnection to FormError.NoConnection,
            AccountResult.ServerTrouble to FormError.ServerTrouble,
            AccountResult.NoServer to FormError.ServerTrouble,
        )
        for ((answer, line) in lines) {
            accounts.answer = answer
            vm.onSubmit()
            assertThat(vm.uiState.value.error).isEqualTo(line)
        }
        assertThat(done).isEmpty()
    }

    @Test
    fun `a field the API finds wrong shows at the field until it changes`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")
        accounts.answer = AccountResult.Invalid(mapOf(AccountField.EMAIL to FieldProblem.INVALID))

        vm.onSubmit()

        assertThat(vm.uiState.value.emailProblem).isEqualTo(FieldProblem.INVALID)
        assertThat(vm.uiState.value.error).isNull()
        vm.onEmailChange("other@example.com")
        assertThat(vm.uiState.value.emailProblem).isNull()
    }

    @Test
    fun `a profile the API turns back gets the form's own line`() = runTest {
        val vm = viewModel(openOnRegister = true)
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")
        accounts.answer = AccountResult.Invalid(mapOf(AccountField.TIME_ZONE to FieldProblem.INVALID))

        vm.onSubmit()

        assertThat(vm.uiState.value.error).isEqualTo(FormError.ProfileTurnedBack)
    }

    @Test
    fun `while it waits, the form is busy and a second tap sends nothing`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")
        val hold = CompletableDeferred<Unit>()
        accounts.hold = hold

        vm.onSubmit()
        vm.onSubmit()

        assertThat(vm.uiState.value.busy).isTrue()
        assertThat(accounts.signIns).hasSize(1)
        hold.complete(Unit)
        assertThat(vm.uiState.value.busy).isFalse()
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `switching tabs starts the form over and keeps what was typed`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")
        accounts.answer = AccountResult.WrongCredentials
        vm.onSubmit()

        vm.onTab(CredentialsTab.REGISTER)

        assertThat(vm.uiState.value).isEqualTo(CredentialsUiState(tab = CredentialsTab.REGISTER))
        assertThat(vm.email).isEqualTo("player@example.com")
        assertThat(vm.password).isEqualTo("correct horse battery")
    }

    @Test
    fun `process death keeps the email and the tab, never a password, and comes back quiet`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.onTab(CredentialsTab.REGISTER)
        vm.fill("player@example", "correct horse battery")
        vm.onSubmit()
        assertThat(vm.uiState.value.emailProblem).isEqualTo(FieldProblem.INVALID)

        assertThat(savedState.keys().map { savedState.get<Any>(it) }).doesNotContain("correct horse battery")
        val again = viewModel()
        assertThat(again.uiState.value).isEqualTo(CredentialsUiState(tab = CredentialsTab.REGISTER))
        assertThat(again.email).isEqualTo("player@example")
        assertThat(again.password).isEmpty()
        assertThat(again.confirm).isEmpty()
    }

    @Test
    fun `the check marks the form tried, and passes only a good form`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example", "correct horse battery")

        assertThat(vm.checkForm()).isFalse()
        assertThat(vm.uiState.value.emailProblem).isEqualTo(FieldProblem.INVALID)

        vm.onEmailChange("player@example.com")
        assertThat(vm.checkForm()).isTrue()
        assertThat(accounts.signIns).isEmpty()
    }

    @Test
    fun `a denied local network prompt sends nothing and says why`() = runTest {
        val vm = viewModel()
        watch(vm)
        vm.fill("player@example.com", "correct horse battery")

        assertThat(vm.checkForm()).isTrue()
        vm.onLocalNetworkDenied()

        assertThat(vm.uiState.value.error).isEqualTo(FormError.LocalNetworkDenied)
        assertThat(accounts.signIns).isEmpty()

        // Allowed on the next tap: the call goes and the line clears.
        vm.send()
        assertThat(accounts.signIns).hasSize(1)
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `two files open the question, and keeping this phone's sends the password just typed`() = runTest {
        val vm = viewModel()
        watch(vm)
        accounts.answer = AccountResult.TwoFiles
        vm.fill("player@example.com", "correct horse battery")

        vm.onSubmit()

        assertThat(vm.uiState.value.twoFiles).isEqualTo(TwoFilesState())
        assertThat(done).isEmpty()
        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        assertThat(accounts.kept).containsExactly("phone:correct horse battery")
        assertThat(vm.uiState.value.twoFiles).isNull()
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `a choice that can't go keeps the question open with its line, and Back signs out again`() = runTest {
        val vm = viewModel()
        watch(vm)
        accounts.answer = AccountResult.TwoFiles
        vm.fill("player@example.com", "correct horse battery")
        vm.onSubmit()
        accounts.fileAnswer = AccountResult.NoConnection

        vm.onTwoFiles(TwoFilesAnswer.KEEP_ACCOUNT)

        assertThat(vm.uiState.value.twoFiles).isEqualTo(TwoFilesState(error = FormError.NoConnection))
        assertThat(accounts.kept).containsExactly("account")
        vm.onTwoFiles(TwoFilesAnswer.BACK)
        assertThat(vm.uiState.value.twoFiles).isNull()
        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(done).isEmpty()
    }

    @Test
    fun `while a choice is sent, both buttons wait and Back does nothing`() = runTest {
        val vm = viewModel()
        watch(vm)
        accounts.answer = AccountResult.TwoFiles
        vm.fill("player@example.com", "correct horse battery")
        vm.onSubmit()
        accounts.hold = CompletableDeferred()

        vm.onTwoFiles(TwoFilesAnswer.KEEP_ACCOUNT)
        vm.onTwoFiles(TwoFilesAnswer.KEEP_PHONE)
        vm.onTwoFiles(TwoFilesAnswer.BACK)

        assertThat(vm.uiState.value.twoFiles).isEqualTo(TwoFilesState(busy = true))
        assertThat(accounts.kept).containsExactly("account")
        accounts.hold!!.complete(Unit)
        assertThat(done).containsExactly(SignedInBy.SIGN_IN)
    }

    @Test
    fun `a screen gone with the question open ends the sign-in`() = runTest {
        val vm = viewModel()
        watch(vm)
        accounts.answer = AccountResult.TwoFiles
        vm.fill("player@example.com", "correct horse battery")
        vm.onSubmit()
        val store = ViewModelStore().apply { put("credentials", vm) }

        store.clear()

        assertThat(accounts.signedInAs.first()).isNull()
    }
}
