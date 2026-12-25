package com.anadcurukovic.berylux.feature.account

import androidx.compose.material3.Scaffold
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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

/** Google's button under the form, at normal and at 200% text, and what TalkBack is given. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h640dp-xhdpi")
class GoogleScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val button =
        hasText("Continue with Google") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun show(state: CredentialsUiState) = compose.setContent {
        BeryluxTheme(daylight = false) {
            Scaffold { padding ->
                CredentialsContent(state, CredentialsText(), CredentialsActions(), contentPadding = padding)
            }
        }
    }

    @Test
    fun underTheForm() {
        show(CredentialsUiState(CredentialsTab.SIGN_IN, offersGoogle = true))
        compose.onRoot().captureRoboImage(SHOTS + "google_button.png", roborazziOptions = options)
        compose.onNode(button and hasClickAction()).assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "w400dp-h1000dp-xhdpi", fontScale = 2f)
    fun atTwiceTheTextWithItsLine() {
        show(CredentialsUiState(CredentialsTab.SIGN_IN, offersGoogle = true, error = FormError.EmailHasPassword))
        compose.onRoot().captureRoboImage(SHOTS + "google_button_200.png", roborazziOptions = options)
        compose.onNode(hasText("This email signs in with a password.")).assertExists()
    }

    @Test
    fun itWaitsWithTheForm() {
        show(CredentialsUiState(CredentialsTab.REGISTER, offersGoogle = true, busy = true))
        compose.onNode(button).assertIsNotEnabled()
    }

    @Test
    fun aBuildWithoutGoogleHasNoButtonAndNoOr() {
        show(CredentialsUiState(CredentialsTab.SIGN_IN))
        compose.onNode(button).assertDoesNotExist()
        compose.onNode(hasText("or")).assertDoesNotExist()
    }

    private companion object {
        const val SHOTS = "src/test/screenshots/"

        // Recorded on Windows, checked on Linux in CI: up to 1% of the pixels may differ.
        @OptIn(ExperimentalRoborazziApi::class)
        val options = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
        )
    }
}
