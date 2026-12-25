package com.anadcurukovic.berylux.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.designsystem.component.StampOutlineButton
import com.anadcurukovic.berylux.core.google.googleFailedLine
import com.anadcurukovic.berylux.core.google.googleOtherLine
import com.anadcurukovic.berylux.core.ui.noConnectionLine
import com.anadcurukovic.berylux.core.ui.serverTroubleLine
import com.anadcurukovic.berylux.core.ui.tooManyTriesLine

/**
 * "Two files, one detective": the phone and the account each have a file, and one is kept. The
 * choice alone, as previewed, in the account dialogs' style: two equal outlined stamps, since
 * neither is the default. They wrap for large text. Back signs out again. A tap outside does
 * nothing: the choice can't be lost by a stray touch.
 */
@Composable
fun TwoFilesDialog(
    state: TwoFilesState,
    onKeepPhone: () -> Unit,
    onKeepAccount: () -> Unit,
    onBack: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onBack,
        properties = DialogProperties(dismissOnClickOutside = false),
        shape = DialogShape,
        title = { Text(stringResource(R.string.credentials_two_files_title), style = BeryluxType.Title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.credentials_two_files_text))
                state.error?.let { error ->
                    Text(
                        text = choiceLine(error),
                        color = Berylux.colors.accent,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StampOutlineButton(
                    text = stringResource(R.string.credentials_keep_phone),
                    onClick = onKeepPhone,
                    enabled = !state.busy,
                    onDesk = true,
                )
                StampOutlineButton(
                    text = stringResource(R.string.credentials_keep_account),
                    onClick = onKeepAccount,
                    enabled = !state.busy,
                    onDesk = true,
                )
            }
        },
    )
}

@Composable
private fun choiceLine(error: FormError): String = when (error) {
    is FormError.TooManyTries -> tooManyTriesLine(error.waitSeconds)
    FormError.NoConnection -> noConnectionLine()
    FormError.GoogleFailed -> googleFailedLine()
    FormError.GoogleOther -> googleOtherLine()
    else -> serverTroubleLine()
}

// The account dialogs' shape: the typewriter title on rounded corners.
private val DialogShape = RoundedCornerShape(20.dp)
