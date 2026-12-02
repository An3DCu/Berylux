package com.anadcurukovic.berylux.feature.account

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxTheme
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.designsystem.component.CardActions
import com.anadcurukovic.berylux.core.designsystem.component.CaseCard
import com.anadcurukovic.berylux.core.designsystem.component.StampButton
import com.anadcurukovic.berylux.core.designsystem.component.StampOutlineButton
import com.anadcurukovic.berylux.core.designsystem.hud
import com.anadcurukovic.berylux.core.model.FieldProblem
import com.anadcurukovic.berylux.core.model.SignedInBy

/** The fields' text, from the ViewModel's Compose state. */
data class CredentialsText(val email: String = "", val password: String = "", val confirm: String = "")

/** What the screen can be told to do. */
data class CredentialsActions(
    val onTab: (CredentialsTab) -> Unit = {},
    val onEmailChange: (String) -> Unit = {},
    val onPasswordChange: (String) -> Unit = {},
    val onConfirmChange: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
)

/** Sign in and register, stateful. [onDone] leaves once the phone is signed in. */
@Composable
fun CredentialsScreen(
    openOnRegister: Boolean,
    onDone: (SignedInBy) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CredentialsViewModel = hiltViewModel<CredentialsViewModel, CredentialsViewModel.Factory>(
        creationCallback = { factory -> factory.create(openOnRegister) },
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.doneFlow.collect(onDone) }
    val context = LocalContext.current
    // Android 17's local network question, asked between a good form and the call.
    val askLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) viewModel.send() else viewModel.onLocalNetworkDenied()
    }
    val submit = {
        if (viewModel.checkForm()) {
            if (LocalNetwork.mustAsk(context)) askLocalNetwork.launch(LocalNetwork.PERMISSION) else viewModel.send()
        }
    }
    Scaffold(modifier = modifier) { padding ->
        CredentialsContent(
            state = state,
            text = CredentialsText(viewModel.email, viewModel.password, viewModel.confirm),
            actions = CredentialsActions(
                onTab = viewModel::onTab,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onConfirmChange = viewModel::onConfirmChange,
                onSubmit = submit,
                onOpenSettings = { context.startActivity(LocalNetwork.settings(context)) },
            ),
            contentPadding = padding,
        )
    }
}

/** Sign in and register, stateless: the heading, the folder tabs and the sheet under them. */
@Composable
fun CredentialsContent(
    state: CredentialsUiState,
    text: CredentialsText,
    actions: CredentialsActions,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val register = state.tab == CredentialsTab.REGISTER
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding)
            // The bars' padding is already in. The keyboard adds only what reaches past them.
            .consumeWindowInsets(contentPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.credentials_heading),
            style = BeryluxType.Heading,
            modifier = Modifier.semantics { heading() },
        )
        FolderTabs(
            selected = state.tab,
            labels = mapOf(
                CredentialsTab.SIGN_IN to stringResource(R.string.credentials_sign_in),
                CredentialsTab.REGISTER to stringResource(R.string.credentials_register),
            ),
            onSelect = actions.onTab,
            enabled = !state.busy,
            modifier = Modifier.padding(top = 8.dp),
        )
        CaseCard {
            if (register) {
                Text(
                    text = stringResource(R.string.credentials_register_note),
                    style = BeryluxType.Text,
                    color = Berylux.colors.inkFaded,
                )
            }
            EmailField(text.email, state, actions.onEmailChange)
            PasswordField(
                label = stringResource(R.string.credentials_password),
                value = text.password,
                problem = state.passwordProblem?.let { passwordProblemText(it) },
                onChange = actions.onPasswordChange,
                busy = state.busy,
                newPassword = register,
                last = !register,
                onDone = actions.onSubmit,
            )
            if (register) {
                PasswordField(
                    label = stringResource(R.string.credentials_confirm),
                    value = text.confirm,
                    problem = stringResource(R.string.credentials_mismatch).takeIf { state.confirmMismatch },
                    onChange = actions.onConfirmChange,
                    busy = state.busy,
                    newPassword = true,
                    last = true,
                    onDone = actions.onSubmit,
                )
            }
            state.error?.let { ErrorLine(it) }
            val submit = if (register) R.string.credentials_register else R.string.credentials_sign_in
            CardActions(modifier = Modifier.padding(top = 8.dp)) {
                if (state.error == FormError.LocalNetworkDenied) {
                    StampOutlineButton(
                        text = stringResource(R.string.credentials_open_settings),
                        onClick = actions.onOpenSettings,
                    )
                }
                StampButton(
                    text = stringResource(submit),
                    onClick = actions.onSubmit,
                    busy = state.busy,
                )
            }
        }
    }
}

