package com.anadcurukovic.berylux.feature.account

/**
 * A wait from the API in hours and minutes, as the form says it once. Minutes round up: the line
 * never promises the desk earlier than the API opens it.
 */
internal data class Wait(val hours: Long, val minutes: Long) {
    /** A minute or less reads "a minute". */
    val aMinute: Boolean get() = hours == 0L && minutes <= 1L

    companion object {
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L

        fun of(seconds: Long): Wait {
            val minutes = ((seconds.coerceAtLeast(1) + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE)
            return Wait(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
        }
    }
}
