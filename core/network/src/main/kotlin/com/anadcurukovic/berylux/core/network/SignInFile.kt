package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.PhoneProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A sign-in's file question, on the account's side: whether it's settled, the reset that starts
 * the account's file over, and a sign-in the app closed before it was settled.
 */
@Singleton
class SignInFile @Inject internal constructor(
    private val connection: Connection,
    private val tokens: TokenStore,
) {
    /** A sign-in the app closed before its file question was settled. Settings says so until the next one. */
    val unfinished: Flow<Boolean> = tokens.unfinished

    /** The account the tokens are for, decided or not. Null when signed out. */
    suspend fun accountId(): String? = tokens.current()?.access?.let(NetworkSyncServer::subjectOf)

    /** The file question is settled: sync can run for this account. */
    suspend fun decided() = tokens.decided()

    /**
     * Signs out a phone whose sign-in never settled its file question, and remembers to say so:
     * one still undecided, or one whose account isn't [owner], the account the phone's ids belong
     * to (a sign-in from before the question existed). For app start only: a sign-in still going
     * would be ended. The tokens go on the phone first. The server hears after, if it can be
     * reached, and a new sign-in started meanwhile isn't touched.
     */
    suspend fun dropUnsettled(owner: String?): Boolean {
        val held = tokens.current()
        val settled = held != null && !tokens.undecided() && NetworkSyncServer.subjectOf(held.access) == owner
        if (held == null || settled) return false
        tokens.clear()
        tokens.markUnfinished()
        try {
            connection.accounts?.logout(RefreshBody(held.refresh))
        } catch (_: IOException) {
            // The chain runs out on its own within 30 days.
        }
        return true
    }

    /**
     * Starts the account's file over with [profile], after [password] again. The new pair isn't
     * kept yet: [ResetDone.keep] keeps it once the phone has made its own file ready.
     */
    suspend fun reset(password: String, profile: PhoneProfile): ResetOutcome {
        val api = connection.accounts ?: return ResetOutcome.Failed(AccountResult.NoServer)
        return try {
            val response = api.reset(ResetBody(password, bodyOf(profile)))
            val answer = response.body()
            when {
                response.isSuccessful && answer != null -> ResetOutcome.Done(doneOf(answer))
                response.isSuccessful -> ResetOutcome.Failed(AccountResult.ServerTrouble)
                Connection.isUnauthorized(response.code()) -> ResetOutcome.Failed(wrongPasswordOrSignedOut())
                else -> ResetOutcome.Failed(Answers.failure(response))
            }
        } catch (_: IOException) {
            ResetOutcome.Failed(AccountResult.NoConnection)
        } catch (_: SerializationException) {
            ResetOutcome.Failed(AccountResult.ServerTrouble)
        } catch (_: DateTimeParseException) {
            ResetOutcome.Failed(AccountResult.ServerTrouble)
        }
    }

    /** A 401 on the reset: the password was wrong, unless the refresh just signed the phone out. */
    private suspend fun wrongPasswordOrSignedOut(): AccountResult =
        if (tokens.current() == null) AccountResult.SignedOut else AccountResult.WrongCredentials

    private fun bodyOf(profile: PhoneProfile) = ProfileBody(
        name = profile.name,
        sigilSeed = profile.sigilSeed,
        pickSeed = profile.pickSeed,
        timeZone = profile.timeZone,
        dayStartHour = profile.dayStartHour,
    )

    private fun doneOf(answer: ResetAnswer) = ResetDone(
        account = NetworkSyncServer.subjectOf(answer.accessToken),
        cursor = answer.cursor,
        fileStartedAt = OffsetDateTime.parse(answer.fileStartedAt).toInstant(),
        profileUpdatedAt = OffsetDateTime.parse(answer.profileUpdatedAt).toInstant(),
        pair = Tokens(answer.accessToken, answer.refreshToken),
        store = tokens,
    )
}

/** What a reset came to. */
sealed interface ResetOutcome {
    data class Done(val done: ResetDone) : ResetOutcome

    data class Failed(val result: AccountResult) : ResetOutcome
}

/**
 * A reset the server made. [account] is the account's id, [cursor] where its next pull starts,
 * [fileStartedAt] the new file's start and [profileUpdatedAt] the profile's new time. The old
 * tokens stop working at the reset. [keep] keeps the new pair and settles the file question.
 */
class ResetDone internal constructor(
    val account: String?,
    val cursor: Long,
    val fileStartedAt: Instant,
    val profileUpdatedAt: Instant,
    private val pair: Tokens,
    private val store: TokenStore,
) {
    suspend fun keep() = store.keepAfterReset(pair)
}
