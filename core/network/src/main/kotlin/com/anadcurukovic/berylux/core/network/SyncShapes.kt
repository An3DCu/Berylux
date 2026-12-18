package com.anadcurukovic.berylux.core.network

import kotlinx.serialization.Serializable

// The sync routes' JSON, as Berylux-API's docs/openapi.yaml describes `POST /sync` and `GET /sync`.
// Times are ISO-8601 strings and days are dates. Nothing here leaves this module.

@Serializable
internal data class PushBody(val key: String, val changes: List<ChangeBody>)

/** One change. Only the field for its kind is set. [deleted] with [id] deletes an own challenge. */
@Serializable
internal data class ChangeBody(
    val kind: String,
    val deleted: Boolean = false,
    val id: String? = null,
    val profile: ProfileState? = null,
    val case: CaseState? = null,
    val ownChallenge: OwnChallengeState? = null,
    val commendation: CommendationState? = null,
)

@Serializable
internal data class ProfileState(
    val name: String,
    val sigilSeed: Long,
    // Pulled only. A push leaves it out: the server keeps the account's pick seed.
    val pickSeed: Long? = null,
    val timeZone: String,
    val dayStartHour: Int,
    val nextDayStartHour: Int? = null,
    val nextHourFrom: String? = null,
    val onLeaderboard: Boolean,
    val updatedAt: String,
)

@Serializable
internal data class CaseState(
    val id: String,
    val challengeId: Long? = null,
    val ownChallengeId: String? = null,
    val status: String,
    val isDaily: Boolean,
    val acceptedAt: String,
    val acceptedOn: String,
    val closedAt: String? = null,
    val closedOn: String? = null,
    val updatedAt: String,
)

@Serializable
internal data class OwnChallengeState(val id: String, val title: String, val description: String, val updatedAt: String)

@Serializable
internal data class CommendationState(val key: String, val unlockedAt: String)

@Serializable
internal data class PushAnswerBody(val results: List<PushResultBody>)

@Serializable
internal data class PushResultBody(val index: Int, val result: String, val problems: Map<String, String> = emptyMap())

/** A pulled change: the thing as it is now, or [deleted] with nothing else. */
@Serializable
internal data class PulledBody(
    val seq: Long,
    val kind: String,
    val id: String,
    val deleted: Boolean,
    val profile: ProfileState? = null,
    val case: CaseState? = null,
    val ownChallenge: OwnChallengeState? = null,
    val commendation: CommendationState? = null,
)

@Serializable
internal data class StatsBody(val lux: Int)

@Serializable
internal data class PullAnswerBody(
    val changes: List<PulledBody>,
    val cursor: Long,
    val more: Boolean,
    val stats: StatsBody? = null,
    val fileStartedAt: String? = null,
    val hasFile: Boolean? = null,
)
