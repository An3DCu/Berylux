package com.anadcurukovic.berylux.feature.rivals

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.anadcurukovic.berylux.core.navigation.RivalsRoute

/** Rivals: this week's board with the five bots, and for a signed-in player the online board beside it. */
fun EntryProviderScope<NavKey>.rivalsEntries(onBack: () -> Unit) {
    entry<RivalsRoute> {
        RivalsScreen(onBack = onBack)
    }
}
