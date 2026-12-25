package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult
import com.anadcurukovic.berylux.core.model.PhoneProfile
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Test

/** Google sign-in against a server the test plays, with answers shaped as Berylux-API's own. */
class GoogleSignInTest {
    private val server = MockWebServer().apply { start() }
    private val file = InMemoryPreferencesDataStore()
    private val tokens = TokenStore(file, InMemoryTokenCipher())
    private val connection = Connection.to(server.url("/").toString(), tokens, "web-client")
    private val accounts = AccountsDataSource(connection, tokens)
    private val signInFile = SignInFile(connection, tokens)
    private val phone = PhoneProfile("Marlowe", 7, 11, "Europe/Sarajevo", 4)

    @After
    fun stop() = server.close()

    private fun answer(code: Int, body: String = "") = MockResponse.Builder().code(code).body(body).build()

    private fun pair(code: Int, newAccount: Boolean) = answer(
        code,
        """{"accessToken":"access-1","tokenType":"Bearer","expiresIn":900,"refreshToken":"refresh-1",""" +
            """"refreshExpiresIn":2592000,"newAccount":$newAccount}""",
    )

    private fun refusedEmail(code: String) =
        answer(409, """{"status":409,"title":"The email is refused","problems":{"email":"$code"}}""")

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private suspend fun signIn() = accounts.signInWithGoogle("google-1", "player@example.com", phone)

    @Test
    fun `a first sign-in sends the token and the phone's profile, and says the account is new`() = runBlocking {
        server.enqueue(pair(201, newAccount = true))

        assertThat(signIn()).isEqualTo(AccountResult.NewAccount)

        val sent = server.takeRequest()
        assertThat(sent.url.encodedPath).isEqualTo("/auth/google")
        assertThat(sent.headers["Authorization"]).isNull()
        assertThat(sent.json().keys).containsExactly("idToken", "profile")
        assertThat(sent.json()["idToken"]!!.jsonPrimitive.content).isEqualTo("google-1")
        assertThat(sent.json()["profile"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }).isEqualTo(
            mapOf(
                "name" to "Marlowe",
                "sigilSeed" to "7",
                "pickSeed" to "11",
                "timeZone" to "Europe/Sarajevo",
                "dayStartHour" to "4",
            ),
        )
        assertThat(accounts.signedInAs.first()).isEqualTo("player@example.com")
        assertThat(tokens.undecided()).isTrue()
    }

    @Test
    fun `the phone remembers a Google account, sealed, until it signs out or signs in with a password`() =
        runBlocking {
            assertThat(accounts.withGoogle.first()).isFalse()
            server.enqueue(pair(200, newAccount = false))
            assertThat(signIn()).isEqualTo(AccountResult.Done)
            assertThat(accounts.withGoogle.first()).isTrue()
            assertThat(file.state.value.asMap().values).doesNotContain("google")

            server.enqueue(answer(204))
            accounts.logOut()
            assertThat(accounts.withGoogle.first()).isFalse()

            server.enqueue(pair(200, newAccount = false))
            signIn()
            server.enqueue(pair(200, newAccount = false))
            accounts.logIn("player@example.com", "correct horse battery")
            assertThat(accounts.withGoogle.first()).isFalse()
        }

    @Test
    fun `each answer that isn't a sign-in has its own result, and leaves the phone signed out`() = runBlocking {
        server.enqueue(refusedEmail("has_password"))
        server.enqueue(refusedEmail("taken"))
        server.enqueue(answer(401, """{"status":401,"title":"Sign in with Google again"}"""))
        server.enqueue(answer(503, """{"status":503,"title":"Try again shortly"}"""))

        assertThat(List(4) { signIn() }).containsExactly(
            AccountResult.EmailHasPassword,
            AccountResult.EmailUnavailable,
            AccountResult.GoogleRefused,
            AccountResult.ServerTrouble,
        ).inOrder()
        assertThat(tokens.current()).isNull()
    }

    @Test
    fun `delete and reset send a Google token in the password's place, and nothing about a password`() =
        runBlocking {
            server.enqueue(pair(200, newAccount = false))
            signIn()
            server.takeRequest()
            // Refused, refreshed as every 401 is, and refused again: the token was another account's.
            server.enqueue(answer(401, """{"status":401,"title":"Sign in with Google again"}"""))
            server.enqueue(pair(200, newAccount = false))
            server.enqueue(answer(401, """{"status":401,"title":"Sign in with Google again"}"""))
            val outcome = signInFile.reset(AccountProof.GoogleToken("google-2"), phone)
            assertThat(outcome).isEqualTo(ResetOutcome.Failed(AccountResult.GoogleRefused))
            val reset = server.takeRequest()
            assertThat(reset.url.encodedPath).isEqualTo("/account/reset")
            assertThat(reset.json().keys).containsExactly("googleIdToken", "profile")
            repeat(2) { server.takeRequest() }

            server.enqueue(answer(204))
            val deleted = accounts.deleteAccount(AccountProof.GoogleToken("google-3"))
            assertThat(deleted).isEqualTo(AccountResult.Done)
            assertThat(server.takeRequest().json().mapValues { it.value.jsonPrimitive.content })
                .containsExactly("googleIdToken", "google-3")
            assertThat(accounts.withGoogle.first()).isFalse()
        }

    @Test
    fun `there's Google sign-in only with a client ID and a server`() {
        fun clientId(url: String, id: String): String? {
            val connection = Connection.to(url, tokens, id)
            return AccountsDataSource(connection, tokens).googleClientId
        }
        assertThat(clientId("http://10.0.2.2:8080/", "web-client")).isEqualTo("web-client")
        assertThat(clientId("http://10.0.2.2:8080/", "")).isNull()
        assertThat(clientId("", "web-client")).isNull()
    }
}
