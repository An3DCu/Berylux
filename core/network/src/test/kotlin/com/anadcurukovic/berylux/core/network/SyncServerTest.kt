package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.OutgoingChange
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PulledChange
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.model.PushedChange
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Base64

/** The sync routes against a server the test plays, with answers shaped as Berylux-API's own. */
class SyncServerTest {
    private val server = MockWebServer().apply { start() }
    private val tokens = TokenStore(InMemoryPreferencesDataStore(), InMemoryTokenCipher())
    private val sync = NetworkSyncServer(Connection.to(server.url("/").toString(), tokens), tokens)

    private val at = Instant.parse("2026-12-18T12:00:00Z")
    private val day = LocalDate.of(2026, 12, 18)

    @After
    fun stop() = server.close()

    /** An access token whose subject is [account], shaped as the API's JWTs: three dotted parts. */
    private fun accessFor(account: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = encoder.encodeToString("""{"iss":"berylux-api","sub":"$account"}""".toByteArray())
        return "$header.$payload.signature"
    }

    /** Signed in, with the file question settled: sync runs only then. */
    private fun signIn() = runBlocking {
        tokens.signIn(Tokens(accessFor(ACCOUNT), "refresh-1"), "player@example.com")
        tokens.decided()
    }

    private fun answer(code: Int, body: String = "", vararg headers: Pair<String, String>): MockResponse {
        val builder = MockResponse.Builder().code(code).body(body)
        for ((name, value) in headers) builder.addHeader(name, value)
        return builder.build()
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `the batch goes as the API takes it, one shape for each kind`() {
        val body = sync.encode(
            "key-1",
            listOf(
                OutgoingChange.Profile("Marlowe", 7, "Europe/Sarajevo", 4, 6, at, false, at),
                OutgoingChange.OwnChallenge("own-1", "Call grandma", "", at),
                OutgoingChange.OwnChallengeDeleted("own-2"),
                OutgoingChange.Case("case-1", null, "own-1", CaseStatus.CLOSED, true, at, day, at, day, at),
                OutgoingChange.Commendation("first_case", at),
            ),
        )

        val sent = json(body)
        val changes = sent["changes"]!!.jsonArray.map { it.jsonObject }
        assertThat(sent["key"]!!.jsonPrimitive.content).isEqualTo("key-1")
        assertThat(changes.map { it["kind"]!!.jsonPrimitive.content })
            .containsExactly("profile", "ownChallenge", "ownChallenge", "case", "commendation").inOrder()
        val profile = changes[0]["profile"]!!.jsonObject
        assertThat(profile["timeZone"]!!.jsonPrimitive.content).isEqualTo("Europe/Sarajevo")
        assertThat(profile["nextHourFrom"]!!.jsonPrimitive.content).isEqualTo("2026-12-18T12:00:00Z")
        assertThat(changes[2]["deleted"]!!.jsonPrimitive.content).isEqualTo("true")
        assertThat(changes[2]["id"]!!.jsonPrimitive.content).isEqualTo("own-2")
        val case = changes[3]["case"]!!.jsonObject
        assertThat(case["ownChallengeId"]!!.jsonPrimitive.content).isEqualTo("own-1")
        assertThat(case.containsKey("challengeId")).isFalse()
        assertThat(case["status"]!!.jsonPrimitive.content).isEqualTo("CLOSED")
        assertThat(case["closedOn"]!!.jsonPrimitive.content).isEqualTo("2026-12-18")
    }

    @Test
    fun `a push is sent as it was kept, with the access token, and each change's answer comes back`() = runBlocking {
        signIn()
        server.enqueue(
            answer(
                200,
                """{"results":[{"index":0,"result":"changed"},{"index":1,"result":"unchanged"},""" +
                    """{"index":2,"result":"refused","problems":{"case.acceptedAt":"in_future"}},""" +
                    """{"index":3,"result":"refused","problems":{"case.challengeId":"unknown"}}]}""",
            ),
        )

        val answer = sync.push("""{"key":"k","changes":[]}""")

        val sent = server.takeRequest()
        assertThat(sent.method).isEqualTo("POST")
        assertThat(sent.url.encodedPath).isEqualTo("/sync")
        assertThat(sent.body!!.utf8()).isEqualTo("""{"key":"k","changes":[]}""")
        assertThat(sent.headers["Authorization"]).isEqualTo("Bearer ${accessFor(ACCOUNT)}")
        val changes = (answer as PushAnswer.Answered).changes
        assertThat(changes.map { it.outcome }).containsExactly(
            PushedChange.Outcome.CHANGED,
            PushedChange.Outcome.UNCHANGED,
            PushedChange.Outcome.REFUSED,
            PushedChange.Outcome.REFUSED,
        ).inOrder()
        assertThat(changes.map { it.aheadOfServer }).containsExactly(false, false, true, false).inOrder()
    }

    @Test
    fun `a key used for other changes, a wait and a sign-out each have their answer`() = runBlocking {
        signIn()
        server.enqueue(
            answer(
                400,
                """{"instance":"/sync","status":400,"title":"Some fields are wrong",""" +
                    """"problems":{"key":"used_for_other_changes"}}""",
            ),
        )
        server.enqueue(answer(429, """{"status":429,"title":"Too many tries"}""", "Retry-After" to "42"))
        // The access token turned away, then the refresh too: the phone is signed out.
        server.enqueue(answer(401, """{"status":401,"title":"Sign in again"}"""))
        server.enqueue(answer(401, """{"status":401,"title":"Sign in again"}"""))

        assertThat(sync.push("{}")).isEqualTo(PushAnswer.KeyUsed)
        assertThat(sync.push("{}")).isEqualTo(PushAnswer.TooMany(42))
        assertThat(sync.push("{}")).isEqualTo(PushAnswer.SignedOut)
        assertThat(tokens.current()).isNull()
    }

    @Test
    fun `a pull asks after its cursor and brings each kind, times with any offset`() = runBlocking {
        signIn()
        server.enqueue(
            answer(
                200,
                """{"changes":[""" +
                    """{"seq":1,"kind":"profile","id":"$ACCOUNT","deleted":false,"profile":{"name":"Marlowe",""" +
                    """"sigilSeed":7,"pickSeed":11,"timeZone":"Europe/Sarajevo","dayStartHour":4,""" +
                    """"nextDayStartHour":null,"nextHourFrom":null,"onLeaderboard":true,""" +
                    """"updatedAt":"2026-12-18T13:00:00+01:00"}},""" +
                    """{"seq":2,"kind":"case","id":"case-1","deleted":false,"case":{"id":"case-1","challengeId":1,""" +
                    """"ownChallengeId":null,"status":"CLOSED","isDaily":true,"acceptedAt":"2026-12-18T11:00:00Z",""" +
                    """"acceptedOn":"2026-12-18","closedAt":"2026-12-18T12:00:00Z","closedOn":"2026-12-18",""" +
                    """"updatedAt":"2026-12-18T12:00:00Z"}},""" +
                    """{"seq":3,"kind":"ownChallenge","id":"own-1","deleted":true},""" +
                    """{"seq":4,"kind":"commendation","id":"first_case","deleted":false,""" +
                    """"commendation":{"key":"first_case","unlockedAt":"2026-12-18T12:00:00Z"}},""" +
                    """{"seq":5,"kind":"something new","id":"x","deleted":false}],""" +
                    """"cursor":5,"more":true,"stats":{"lux":15,"rank":"GOSHENITE","streak":{"current":1,""" +
                    """"longest":1,"freezesBanked":0,"doneToday":true,"frozenDays":[]}},""" +
                    """"fileStartedAt":"2026-12-18T21:18:57.499713+01:00","hasFile":true}""",
            ),
        )

        val page = (sync.pull(after = 41) as PullAnswer.Page).page

        val sent = server.takeRequest()
        assertThat(sent.url.encodedPath).isEqualTo("/sync")
        assertThat(sent.url.queryParameter("after")).isEqualTo("41")
        assertThat(page.cursor).isEqualTo(5)
        assertThat(page.more).isTrue()
        assertThat(page.lux).isEqualTo(15)
        // Microseconds and an offset, as PostgreSQL's clock sends them.
        assertThat(page.fileStartedAt).isEqualTo(Instant.parse("2026-12-18T20:18:57.499713Z"))
        assertThat(page.hasFile).isTrue()
        assertThat(page.changes).containsExactly(
            PulledChange.Profile("Marlowe", 7, 11, 4, null, null, true, at),
            PulledChange.Case("case-1", 1, null, CaseStatus.CLOSED, true, at.minusSeconds(3600), day, at, day, at),
            PulledChange.Gone(PulledChange.Kind.OWN_CHALLENGE, "own-1"),
            PulledChange.Commendation("first_case", at),
        ).inOrder()
    }

    @Test
    fun `no connection and a garbled answer read as such`() = runBlocking {
        signIn()
        server.enqueue(answer(200, "not json"))
        assertThat(sync.pull(after = 0)).isEqualTo(PullAnswer.ServerTrouble)

        server.close()
        assertThat(sync.pull(after = 0)).isEqualTo(PullAnswer.NoConnection)
        assertThat(sync.push("{}")).isEqualTo(PushAnswer.NoConnection)
    }

    @Test
    fun `the account is the access token's subject, and nothing when signed out or undecided`() = runBlocking {
        assertThat(sync.account()).isNull()
        tokens.signIn(Tokens(accessFor(ACCOUNT), "refresh-1"), "player@example.com")
        assertThat(sync.account()).isNull()
        assertThat(sync.accounts.first()).isNull()

        tokens.decided()

        assertThat(sync.account()).isEqualTo(ACCOUNT)
        assertThat(sync.accounts.first()).isEqualTo(ACCOUNT)
    }

    private companion object {
        const val ACCOUNT = "11111111-1111-4111-8111-111111111111"
    }
}
