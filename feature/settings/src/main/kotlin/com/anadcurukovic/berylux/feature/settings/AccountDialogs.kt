package com.anadcurukovic.berylux.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.designsystem.component.StampButton
import com.anadcurukovic.berylux.core.designsystem.hud
import com.anadcurukovic.berylux.core.google.googleFailedLine
import com.anadcurukovic.berylux.core.google.googleOtherLine
import com.anadcurukovic.berylux.core.ui.PasswordEye
import com.anadcurukovic.berylux.core.ui.noConnectionLine
import com.anadcurukovic.berylux.core.ui.serverTroubleLine
import com.anadcurukovic.berylux.core.ui.tooManyTriesLine

/** The open account dialog, if any: sign out, or delete with the password. A [google] account has none. */
@Composable
internal fun AccountDialogs(
    state: AccountActionsState,
    password: String,
    onPasswordChange: (String) -> Unit,
    onConfirmSignOut: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmSignOutAnyway: () -> Unit = {},
    google: Boolean = false,
) {
    when (state.dialog) {
        AccountDialog.SIGN_OUT -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.settings_sign_out_title), style = BeryluxType.Title) },
            shape = DialogShape,
            text = { Text(stringResource(R.string.settings_sign_out_text)) },
            confirmButton = {
                TextButton(onClick = onConfirmSignOut, enabled = !state.busy) {
                    Text(stringResource(R.string.settings_account_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !state.busy) {
                    Text(stringResource(R.string.settings_sign_out_dismiss))
                }
            },
        )
        // Built as the sign-out dialog above: the count leads, and the changes wait on this phone.
        AccountDialog.NOT_SENT -> AlertDialog(
            onDismissRequest = onDismiss,
            title = {
                Text(
                    pluralStringResource(R.plurals.settings_not_sent_title, state.notSent, state.notSent),
                    style = BeryluxType.Title,
                )
            },
            shape = DialogShape,
            text = { Text(pluralStringResource(R.plurals.settings_not_sent_text, state.notSent)) },
            confirmButton = {
                TextButton(onClick = onConfirmSignOutAnyway, enabled = !state.busy) {
                    Text(stringResource(R.string.settings_sign_out_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !state.busy) {
                    Text(stringResource(R.string.settings_sign_out_dismiss))
                }
            },
        )
        AccountDialog.DELETE -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.settings_delete_title), style = BeryluxType.Title) },
            shape = DialogShape,
            text = {
                if (google) DeleteGoogleText(state) else DeleteText(state, password, onPasswordChange, onConfirmDelete)
            },
            // The red button: a filled stamp, the only one in the dialog.
            confirmButton = {
                StampButton(
                    text = stringResource(R.string.settings_account_delete),
                    onClick = onConfirmDelete,
                    busy = state.busy,
                )
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !state.busy) {
                    Text(stringResource(R.string.settings_delete_dismiss))
                }
            },
        )
        null -> Unit
    }
}

@Composable
private fun DeleteText(
    state: AccountActionsState,
    password: String,
    onPasswordChange: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    val problem = state.error?.let { deleteLine(it) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_delete_text))
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text(stringResource(R.string.settings_delete_password).hud(), style = BeryluxType.Label) },
            singleLine = true,
            enabled = !state.busy,
            isError = problem != null,
            supportingText = problem?.let {
                {
                    Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            },
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                PasswordEye(shown, onToggle = { shown = !shown }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onConfirm() }),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentType = ContentType.Password },
        )
    }
}

/** Google's line stands where the password field would. */
@Composable
private fun DeleteGoogleText(state: AccountActionsState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings_delete_text))
        Text(stringResource(R.string.settings_delete_google))
        state.error?.let { error ->
            Text(
                text = deleteLine(error),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun deleteLine(error: DeleteError): String = when (error) {
    DeleteError.PasswordMissing -> stringResource(R.string.settings_delete_password_missing)
    DeleteError.WrongPassword -> stringResource(R.string.settings_delete_wrong)
    DeleteError.GoogleFailed -> googleFailedLine()
    DeleteError.GoogleOther -> googleOtherLine()
    is DeleteError.TooManyTries -> tooManyTriesLine(error.waitSeconds)
    DeleteError.NoConnection -> noConnectionLine()
    DeleteError.ServerTrouble -> serverTroubleLine()
}

// As previewed: the typewriter title on rounded corners, unlike the app's other dialogs.
private val DialogShape = RoundedCornerShape(20.dp)
