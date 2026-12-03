package com.anadcurukovic.berylux.feature.account

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.anadcurukovic.berylux.core.model.SignedInBy
import com.anadcurukovic.berylux.core.navigation.CredentialsRoute

/** Sign in and register. [onDone] leaves once the phone is signed in, saying how. */
fun EntryProviderScope<NavKey>.credentialsEntries(onDone: (SignedInBy) -> Unit, onBack: () -> Unit) {
    entry<CredentialsRoute> { key ->
        CredentialsScreen(openOnRegister = key.register, onDone = onDone, onBack = onBack)
    }
}
