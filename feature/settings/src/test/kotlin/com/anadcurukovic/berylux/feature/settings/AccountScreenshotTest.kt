package com.anadcurukovic.berylux.feature.settings

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.anadcurukovic.berylux.core.designsystem.BeryluxTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sign-out's count dialog and the Account card's unfinished line, at 200% text on the desk. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1100dp-xhdpi", fontScale = 2f)
class AccountScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun notSent(count: Int) = compose.setContent {
        BeryluxTheme(daylight = false) {
            AccountDialogs(
                state = AccountActionsState(dialog = AccountDialog.NOT_SENT, notSent = count),
                password = "",
                onPasswordChange = {},
                onConfirmSignOut = {},
                onConfirmDelete = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun threeChangesNotSent() {
        notSent(3)

        compose.onNode(isDialog()).captureRoboImage("src/test/screenshots/not_sent_200.png", roborazziOptions = options)
        compose.onNode(hasText("3 changes not sent")).assertExists()
        compose.onNode(hasText("Sign out anyway") and hasClickAction()).assertIsEnabled()
        compose.onNode(hasText("Not yet") and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun oneChangeNotSent() {
        notSent(1)

        compose.onNode(hasText("1 change not sent")).assertExists()
        compose.onNode(hasText("It'll wait on this phone.", substring = true)).assertExists()
    }

    @Test
    fun aSignInThatDidNotFinish() {
        compose.setContent {
            BeryluxTheme(daylight = false) {
                AccountCard(AccountState(email = null, unfinished = true), AccountCardActions())
            }
        }

        compose.onRoot().captureRoboImage("src/test/screenshots/card_unfinished_200.png", roborazziOptions = options)
        compose.onNode(hasText("Signing in didn't finish. Your file stays here. Sign in again.")).assertExists()
    }

    @Test
    fun deletingAGoogleAccount() {
        compose.setContent {
            BeryluxTheme(daylight = false) {
                AccountDialogs(
                    state = AccountActionsState(dialog = AccountDialog.DELETE, error = DeleteError.GoogleOther),
                    password = "",
                    onPasswordChange = {},
                    onConfirmSignOut = {},
                    onConfirmDelete = {},
                    onDismiss = {},
                    google = true,
                )
            }
        }

        val shot = "src/test/screenshots/delete_google_200.png"
        compose.onNode(isDialog()).captureRoboImage(shot, roborazziOptions = options)
        compose.onNode(hasText("Google asks you to confirm it's you.")).assertExists()
        compose.onNode(hasText("PASSWORD")).assertDoesNotExist()
        compose.onNode(
            hasText("That's another Google account. Pick the one you signed in with.") and
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        ).assertExists()
    }

    private companion object {
        // Recorded on Windows, checked on Linux in CI: up to 1% of the pixels may differ.
        @OptIn(ExperimentalRoborazziApi::class)
        val options = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
        )
    }
}
