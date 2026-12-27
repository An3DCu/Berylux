package com.anadcurukovic.berylux.core.domain

import com.anadcurukovic.berylux.core.domain.repository.SettingsRepository
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinDuration
import java.time.Duration as JavaDuration

/** Which game day it is now, using the player's start hour. */
class GameClock @Inject constructor(
    private val time: TimeSource,
    private val settings: SettingsRepository,
) {
    suspend fun today(): LocalDate {
        val now = time.now()
        return GameDay.of(now, time.zone(), settings.settings.first().startHourAt(now))
    }

    /** When today ends, at the hour in force now; a new hour the player picked starts after it. */
    suspend fun endOfToday(): Instant {
        val now = time.now()
        return GameDay.endOf(now, time.zone(), settings.settings.first().startHourAt(now))
    }

    /**
     * The game day, and again each time it changes: at the start hour, including a new one the
     * player picked once its day comes. It looks at the clock when the day ends, and once every
     * [tick] in case the clock or the time zone was changed.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun days(tick: Duration = 1.minutes): Flow<LocalDate> =
        settings.settings
            .distinctUntilChanged()
            .flatMapLatest { userSettings ->
                flow {
                    while (true) {
                        val now = time.now()
                        val startHour = userSettings.startHourAt(now)
                        emit(GameDay.of(now, time.zone(), startHour))
                        val left = JavaDuration.between(now, GameDay.endOf(now, time.zone(), startHour))
                        delay(minOf(tick, left.toKotlinDuration()).coerceAtLeast(SHORTEST_LOOK))
                    }
                }
            }
            .distinctUntilChanged()

    private companion object {
        val SHORTEST_LOOK = 100.milliseconds
    }
}
