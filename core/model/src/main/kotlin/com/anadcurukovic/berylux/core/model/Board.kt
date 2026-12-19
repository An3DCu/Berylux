package com.anadcurukovic.berylux.core.model

import java.time.LocalDate

/** One detective on the online board: what other players see. */
data class Detective(val place: Int, val name: String, val sigilSeed: Long, val lux: Int, val isYou: Boolean)

/** This week's online board: the top rows, and your own row when you're on the board. */
data class OnlineBoard(val weekStart: LocalDate, val rows: List<Detective>, val yours: Detective?) {
    /** Your row again under the list: only when it isn't one of the rows shown. */
    val yoursBelow: Detective?
        get() = yours?.takeIf { rows.none(Detective::isYou) }
}

/** What the server answered to a look at the board. */
sealed interface BoardAnswer {
    data class Shown(val board: OnlineBoard) : BoardAnswer

    /** The refresh token stopped working. The phone is signed out and plays on as a guest. */
    data object SignedOut : BoardAnswer

    data class TooMany(val waitSeconds: Long) : BoardAnswer

    data object NoConnection : BoardAnswer

    /** The server answered with something the app can't use, or this build has no server. */
    data object ServerTrouble : BoardAnswer
}
