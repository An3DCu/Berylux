package com.anadcurukovic.berylux.feature.settings

import androidx.lifecycle.SavedStateHandle
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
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

class AccountActionsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val accounts = FakeAccountRepository(signedInAs = "player@example.com")
    private val savedState = SavedStateHandle()
    private val messages = mutableListOf<AccountMessage>()

    // Built lazily: the main dispatcher rule has to be in place first.
    private val viewModel by lazy { AccountActionsViewModel(accounts, savedState) }

    private fun TestScope.watch() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.messageFlow.collect { messages += it }
        }
    }

    private fun state() = viewModel.uiState.value

    @Test
    fun `sign out asks first, then leaves a guest and says so`() = runTest {
        watch()
        viewModel.onSignOut()
        assertThat(state().dialog).isEqualTo(AccountDialog.SIGN_OUT)
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")

        viewModel.onConfirmSignOut()

        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(state()).isEqualTo(AccountActionsState())
        assertThat(messages).containsExactly(AccountMessage.SIGNED_OUT)
    }

    @Test
    fun `Not yet closes the dialog and keeps the account`() = runTest {
        watch()
        viewModel.onSignOut()

        viewModel.onDismiss()

        assertThat(state().dialog).isNull()
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
        assertThat(messages).isEmpty()
    }

    @Test
    fun `delete needs a password before it sends anything`() = runTest {
        viewModel.onDelete()

        viewModel.onConfirmDelete()

        assertThat(state().error).isEqualTo(DeleteError.PasswordMissing)
        assertThat(accounts.deletes).isEmpty()
        viewModel.onPasswordChange("c")
        assertThat(state().error).isNull()
    }

    @Test
    fun `a wrong password keeps the dialog open with its line`() = runTest {
        watch()
        accounts.answer = AccountResult.WrongCredentials
        viewModel.onDelete()
        viewModel.onPasswordChange("not the password")

        viewModel.onConfirmDelete()

        assertThat(accounts.deletes).containsExactly("not the password")
        assertThat(state()).isEqualTo(
            AccountActionsState(dialog = AccountDialog.DELETE, error = DeleteError.WrongPassword),
        )
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
        assertThat(messages).isEmpty()
    }

    @Test
    fun `each other answer has its line in the dialog`() = runTest {
        viewModel.onDelete()
        viewModel.onPasswordChange("correct horse battery")
        val lines = mapOf(
            AccountResult.TooManyTries(900) to DeleteError.TooManyTries(900),
            AccountResult.NoConnection to DeleteError.NoConnection,
            AccountResult.ServerTrouble to DeleteError.ServerTrouble,
        )
        for ((answer, line) in lines) {
            accounts.answer = answer
            viewModel.onConfirmDelete()
            assertThat(state().error).isEqualTo(line)
        }
    }

    @Test
    fun `a delete leaves a guest and says the account is gone`() = runTest {
        watch()
        viewModel.onDelete()
        viewModel.onPasswordChange("correct horse battery")

        viewModel.onConfirmDelete()

        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(state().dialog).isNull()
        assertThat(viewModel.password).isEmpty()
        assertThat(messages).containsExactly(AccountMessage.DELETED)
    }

    @Test
    fun `a refresh token that stopped working signs the phone out with its own message`() = runTest {
        watch()
        accounts.answer = AccountResult.SignedOut
        viewModel.onDelete()
        viewModel.onPasswordChange("correct horse battery")

        viewModel.onConfirmDelete()

        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(state().dialog).isNull()
        assertThat(messages).containsExactly(AccountMessage.SIGNED_OUT_BY_HEADQUARTERS)
    }

    @Test
    fun `while it waits, the dialog can't be closed and a second tap sends nothing`() = runTest {
        val hold = CompletableDeferred<Unit>()
        accounts.hold = hold
        viewModel.onDelete()
        viewModel.onPasswordChange("correct horse battery")

        viewModel.onConfirmDelete()
        viewModel.onConfirmDelete()
        viewModel.onDismiss()

        assertThat(state().busy).isTrue()
        assertThat(state().dialog).isEqualTo(AccountDialog.DELETE)
        assertThat(accounts.deletes).hasSize(1)
        hold.complete(Unit)
        assertThat(state().busy).isFalse()
    }

    @Test
    fun `process death keeps the open dialog, never the password`() = runTest {
        viewModel.onDelete()
        viewModel.onPasswordChange("correct horse battery")

        assertThat(savedState.keys().map { savedState.get<Any>(it) }).doesNotContain("correct horse battery")
        val again = AccountActionsViewModel(accounts, savedState)
        assertThat(again.uiState.value.dialog).isEqualTo(AccountDialog.DELETE)
        assertThat(again.password).isEmpty()
    }

    @Test
    fun `sign out sends what waits first, and says how many couldn't go`() = runTest {
        watch()
        accounts.leftAfterSending = 3
        viewModel.onSignOut()

        viewModel.onConfirmSignOut()

        assertThat(accounts.sends).isEqualTo(1)
        assertThat(state()).isEqualTo(AccountActionsState(dialog = AccountDialog.NOT_SENT, notSent = 3))
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
        viewModel.onConfirmSignOutAnyway()
        assertThat(accounts.signedInAs.first()).isNull()
        assertThat(messages).containsExactly(AccountMessage.SIGNED_OUT)
    }

    @Test
    fun `Not yet on the count keeps the account, and the count survives process death`() = runTest {
        accounts.leftAfterSending = 1
        viewModel.onSignOut()
        viewModel.onConfirmSignOut()

        val after = AccountActionsViewModel(accounts, savedState)

        assertThat(after.uiState.value).isEqualTo(AccountActionsState(dialog = AccountDialog.NOT_SENT, notSent = 1))
        after.onDismiss()
        assertThat(after.uiState.value.dialog).isNull()
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
    }

    @Test
    fun `a sync that throws counts what waits as it stands`() = runTest {
        accounts.sendingThrows = true
        accounts.waiting.value = 2
        viewModel.onSignOut()

        viewModel.onConfirmSignOut()

        assertThat(state()).isEqualTo(AccountActionsState(dialog = AccountDialog.NOT_SENT, notSent = 2))
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
    }
}
