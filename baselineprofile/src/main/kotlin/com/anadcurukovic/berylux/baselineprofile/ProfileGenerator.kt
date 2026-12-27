package com.anadcurukovic.berylux.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records the code the app runs first. `./gradlew :app:generateBaselineProfile` runs it. */
@RunWith(AndroidJUnit4::class)
class ProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    /** What a start runs. R8 also puts this code together, where it loads faster. */
    @Test
    fun start() = rule.collect(packageName = APP, includeInStartupProfile = true) { open() }

    /** What a player's first minutes run. */
    @Test
    fun firstCase() = rule.collect(packageName = APP) {
        open()
        signOnIfNew()
        playOneCase()
    }
}
