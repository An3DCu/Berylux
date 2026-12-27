package com.anadcurukovic.berylux.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

internal const val APP = "com.anadcurukovic.berylux"
private const val WAIT_MS = 10_000L

private fun MacrobenchmarkScope.waitFor(text: String) =
    checkNotNull(device.wait(Until.findObject(By.text(text)), WAIT_MS)) { "\"$text\" never showed" }

private fun MacrobenchmarkScope.tap(text: String) {
    waitFor(text).click()
    device.waitForIdle()
}

/** Opens the app and waits for Today, or for the welcome screen when nobody has signed on yet. */
internal fun MacrobenchmarkScope.open() {
    pressHome()
    startActivityAndWait()
    device.wait(Until.hasObject(By.text(FIRST_SCREENS)), WAIT_MS)
}

/** Fills in the welcome screen, when that's what the app opened on. */
internal fun MacrobenchmarkScope.signOnIfNew() {
    val name = device.findObject(By.clazz("android.widget.EditText")) ?: return
    name.text = "Marlowe"
    tap(SIGN_ON)
    waitFor(TODAY)
}

/** The core loop: take a case, close it, and look at every tab. */
internal fun MacrobenchmarkScope.playOneCase() {
    device.findObject(By.text("Take the case"))?.click()
    device.waitForIdle()
    tap("Cases")
    device.findObject(By.text("Close"))?.let {
        it.click()
        tap("Case closed")
    }
    tap("Catalog")
    waitFor("Archive")
    tap("Progress")
    device.findObject(By.scrollable(true))?.fling(Direction.DOWN)
    device.waitForIdle()
    tap("Today")
}

private const val SIGN_ON = "Open the first file"
private const val TODAY = "Today"
private val FIRST_SCREENS = Pattern.compile("$TODAY|$SIGN_ON")
