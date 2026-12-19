package com.anadcurukovic.berylux.feature.rivals

import androidx.compose.material3.Scaffold
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import com.anadcurukovic.berylux.core.designsystem.BeryluxTheme
import com.anadcurukovic.berylux.core.domain.BoardRow
import com.anadcurukovic.berylux.core.domain.RivalBoard
import com.anadcurukovic.berylux.core.model.Detective
import com.anadcurukovic.berylux.core.model.OnlineBoard
import com.anadcurukovic.berylux.core.model.Rival
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Rivals for a signed-in player at 200% text: the two tabs, the switch, the board, and what TalkBack is given. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h1600dp-xhdpi", fontScale = 2f)
class RivalsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val week = LocalDate.of(2026, 12, 14)
    private val bots = RivalBoard(
        weekStart = week,
        rows = listOf(BoardRow(Rival.GRINDSTONE, 412), BoardRow(null, 355), BoardRow(Rival.SNOOZE, 60)),
        lastWeekPlace = 3,
    )

    // Past the rows shown: your row comes again under the list.
    private val online = OnlineBoard(
        weekStart = week,
        rows = listOf(Detective(1, "Marlowe", 7, 412, false), Detective(2, "Spade", 21, 60, false)),
        yours = Detective(73, "Sam", 9, 25, true),
    )

    private fun show(state: RivalsUiState.Content) = compose.setContent {
        BeryluxTheme(daylight = false) { Scaffold { padding -> RivalsContent(state, contentPadding = padding) } }
    }

    @Test
    fun theDetectivesWithYourRowBelow() {
        show(
            RivalsUiState.Content(
                board = bots,
                tab = RivalsTab.DETECTIVES,
                detectives = Detectives(onBoard = false, board = DetectivesBoard.Shown(online)),
            ),
        )

        compose.onNode(isRoot()).captureRoboImage(SHOTS + "detectives_200.png", roborazziOptions = options)
        // Two tabs TalkBack reads as tabs, the open one selected.
        compose.onNode(hasText("Detectives") and role(Role.Tab) and isSelected()).assertExists()
        compose.onNode(hasText("Bots") and role(Role.Tab)).assertExists()
        // One switch, read with its label, off.
        compose.onNode(hasText("ON THE BOARD") and role(Role.Switch) and isOff()).assertExists()
        // Each row is read as one: place, name and Lux.
        compose.onNode(hasText("73") and hasText("You") and hasText("25 LUX")).assertExists()
    }

    @Test
    fun theBotsBesideTheDetectives() {
        show(
            RivalsUiState.Content(
                board = bots,
                tab = RivalsTab.BOTS,
                detectives = Detectives(onBoard = true, board = DetectivesBoard.Loading),
            ),
        )

        compose.onNode(isRoot()).captureRoboImage(SHOTS + "bots_tab_200.png", roborazziOptions = options)
        compose.onNode(hasText("Bots") and role(Role.Tab) and isSelected()).assertExists()
    }

    @Test
    fun offlineTheLineIsReadOnceAsItAppears() {
        show(
            RivalsUiState.Content(
                board = bots,
                tab = RivalsTab.DETECTIVES,
                detectives = Detectives(onBoard = true, board = DetectivesBoard.NoConnection),
            ),
        )

        compose.onNode(
            hasText("Can't reach headquarters. Check the connection.") and
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        ).assertExists()
    }

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private companion object {
        const val SHOTS = "src/test/screenshots/"

        // Recorded on Windows, checked on Linux in CI: up to 1% of the pixels may differ.
        @OptIn(ExperimentalRoborazziApi::class)
        val options = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
        )
    }
}
