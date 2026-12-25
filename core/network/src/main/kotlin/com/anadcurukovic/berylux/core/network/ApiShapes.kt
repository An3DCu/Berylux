package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.PhoneProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// The API's JSON, as Berylux-API's docs/openapi.yaml describes it. Nothing here leaves this
// module: AccountsDataSource maps every answer to the app's own models in core:model.

@Serializable
internal data class RegisterBody(val email: String, val password: String, val profile: ProfileBody)

@Serializable
internal data class ProfileBody(
    val name: String,
    val sigilSeed: Long,
    val pickSeed: Long,
    val timeZone: String,
    val dayStartHour: Int,
)

@Serializable
internal data class LoginBody(val email: String, val password: String)

@Serializable
internal data class RefreshBody(val refreshToken: String)

@Serializable
internal data class GoogleBody(val idToken: String, val profile: ProfileBody)

/** Proof that it's still the player: one of the two, by how the account signs in. */
@Serializable
internal data class ProofBody(val password: String? = null, val googleIdToken: String? = null)

@Serializable
internal data class ResetBody(
    val password: String? = null,
    val googleIdToken: String? = null,
    val profile: ProfileBody,
)

/** A fresh pair for the phone that reset, where its next pull starts, and the two times it keeps. */
@Serializable
internal data class ResetAnswer(
    val accessToken: String,
    val refreshToken: String,
    val cursor: Long,
    val fileStartedAt: String,
    val profileUpdatedAt: String,
)

@Serializable
internal data class TokenAnswer(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long = 0,
    val refreshExpiresIn: Long = 0,
)

/** The pair a Google sign-in gives, and whether it made the account. */
@Serializable
internal data class GoogleTokenAnswer(val accessToken: String, val refreshToken: String, val newAccount: Boolean)

/** An RFC 9457 problem. `problems` names each wrong field, on a 400 and on Google sign-in's 409. */
@Serializable
internal data class Problem(
    val title: String? = null,
    val status: Int? = null,
    val problems: Map<String, String> = emptyMap(),
)

internal fun PhoneProfile.body() = ProfileBody(name, sigilSeed, pickSeed, timeZone, dayStartHour)

/** Fields the API adds later are skipped, not an error. */
internal val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}
