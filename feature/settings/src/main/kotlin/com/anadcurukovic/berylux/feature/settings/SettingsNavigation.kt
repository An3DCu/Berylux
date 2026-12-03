package com.anadcurukovic.berylux.feature.settings

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.anadcurukovic.berylux.core.model.SignedInBy
import com.anadcurukovic.berylux.core.navigation.SettingsRoute

/**
 * Settings: the account, the hour the day starts, the theme, and the grain and scanlines.
 * [onOpenCredentials] opens sign in, or register when it's true. [signedInBy] is how the phone
 * just signed in, until [onSignedInSeen] says the message showed.
 */
fun EntryProviderScope<NavKey>.settingsEntries(
    onOpenCredentials: (register: Boolean) -> Unit,
    signedInBy: () -> SignedInBy?,
    onSignedInSeen: () -> Unit,
    onBack: () -> Unit,
) {
    entry<SettingsRoute> {
        SettingsScreen(
            onSignIn = { onOpenCredentials(false) },
            onRegister = { onOpenCredentials(true) },
            signedInBy = signedInBy,
            onSignedInSeen = onSignedInSeen,
            onBack = onBack,
        )
    }
}
