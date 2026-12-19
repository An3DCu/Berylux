package com.anadcurukovic.berylux.ui

import android.os.Looper
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.anadcurukovic.berylux.MainActivity
import com.anadcurukovic.berylux.R
import com.anadcurukovic.berylux.core.testing.FakeTimeSource
import com.google.common.truth.Truth.assertThat
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlin.math.abs

/**
 * The whole app on Robolectric: Hilt, Room, DataStore and every screen, as a player would use it.
 * Each test starts with a fresh install, at 9 PM on the clock from TestTimeModule.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
// A normal phone screen; Robolectric's default is 320 by 470 dp.
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class BeryluxAppTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var clock: FakeTimeSource

    @Before
    fun inject() = hilt.inject()

    /** Moves the clock, then lets a minute pass so the app's day check runs. */
    private fun clockTo(instant: String) {
        clock.instant = Instant.parse(instant)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))
        compose.waitForIdle()
    }

    // Room answers on its own threads. Wait for text instead of assuming it's there.
    private fun waitForText(text: String) =
        compose.waitUntilAtLeastOneExists(hasText(text, substring = true), timeoutMillis = 5_000)

    private fun assertOn(title: String) =
        compose.waitUntilAtLeastOneExists(hasText(title) and isHeading(), timeoutMillis = 5_000)

    /** The welcome screen's title is the wordmark, a heading TalkBack reads as "Welcome to Berylux". */
    private fun assertOnWelcome() =
        compose.waitUntilAtLeastOneExists(hasContentDescription("Welcome to Berylux") and isHeading(), 5_000)

    /** Waits for the text first: right after a tab change, the next screen may still be loading. */
    private fun tap(text: String) {
        compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 5_000)
        compose.onNodeWithText(text).performClick()
    }

    private fun pressBack() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** The catalog is a lazy list: cards below the screen only exist once scrolled to. */
    private fun openCategory(name: String) {
        assertOn("Archive")
        compose.waitUntilAtLeastOneExists(hasText("Body"), timeoutMillis = 5_000)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
        tap(name)
        assertOn(name)
    }

    /** Takes the first case Today still offers. [taken] is how many the day has after it. */
    private fun takeFirstCase(taken: Int) {
        waitForText("Take the case")
        compose.onAllNodesWithText("Take the case").onFirst().performScrollTo().performClick()
        waitForText("ON THE DESK: $taken OF 5")
    }

    private fun closeFirstOpenCase() {
        compose.waitUntilAtLeastOneExists(hasText("Close"), timeoutMillis = 5_000)
        compose.onAllNodesWithText("Close").onFirst().performClick()
        tap("Case closed")
        waitForText("LUX EARNED")
    }

    private fun startAs(name: String) {
        assertOnWelcome()
        compose.onNode(hasSetTextAction()).performTextInput(name)
        tap("Open the first file")
        assertOn("Daily case")
    }

    @Test
    fun firstLaunchAsksForANameThenOpensToday() {
        startAs("Sam")
        waitForText("Sam")
        waitForText("ON THE DESK: 0 OF 5")
    }

    @Test
    fun startingWithoutANameSaysWhy() {
        assertOnWelcome()
        tap("Open the first file")
        waitForText("Every detective needs a name.")
    }

    @Test
    fun takingACaseUsesASlot() {
        startAs("Sam")
        compose.onAllNodesWithText("Take the case").onFirst().performScrollTo().performClick()
        waitForText("On your desk:")
        waitForText("ON THE DESK: 1 OF 5")
    }

    @Test
    fun aCaseTakenOnTodayIsClosedFromCasesAfterAYes() {
        startAs("Sam")
        compose.onAllNodesWithText("Take the case").onFirst().performScrollTo().performClick()
        waitForText("On your desk:")
        tap("Cases")
        waitForText("Today · 1 of 5 cases")
        tap("Close")
        tap("Case closed")
        waitForText("Case closed:")
        waitForText("LUX EARNED")
    }

    @Test
    fun droppingACaseAsksFirstAndCostsFiveLux() {
        startAs("Sam")
        compose.onAllNodesWithText("Take the case").onFirst().performScrollTo().performClick()
        waitForText("On your desk:")
        tap("Cases")
        waitForText("Today · 1 of 5 cases")
        tap("Drop")
        waitForText("Dropping it costs 5 Lux and frees a spot on the desk.")
        compose.onAllNodesWithText("Drop").onLast().performClick()
        waitForText("Dropped:")
        waitForText("Today · 0 of 5 cases")
    }

    @Test
    fun aChallengeYouWriteCanBeTakenThenDeleted() {
        startAs("Sam")
        tap("Catalog")
        openCategory("My cases")
        waitForText("You haven't written any yet.")
        tap("Write a case")
        assertOn("Write a case")
        compose.onNode(hasSetTextAction() and hasText("Title")).performTextInput("Call grandma")
        tap("File it")

        assertOn("My cases")
        waitForText("Call grandma")
        tap("Take the case")
        waitForText("On your desk: Call grandma")

        tap("Edit")
        assertOn("Edit the case")
        tap("Delete")
        // The case is still open. No streak day can go with it.
        waitForText("Its case goes with it.")
        compose.onAllNodesWithText("may leave your streak", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("Delete").onLast().performClick()
        assertOn("My cases")
        waitForText("You haven't written any yet.")
    }

    @Test
    fun anEmptyCasesTabLeadsToToday() {
        startAs("Sam")
        tap("Cases")
        waitForText("The desk is clear.")
        tap("Open the docket")
        assertOn("Daily case")
    }

    @Test
    fun backWalksDownTheTabThenToTodayThenLeaves() {
        startAs("Sam")
        tap("Catalog")
        openCategory("My cases")
        tap("Write a case")
        assertOn("Write a case")

        pressBack()
        assertOn("My cases")
        pressBack()
        // The catalog kept its place near My cases, below its heading.
        waitForText("Big, rare jobs.")
        pressBack()
        assertOn("Daily case")
        pressBack()
        compose.activityRule.scenario.onActivity { check(it.isFinishing) { "Back on Today should leave the app" } }
    }

    @Test
    fun eachTabRemembersWhereYouWere() {
        startAs("Sam")
        tap("Catalog")
        openCategory("Body")
        tap("Cases")
        assertOn("Earlier days")
        tap("Catalog")
        assertOn("Body")
    }

    @Test
    fun profileOpensFromTheSigilAndSettingsFromProfile() {
        startAs("Sam")
        compose.onNode(hasContentDescription("Open your profile")).performClick()
        assertOn("Personnel file")
        tap("Settings")
        assertOn("Settings")
        waitForText("The day starts at")
        pressBack()
        assertOn("Personnel file")
        pressBack()
        assertOn("Daily case")
    }

    @Test
    fun theAccountCardOpensRegisterOnItsOwnTab() {
        startAs("Sam")
        compose.onNode(hasContentDescription("Open your profile")).performClick()
        assertOn("Personnel file")
        tap("Settings")
        waitForText("Playing as a guest. Everything stays on this phone.")
        tap("Register")
        assertOn("Credentials")
        // Register's tab is the open one, with its line and the confirm field.
        compose.waitUntilAtLeastOneExists(hasText("Register") and isSelected(), timeoutMillis = 5_000)
        waitForText("Your name, sigil and start hour go on the new file.")
        waitForText("CONFIRM PASSWORD")
        pressBack()
        assertOn("Settings")
    }

    @Test
    fun theArrowBesideAHeadingGoesBack() {
        startAs("Sam")
        compose.onNode(hasContentDescription("Open your profile")).performClick()
        assertOn("Personnel file")
        tap("Settings")
        assertOn("Settings")

        compose.onNode(hasContentDescription("Back")).performClick()

        assertOn("Personnel file")
    }

    @Test
    fun tappingTheOpenTabGoesToItsFirstScreen() {
        startAs("Sam")
        compose.onNode(hasContentDescription("Open your profile")).performClick()
        assertOn("Personnel file")
        tap("Settings")
        assertOn("Settings")

        // Another tab and back keeps the place.
        tap("Cases")
        tap("Today")
        assertOn("Settings")

        // The open tab again goes to its first screen.
        tap("Today")
        assertOn("Daily case")
    }

    @Test
    fun filingANewNameShowsItOnToday() {
        startAs("Sam")
        compose.onNode(hasContentDescription("Open your profile")).performClick()
        assertOn("Personnel file")
        waitForText("Sam")
        compose.onNode(hasSetTextAction()).performTextReplacement("Sam Spade")
        tap("File it")
        assertOn("Daily case")
        waitForText("Sam Spade")
    }

    @Test
    fun rivalsOpenFromProgress() {
        startAs("Sam")
        tap("Progress")
        tap("Rivals this week")
        assertOn("Rivals")
        waitForText("Ledger")
        waitForText("Your first week.")
    }

    @Test
    @Config(fontScale = 2f)
    fun atDoubleTextARivalsLuxSitsUnderItsHabit() {
        startAs("Sam")
        tap("Progress")
        tap("Rivals this week")
        // The board's order comes from the profile's random seed. At this size Grindstone can be
        // below the fold, and the list only builds the rows on screen.
        assertOn("Rivals")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("GRINDER", substring = true))
        waitForText("GRINDER")
        val habit = compose.onNodeWithText("GRINDER", substring = true).fetchSemanticsNode().boundsInRoot
        val luxLefts = compose.onAllNodes(hasText(" LUX", substring = true)).fetchSemanticsNodes()
            .map { it.boundsInRoot.left }
        // Side by side, every Lux would sit to the right of the habits.
        assertThat(luxLefts.any { abs(it - habit.left) < 1f }).isTrue()
    }

    /** Progress is a lazy list: the file room's button may be below the screen. */
    private fun openFileRoom() {
        tap("Progress")
        assertOn("Your record")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("The file room"))
        tap("The file room")
        assertOn("The file room")
    }

    @Test
    fun theFileRoomOpensFromProgressAndReadsEachChartInOneLine() {
        startAs("Sam")
        openFileRoom()
        waitForText("Nothing closed yet. The record starts with the first case.")
        pressBack()

        tap("Today")
        takeFirstCase(taken = 1)
        tap("Cases")
        closeFirstOpenCase()
        openFileRoom()
        // Sunday 8 November: the calendar runs from Monday 5 October, 27 days of October and 8 of November.
        compose.waitUntilAtLeastOneExists(
            hasContentDescription("Streak calendar: 1 of the last 35 days closed."),
            timeoutMillis = 5_000,
        )
        // One case closed this week: this week, the twelve weeks and the best week are its Lux.
        val lux = compose.onNode(hasContentDescription("Lux by week:", substring = true)).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
        assertThat(lux).matches("""Lux by week: (\d+) this week, \1 over 12 weeks, best week \1\.""")
        val categoryRow = hasContentDescription(": 1 closed", substring = true)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(categoryRow)
        compose.onAllNodes(categoryRow).assertCountEquals(1)
        compose.onAllNodesWithText("Nothing closed yet", substring = true).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun onAWideScreenTheTabsMoveToARailAndScreensKeepAReadingWidth() {
        startAs("Sam")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val tab = compose.onNodeWithText("Progress").fetchSemanticsNode().boundsInRoot
        val heading = compose.onNode(hasText("Daily case") and isHeading()).fetchSemanticsNode().boundsInRoot
        with(compose.density) {
            // The tabs sit in a rail on the left, not in a bar along the bottom.
            assertThat(tab.right).isLessThan(120.dp.toPx())
            assertThat(tab.bottom).isLessThan(root.bottom - 120.dp.toPx())
            // The screen is 720dp wide in the middle of what the rail leaves: at least
            // (1280 - 120 - 720) / 2 = 220dp in from the rail.
            assertThat(heading.left).isGreaterThan(tab.right + 220.dp.toPx())
        }
    }

    @Test
    fun eachShortcutOpensItsPlace() {
        startAs("Sam")
        val context = compose.activity
        val parser = context.resources.getXml(R.xml.shortcuts)
        val actions = buildList {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "intent") {
                    add(parser.getAttributeValue("http://schemas.android.com/apk/res/android", "action"))
                }
            }
        }
        // Case files, Today's docket and Write a case, in the launcher's order.
        assertThat(actions.map { MainActivity.destinationOf(it) })
            .containsExactly(Destination.CASES, Destination.TODAY, Destination.WRITE_CASE).inOrder()

        val app = ViewModelProvider(compose.activity)[AppViewModel::class.java]
        app.open(Destination.CASES)
        assertOn("Case files")
        app.open(Destination.WRITE_CASE)
        assertOn("Write a case")
        app.open(Destination.TODAY)
        assertOn("Daily case")
    }

    @Test
    fun theNarratorLineIsReadOutOnceItAppears() {
        startAs("Sam")
        takeFirstCase(taken = 1)
        tap("Cases")
        closeFirstOpenCase()
        // Its own line, apart from the message bar, which TalkBack reads anyway.
        val narratorLine = hasText("“", substring = true) and
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.waitUntilAtLeastOneExists(narratorLine, timeoutMillis = 5_000)
    }

    @Test
    fun closingTheFirstCaseUnlocksAnAchievementAnywhere() {
        startAs("Sam")
        compose.onAllNodesWithText("Take the case").onFirst().performScrollTo().performClick()
        waitForText("On your desk:")
        tap("Cases")
        waitForText("Today · 1 of 5 cases")
        tap("Close")
        tap("Case closed")
        waitForText("On the record: First case closed")

        tap("Progress")
        assertOn("Your record")
        waitForText("Commendations · 1 of 17")
        waitForText("New")
    }

    @Test
    fun thePlaceSurvivesARecreate() {
        startAs("Sam")
        tap("Catalog")
        openCategory("Mind")
        compose.activityRule.scenario.recreate()
        assertOn("Mind")
    }

    @Test
    fun closingTheDailyCaseMovesLuxRankAndStreak() {
        startAs("Sam")
        waitForText("GOSHENITE · 0 LUX")
        tap("Progress")
        assertOn("Your record")
        waitForText("500 LUX TO HELIODOR")
        waitForText("0 DAYS")

        tap("Today")
        takeFirstCase(taken = 1)
        tap("Cases")
        closeFirstOpenCase()

        tap("Today")
        compose.waitUntilDoesNotExist(hasText("GOSHENITE · 0 LUX"), timeoutMillis = 5_000)
        tap("Progress")
        compose.waitUntilDoesNotExist(hasText("500 LUX TO HELIODOR", substring = true), timeoutMillis = 5_000)
        waitForText("1 DAY ·")
        waitForText("Today's on the record.")
    }

    @Test
    fun theDayEndsAt4AMOpenCasesGoColdAndTheStreakMoves() {
        startAs("Sam")
        takeFirstCase(taken = 1)
        takeFirstCase(taken = 2)
        tap("Cases")
        waitForText("Today · 2 of 5 cases")
        closeFirstOpenCase()

        // 3:59 AM in Sarajevo: still Sunday's game day.
        clockTo("2026-11-09T02:59:00Z")
        waitForText("Today · 2 of 5 cases")

        // 4:01 AM: Monday's game day. The open case went cold; the closed one stays closed.
        clockTo("2026-11-09T03:01:00Z")
        waitForText("The desk is clear.")
        waitForText("WENT COLD WHEN ITS DAY ENDED")
        tap("Progress")
        waitForText("1 DAY ·")
        waitForText("Close a case today to keep it going.")

        tap("Today")
        waitForText("ON THE DESK: 0 OF 5")
        takeFirstCase(taken = 1)
        tap("Cases")
        closeFirstOpenCase()
        tap("Progress")
        waitForText("2 DAYS ·")
    }
}
