package com.anadcurukovic.berylux.core.google

import com.anadcurukovic.berylux.core.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OpenSheetTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `a screen made again listens to the sheet that's open, and the next ask opens a new one`() =
        runTest(UnconfinedTestDispatcher()) {
            val open = OpenSheet()
            val taps = List(2) { CompletableDeferred<GoogleAnswer>() }
            var opened = 0
            val ask: suspend () -> GoogleAnswer = { taps[opened++].await() }

            // The phone is turned: the first screen's wait is cancelled, and the second one waits.
            launch { open.answer(ask) }.cancel()
            val second = async { open.answer(ask) }
            assertThat(opened).isEqualTo(1)
            taps[0].complete(GoogleAnswer.Closed)
            assertThat(second.await()).isEqualTo(GoogleAnswer.Closed)

            val next = async { open.answer(ask) }
            assertThat(opened).isEqualTo(2)
            taps[1].complete(GoogleAnswer.Failed)
            assertThat(next.await()).isEqualTo(GoogleAnswer.Failed)
        }
}
