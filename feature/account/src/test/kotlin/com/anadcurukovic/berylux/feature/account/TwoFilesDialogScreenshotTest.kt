package com.anadcurukovic.berylux.feature.account

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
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

/** "Two files, one detective" at 200% text, on the desk, and what TalkBack is given. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1100dp-xhdpi", fontScale = 2f)
class TwoFilesDialogScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(state: TwoFilesState) = compose.setContent {
        BeryluxTheme(daylight = false) { TwoFilesDialog(state, onKeepPhone = {}, onKeepAccount = {}, onBack = {}) }
    }

    @Test
    fun theChoiceAlone() {
        show(TwoFilesState())

        compose.onNode(isDialog()).captureRoboImage(SHOTS + "two_files_200.png", roborazziOptions = options)
        // Two buttons TalkBack reads by their words, both ready.
        compose.onNode(hasText("Keep this phone's") and hasClickAction()).assertIsEnabled()
        compose.onNode(hasText("Keep the account's") and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun aChoiceThatCouldNotGo() {
        show(TwoFilesState(error = FormError.NoConnection))

        compose.onNode(isDialog()).captureRoboImage(SHOTS + "two_files_error_200.png", roborazziOptions = options)
        // Read once as it appears.
        compose.onNode(
            hasText("Can't reach headquarters", substring = true) and
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        ).assertExists()
    }

    @Test
    fun whileTheChoiceIsSent() {
        show(TwoFilesState(busy = true))

        compose.onNode(hasText("Keep this phone's") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasText("Keep the account's") and hasClickAction()).assertIsNotEnabled()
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
