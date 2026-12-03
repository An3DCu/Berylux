package com.anadcurukovic.berylux.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.anadcurukovic.berylux.R
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxType
import com.anadcurukovic.berylux.core.model.SignedInBy
import com.anadcurukovic.berylux.core.navigation.CasesRoute
import com.anadcurukovic.berylux.core.navigation.CatalogRoute
import com.anadcurukovic.berylux.core.navigation.CategoryRoute
import com.anadcurukovic.berylux.core.navigation.CredentialsRoute
import com.anadcurukovic.berylux.core.navigation.EditorRoute
import com.anadcurukovic.berylux.core.navigation.FileRoomRoute
import com.anadcurukovic.berylux.core.navigation.Navigator
import com.anadcurukovic.berylux.core.navigation.ProfileRoute
import com.anadcurukovic.berylux.core.navigation.RivalsRoute
import com.anadcurukovic.berylux.core.navigation.SettingsRoute
import com.anadcurukovic.berylux.core.navigation.TodayRoute
import com.anadcurukovic.berylux.core.navigation.rememberNavigationState
import com.anadcurukovic.berylux.core.navigation.tab
import com.anadcurukovic.berylux.core.ui.titleRes
import com.anadcurukovic.berylux.feature.account.credentialsEntries
import com.anadcurukovic.berylux.feature.catalog.catalogEntries
import com.anadcurukovic.berylux.feature.editor.editorEntries
import com.anadcurukovic.berylux.feature.profile.profileEntries
import com.anadcurukovic.berylux.feature.profile.welcome.WelcomeScreen
import com.anadcurukovic.berylux.feature.progress.progressEntries
import com.anadcurukovic.berylux.feature.rivals.rivalsEntries
import com.anadcurukovic.berylux.feature.settings.settingsEntries
import com.anadcurukovic.berylux.feature.today.todayEntries
import com.anadcurukovic.berylux.feature.tracker.casesEntries

/**
 * The whole app: the tabs and the screens. It's the only place that knows every feature;
 * the features only know the route keys and get callbacks for where they lead.
 */
@Composable
fun BeryluxApp(modifier: Modifier = Modifier, appViewModel: AppViewModel = hiltViewModel()) {
    val appState by appViewModel.state.collectAsStateWithLifecycle()
    when (appState) {
        // The first read of the database takes a moment; the window background shows meanwhile.
        AppState.Loading -> Unit
        AppState.NeedsProfile -> Box(
            modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.TopCenter,
        ) {
            WelcomeScreen(modifier = Modifier.widthIn(max = READING_WIDTH_DP.dp))
        }
        AppState.Ready -> BeryluxTabs(appViewModel, modifier = modifier)
    }
}

/** The tabs and the screens behind them. */
@Composable
private fun BeryluxTabs(appViewModel: AppViewModel, modifier: Modifier = Modifier) {
    val hasNewAchievements by appViewModel.hasNewAchievements.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(appViewModel, resources) {
        appViewModel.unlockFlow.collect { achievement ->
            snackbar.showSnackbar(resources.getString(R.string.unlocked, resources.getString(achievement.titleRes())))
        }
    }

    val tabs = TopLevelTab.entries
    val state = rememberNavigationState(startRoute = TodayRoute, topLevelRoutes = tabs.map { it.route })
    val navigator = remember(state) { Navigator(state) }

    LaunchedEffect(appViewModel, navigator) {
        appViewModel.openFlow.collect { destination ->
            when (destination) {
                Destination.TODAY -> navigator.openAtRoot(TodayRoute)
                Destination.CASES -> navigator.openAtRoot(CasesRoute)
                Destination.WRITE_CASE -> {
                    // The editor opens over Catalog, where a new case is written from.
                    navigator.openAtRoot(CatalogRoute)
                    navigator.navigate(EditorRoute())
                }
            }
        }
    }
    // A case to ask "Close it?" for, from the widget, until Cases has asked.
    var closeRequest by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(appViewModel, navigator) {
        appViewModel.closeCaseFlow.collect { caseId ->
            closeRequest = caseId
            navigator.openAtRoot(CasesRoute)
        }
    }

    // How the phone just signed in, until Settings has said so.
    var signedInBy by rememberSaveable { mutableStateOf<SignedInBy?>(null) }

    val entryProvider = entryProvider {
        todayEntries(onOpenProfile = { navigator.navigate(ProfileRoute) })
        casesEntries(
            onOpenToday = { navigator.navigate(TodayRoute) },
            closeRequest = { closeRequest },
            onCloseRequestSeen = { closeRequest = null },
        )
        catalogEntries(
            onOpenCategory = { navigator.navigate(CategoryRoute(it)) },
            onNewChallenge = { navigator.navigate(EditorRoute()) },
            onEditChallenge = { navigator.navigate(EditorRoute(it)) },
            onBack = { navigator.goBack() },
        )
        editorEntries(onDone = { navigator.goBack() })
        progressEntries(
            onOpenRivals = { navigator.navigate(RivalsRoute) },
            onOpenFileRoom = { navigator.navigate(FileRoomRoute) },
            onBack = { navigator.goBack() },
        )
        rivalsEntries(onBack = { navigator.goBack() })
        profileEntries(onOpenSettings = { navigator.navigate(SettingsRoute) }, onDone = { navigator.goBack() })
        settingsEntries(
            onOpenCredentials = { register -> navigator.navigate(CredentialsRoute(register)) },
            signedInBy = { signedInBy },
            onSignedInSeen = { signedInBy = null },
            onBack = { navigator.goBack() },
        )
        credentialsEntries(
            onDone = { how ->
                signedInBy = how
                navigator.goBack()
            },
            onBack = { navigator.goBack() },
        )
    }

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteItems = {
            tabs.forEach { tab ->
                item(
                    selected = tab.route == state.topLevelRoute,
                    onClick = { navigator.selectTab(tab.route) },
                    icon = {
                        BadgedBox(badge = { if (tab == TopLevelTab.PROGRESS && hasNewAchievements) Badge() }) {
                            Icon(painterResource(tab.icon), contentDescription = null)
                        }
                    },
                    // Bebas, all capitals like the buttons: narrow enough to stay on one line at 200% text.
                    label = { Text(tab.label, style = TabLabel, maxLines = 1) },
                )
            }
        },
    ) {
        // Unlock messages drop in at the top of whatever screen is open; a screen's own
        // messages keep the bottom. Both can show at once.
        // On a wide screen the screens keep to a reading width in the middle; the desk fills the rest.
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val calm = Berylux.reducedMotion
            NavDisplay(
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = READING_WIDTH_DP.dp).fillMaxHeight(),
                entries = state.toDecoratedEntries(entryProvider),
                onBack = { navigator.goBack() },
                transitionSpec = { sceneTransition(back = false, calm) },
                popTransitionSpec = { sceneTransition(back = true, calm) },
                // The back gesture drives the same slide as the back button.
                predictivePopTransitionSpec = { sceneTransition(back = true, calm) },
            )
            // The screens draw edge to edge. Without this strip, a scrolled list shows through
            // the clock and the status icons.
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(MaterialTheme.colorScheme.background),
            )
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
            )
        }
    }
}

private const val TAB_LABEL_SP = 13
private const val READING_WIDTH_DP = 720
private val TabLabel = BeryluxType.Button.copy(fontSize = TAB_LABEL_SP.sp)