@Composable
private fun EmailField(value: String, state: CredentialsUiState, onChange: (String) -> Unit) {
    val problem = when (state.emailProblem) {
        null -> null
        FieldProblem.MISSING, FieldProblem.EMPTY -> stringResource(R.string.credentials_email_missing)
        else -> stringResource(R.string.credentials_email_invalid)
    }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.credentials_email).hud(), style = BeryluxType.Label) },
        singleLine = true,
        enabled = !state.busy,
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        colors = paperFieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentType = ContentType.EmailAddress + ContentType.Username },
    )
}

/** A password, hidden behind dots until its eye is tapped. */
@Composable
private fun PasswordField(
    label: String,
    value: String,
    problem: String?,
    onChange: (String) -> Unit,
    busy: Boolean,
    newPassword: Boolean,
    last: Boolean,
    onDone: () -> Unit,
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label.hud(), style = BeryluxType.Label) },
        singleLine = true,
        enabled = !busy,
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(
                    painter = painterResource(if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye),
                    contentDescription = stringResource(
                        if (shown) R.string.credentials_hide_password else R.string.credentials_show_password,
                    ),
                    tint = Berylux.colors.inkFaded,
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = if (last) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = paperFieldColors(),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentType = if (newPassword) ContentType.NewPassword else ContentType.Password },
    )
}

@Composable
private fun passwordProblemText(problem: FieldProblem): String = stringResource(
    when (problem) {
        FieldProblem.MISSING, FieldProblem.EMPTY -> R.string.credentials_password_missing
        FieldProblem.TOO_LONG -> R.string.credentials_password_long
        else -> R.string.credentials_password_short
    },
)

/** The form's own line in the stamp's red. TalkBack reads it once as it appears. */
@Composable
private fun ErrorLine(error: FormError) {
    val line = when (error) {
        FormError.WrongCredentials -> stringResource(R.string.credentials_wrong)
        FormError.EmailUnavailable -> stringResource(R.string.credentials_unavailable)
        is FormError.TooManyTries -> stringResource(
            R.string.credentials_too_many,
            waitText(Wait.of(error.waitSeconds)),
        )
        FormError.NoConnection -> stringResource(R.string.credentials_no_connection)
        FormError.ServerTrouble -> stringResource(R.string.credentials_server_trouble)
        FormError.ProfileTurnedBack -> stringResource(R.string.credentials_profile_turned_back)
        FormError.LocalNetworkDenied -> stringResource(R.string.credentials_local_network_denied)
    }
    Text(
        text = line,
        style = BeryluxType.Text,
        color = Berylux.colors.stamp,
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun waitText(wait: Wait): String {
    val hours = pluralStringResource(R.plurals.credentials_wait_hours, wait.hours.toInt(), wait.hours)
    val minutes = pluralStringResource(R.plurals.credentials_wait_minutes, wait.minutes.toInt(), wait.minutes)
    return when {
        wait.aMinute -> stringResource(R.string.credentials_wait_a_minute)
        wait.hours == 0L -> minutes
        wait.minutes == 0L -> hours
        else -> stringResource(R.string.credentials_wait_hours_minutes, hours, minutes)
    }
}

/** Ink on the paper, and a problem in the stamp's red. Everything fades while the form waits. */
@Composable
private fun paperFieldColors(): TextFieldColors {
    val colors = Berylux.colors
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.ink,
        unfocusedTextColor = colors.ink,
        disabledTextColor = colors.inkFaded,
        focusedBorderColor = colors.stamp,
        unfocusedBorderColor = colors.inkFaded,
        disabledBorderColor = colors.inkFaded,
        focusedLabelColor = colors.stamp,
        unfocusedLabelColor = colors.inkFaded,
        disabledLabelColor = colors.inkFaded,
        cursorColor = colors.stamp,
        errorBorderColor = colors.stamp,
        errorLabelColor = colors.stamp,
        errorSupportingTextColor = colors.stamp,
        errorTextColor = colors.ink,
        errorCursorColor = colors.stamp,
        errorTrailingIconColor = colors.inkFaded,
    )
}

@Preview
@Composable
private fun RegisterPreview() {
    BeryluxTheme {
        CredentialsContent(
            state = CredentialsUiState(tab = CredentialsTab.REGISTER, confirmMismatch = true),
            text = CredentialsText(email = "anad@example.com", password = "a long secret", confirm = "a long secre"),
            actions = CredentialsActions(),
        )
    }
}
