package com.anadcurukovic.berylux.core.model

import java.time.Instant
import java.time.LocalDate

/**
 * One thing this phone sends to the server, in the app's words. Ids are the sync ids, the UUIDs
 * the server knows things by. Built-in challenges go by their seed id.
 */
sealed interface OutgoingChange {
    data class Profile(
        val name: String,
        val sigilSeed: Long,
        val timeZone: String,
        val dayStartHour: Int,
        val nextDayStartHour: Int?,
        val nextHourFrom: Instant?,
        val onLeaderboard: Boolean,
        val updatedAt: Instant,
    ) : OutgoingChange

    data class Case(
        val id: String,
        val challengeId: Long?,
        val ownChallengeId: String?,
        val status: CaseStatus,
        val isDaily: Boolean,
        val acceptedAt: Instant,
        val acceptedOn: LocalDate,
        val closedAt: Instant?,
        val closedOn: LocalDate?,
        val updatedAt: Instant,
    ) : OutgoingChange

    data class OwnChallenge(val id: String, val title: String, val description: String, val updatedAt: Instant) :
        OutgoingChange

    data class OwnChallengeDeleted(val id: String) : OutgoingChange

    data class Commendation(val key: String, val unlockedAt: Instant) : OutgoingChange
}

/** What the server made of one change of a push, by its place in the batch. */
data class PushedChange(val index: Int, val outcome: Outcome, val problems: Map<String, String> = emptyMap()) {
    enum class Outcome { CHANGED, UNCHANGED, REFUSED }

    /** Refused only for a time ahead of the server's clock: worth sending again later. */
    val aheadOfServer: Boolean
        get() = outcome == Outcome.REFUSED && problems.isNotEmpty() && problems.values.all { it == "in_future" }
}

/** How a push went. */
sealed interface PushAnswer {
    data class Answered(val changes: List<PushedChange>) : PushAnswer

    /** The batch's key was already used for other changes. */
    data object KeyUsed : PushAnswer

    data object SignedOut : PushAnswer

    data class TooMany(val waitSeconds: Long) : PushAnswer

    data object NoConnection : PushAnswer

    data object ServerTrouble : PushAnswer
}

/** One thing the server says changed, in the app's words. */
sealed interface PulledChange {
    data class Profile(
        val name: String,
        val sigilSeed: Long,
        val pickSeed: Long,
        val dayStartHour: Int,
        val nextDayStartHour: Int?,
        val nextHourFrom: Instant?,
        val onLeaderboard: Boolean,
        val updatedAt: Instant,
    ) : PulledChange

    data class Case(
        val id: String,
        val challengeId: Long?,
        val ownChallengeId: String?,
        val status: CaseStatus,
        val isDaily: Boolean,
        val acceptedAt: Instant,
        val acceptedOn: LocalDate,
        val closedAt: Instant?,
        val closedOn: LocalDate?,
        val updatedAt: Instant,
    ) : PulledChange

    data class OwnChallenge(val id: String, val title: String, val description: String, val updatedAt: Instant) :
        PulledChange

    data class Commendation(val key: String, val unlockedAt: Instant) : PulledChange

    /** A case, own challenge or commendation that's gone. */
    data class Gone(val kind: Kind, val id: String) : PulledChange

    enum class Kind { CASE, OWN_CHALLENGE, COMMENDATION }
}

/** A page of a pull. [lux] is the account's Lux as the server counts it. */
/**
 * A page of the account's changes. [fileStartedAt] is when the account's file started, and
 * [hasFile] whether it holds a case, an own challenge or a commendation. Both come on every page.
 */
data class PullPage(
    val changes: List<PulledChange>,
    val cursor: Long,
    val more: Boolean,
    val lux: Int?,
    val fileStartedAt: Instant? = null,
    val hasFile: Boolean? = null,
)

/** How a pull went. */
sealed interface PullAnswer {
    data class Page(val page: PullPage) : PullAnswer

    data object SignedOut : PullAnswer

    data class TooMany(val waitSeconds: Long) : PullAnswer

    data object NoConnection : PullAnswer

    data object ServerTrouble : PullAnswer
}
