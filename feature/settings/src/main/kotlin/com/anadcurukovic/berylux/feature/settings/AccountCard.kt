package com.anadcurukovic.berylux.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.designsystem.component.CaseCard
import com.anadcurukovic.berylux.core.designsystem.component.StampButton
import com.anadcurukovic.berylux.core.designsystem.component.StampOutlineButton
import com.anadcurukovic.berylux.core.designsystem.hud

/**
 * The Account card, at the top of Settings. A guest gets Sign in and Register, each opening its
 * own tab. A signed-in phone shows the email it signed in with.
 */
@Composable
internal fun AccountCard(card: AccountState, onSignIn: () -> Unit, onRegister: () -> Unit) {
    val colors = Berylux.colors
    CaseCard {
        Text(stringResource(R.string.settings_account_title), style = BeryluxType.Title)
        val email = card.email
        if (email == null) {
            Text(stringResource(R.string.settings_account_guest), style = BeryluxType.Text, color = colors.inkFaded)
            // At the left, like the other buttons in Settings.
            FlowRow(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StampButton(stringResource(R.string.settings_account_sign_in), onClick = onSignIn)
                StampOutlineButton(stringResource(R.string.settings_account_register), onClick = onRegister)
            }
        } else {
            Text(
                text = stringResource(R.string.settings_account_signed_in_as, email).hud(),
                style = BeryluxType.Label,
                color = colors.stamp,
            )
            Text(stringResource(R.string.settings_account_kept), style = BeryluxType.Text, color = colors.inkFaded)
        }
    }
}
