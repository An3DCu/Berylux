package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.NewAccount
import com.anadcurukovic.berylux.core.model.PhoneProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerializationException
import retrofit2.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Google sign-in on Berylux-API, in the app's words. */
interface GoogleAccounts {
    /** The app's Web client ID at Google, or null in a build without Google sign-in. */
    val googleClientId: String?

    /** Whether the signed-in account is a Google one, which has no password. */
    val withGoogle: Flow<Boolean>

    /**
     * Signs in with a Google ID token. [email] is the address Google gave with it. The first time,
     * the API makes the account from [profile], and the answer is [AccountResult.NewAccount].
     */
    suspend fun signInWithGoogle(idToken: String, email: String, profile: PhoneProfile): AccountResult
}

/**
 * The account routes of Berylux-API, in the app's words. The tokens are kept here and nowhere
 * else: callers see whether the phone is signed in and what each call came to.
 */
@Singleton
class AccountsDataSource @Inject internal constructor(
    private val connection: Connection,
    private val tokens: TokenStore,
) : GoogleAccounts {
    val signedIn: Flow<Boolean> = tokens.signedIn

    /** The email the phone signed in with, or null when it's signed out. */
    val signedInAs: Flow<String?> = tokens.signedInAs

    /** False in a build without a server: release builds until the API is hosted. */
    val available: Boolean = connection.accounts != null

    override val googleClientId: String? = connection.googleClientId

    override val withGoogle: Flow<Boolean> = tokens.withGoogle

    suspend fun register(account: NewAccount): AccountResult = signIn(account.email) {
        register(
            RegisterBody(
                email = account.email,
                password = account.password,
                profile = ProfileBody(
                    name = account.name,
                    sigilSeed = account.sigilSeed,
                    pickSeed = account.pickSeed,
                    timeZone = account.timeZone,
                    dayStartHour = account.dayStartHour,
                ),
            ),
        )
    }

    suspend fun logIn(email: String, password: String): AccountResult =
        signIn(email) { login(LoginBody(email, password)) }

    override suspend fun signInWithGoogle(
        idToken: String,
        email: String,
        profile: PhoneProfile,
    ): AccountResult = call(
        send = { google(GoogleBody(idToken, profile.body())) },
        onDone = { answer ->
            if (answer == null) {
                AccountResult.ServerTrouble
            } else {
                tokens.signIn(Tokens(answer.accessToken, answer.refreshToken), email, withGoogle = true)
                if (answer.newAccount) AccountResult.NewAccount else AccountResult.Done
            }
        },
        onUnauthorized = { AccountResult.GoogleRefused },
        onFailure = Answers::googleFailure,
    )

    /**
     * Ends this phone's chain on the server, then forgets the tokens. The tokens go even when the
     * server can't be reached: signing out never waits on the network.
     */
    suspend fun logOut(): AccountResult {
        val api = connection.accounts ?: return AccountResult.NoServer
        val held = tokens.current()
        if (held != null) {
            try {
                api.logout(RefreshBody(held.refresh))
            } catch (_: IOException) {
                // The chain runs out on its own within 30 days; this phone has forgotten it either way.
            } finally {
                tokens.clear()
            }
        }
        return AccountResult.Done
    }

    /** Deletes the account. The phone then plays on as a guest, with everything it had. */
    suspend fun deleteAccount(proof: AccountProof): AccountResult = call(
        send = { deleteAccount(ProofBody(proof.password, proof.googleIdToken)) },
        onDone = {
            tokens.clear()
            AccountResult.Done
        },
        onUnauthorized = { tokens.refused(proof) },
    )

    private suspend fun signIn(
        email: String,
        send: suspend AccountsApi.() -> Response<TokenAnswer>,
    ): AccountResult = call(
        send = send,
        onDone = { answer ->
            if (answer == null) {
                AccountResult.ServerTrouble
            } else {
                tokens.signIn(Tokens(answer.accessToken, answer.refreshToken), email)
                AccountResult.Done
            }
        },
        onUnauthorized = { AccountResult.WrongCredentials },
    )

    /** [onDone] gets the body, which is null for an answer without one, like a 204. */
    private suspend fun <T : Any> call(
        send: suspend AccountsApi.() -> Response<T>,
        onDone: suspend (T?) -> AccountResult,
        onUnauthorized: suspend () -> AccountResult,
        onFailure: (Response<T>) -> AccountResult = Answers::failure,
    ): AccountResult {
        val api = connection.accounts ?: return AccountResult.NoServer
        return try {
            val response = api.send()
            when {
                response.isSuccessful -> onDone(response.body())
                Connection.isUnauthorized(response.code()) -> onUnauthorized()
                else -> onFailure(response)
            }
        } catch (_: IOException) {
            AccountResult.NoConnection
        } catch (_: SerializationException) {
            AccountResult.ServerTrouble
        }
    }
}
