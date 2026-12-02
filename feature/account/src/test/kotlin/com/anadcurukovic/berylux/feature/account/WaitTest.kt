package com.anadcurukovic.berylux.feature.account

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WaitTest {
    @Test
    fun `a minute or less reads as a minute`() {
        assertThat(Wait.of(1).aMinute).isTrue()
        assertThat(Wait.of(60).aMinute).isTrue()
        // 61 seconds round up to 2 minutes.
        assertThat(Wait.of(61)).isEqualTo(Wait(hours = 0, minutes = 2))
        assertThat(Wait.of(61).aMinute).isFalse()
    }

    @Test
    fun `minutes round up and never promise the desk early`() {
        assertThat(Wait.of(900)).isEqualTo(Wait(hours = 0, minutes = 15))
        // Log in's hour window at its fourth minute: 3,600 - 240 = 3,360 seconds, 56 minutes.
        assertThat(Wait.of(3_360)).isEqualTo(Wait(hours = 0, minutes = 56))
        assertThat(Wait.of(3_599)).isEqualTo(Wait(hours = 1, minutes = 0))
    }

    @Test
    fun `from an hour on it's hours and minutes`() {
        assertThat(Wait.of(3_600)).isEqualTo(Wait(hours = 1, minutes = 0))
        assertThat(Wait.of(3_601)).isEqualTo(Wait(hours = 1, minutes = 1))
        assertThat(Wait.of(3_900)).isEqualTo(Wait(hours = 1, minutes = 5))
        // Register's day window after its tenth try: 86,400 - 10,800 = 75,600 seconds.
        assertThat(Wait.of(75_600)).isEqualTo(Wait(hours = 21, minutes = 0))
    }
}
