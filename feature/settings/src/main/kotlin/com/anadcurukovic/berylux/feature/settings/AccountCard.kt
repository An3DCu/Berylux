package com.anadcurukovic.berylux.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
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
 * own tab, and its line says when a sign-in the app closed was ended. A signed-in phone shows its
 * email above Sign out and Delete account, and how many of its changes wait to be sent, only when
 * some do.
 */
@Composable
internal fun AccountCard(card: AccountState, actions: AccountCardActions) {
    val colors = Berylux.colors
    CaseCard {
        Text(stringResource(R.string.settings_account_title), style = BeryluxType.Title)
        val email = card.email
        if (email == null) {
            val guestLine = if (card.unfinished) {
                R.string.settings_account_unfinished
            } else {
                R.string.settings_account_guest
            }
            Text(stringResource(guestLine), style = BeryluxType.Text, color = colors.inkFaded)
            CardButtons {
                StampButton(stringResource(R.string.settings_account_sign_in), onClick = actions.onSignIn)
                StampOutlineButton(stringResource(R.string.settings_account_register), onClick = actions.onRegister)
            }
        } else {
            Text(
                text = stringResource(R.string.settings_account_signed_in_as, email).hud(),
                style = BeryluxType.Label,
                color = colors.stamp,
            )
            Text(stringResource(R.string.settings_account_kept), style = BeryluxType.Text, color = colors.inkFaded)
            if (card.waiting > 0) {
                Text(
                    text = pluralStringResource(R.plurals.settings_account_waiting, card.waiting, card.waiting),
                    style = BeryluxType.Number,
                    color = colors.inkFaded,
                )
            }
            CardButtons {
                StampOutlineButton(stringResource(R.string.settings_account_sign_out), onClick = actions.onSignOut)
                StampOutlineButton(stringResource(R.string.settings_account_delete), onClick = actions.onDelete)
            }
        }
    }
}

/** What the Account card's buttons do. */
data class AccountCardActions(
    val onSignIn: () -> Unit = {},
    val onRegister: () -> Unit = {},
    val onSignOut: () -> Unit = {},
    val onDelete: () -> Unit = {},
)

/** The card's buttons at the left, like the other buttons in Settings. */
@Composable
private fun CardButtons(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}
