package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.Detective
import com.anadcurukovic.berylux.core.model.OnlineBoard
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Test
import java.time.LocalDate

/** The board's route against a server the test plays, with answers shaped as Berylux-API's own. */
class BoardServerTest {
    private val server = MockWebServer().apply { start() }
    private val tokens = TokenStore(InMemoryPreferencesDataStore(), InMemoryTokenCipher())
    private val board = NetworkBoardServer(Connection.to(server.url("/").toString(), tokens))

    @After
    fun stop() = server.close()

    private fun signIn() = runBlocking {
        tokens.signIn(Tokens("access-1", "refresh-1"), "player@example.com")
        tokens.decided()
    }

    private fun answer(code: Int, body: String = "", vararg headers: Pair<String, String>): MockResponse {
        val builder = MockResponse.Builder().code(code).body(body)
        for ((name, value) in headers) builder.addHeader(name, value)
        return builder.build()
    }

    @Test
    fun `the board comes with its week, its rows and your own row, asked with the access token`() = runBlocking {
        signIn()
        server.enqueue(
            answer(
                200,
                """{"weekStart":"2026-12-14","rows":[""" +
                    """{"place":1,"name":"Marlowe","sigilSeed":7,"lux":412,"you":false},""" +
                    """{"place":2,"name":"Marlowe","sigilSeed":8,"lux":60,"you":false}],""" +
                    """"yours":{"place":73,"name":"Sam","sigilSeed":9,"lux":25,"you":true}}""",
            ),
        )

        val answer = board.board()

        val request = server.takeRequest()
        assertThat(request.url.encodedPath).isEqualTo("/leaderboard")
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer access-1")
        val shown = OnlineBoard(
            weekStart = LocalDate.of(2026, 12, 14),
            rows = listOf(Detective(1, "Marlowe", 7, 412, false), Detective(2, "Marlowe", 8, 60, false)),
            yours = Detective(73, "Sam", 9, 25, true),
        )
        assertThat(answer).isEqualTo(BoardAnswer.Shown(shown))
        // 73rd isn't among the two rows: it comes again under them.
        assertThat(shown.yoursBelow).isEqualTo(Detective(73, "Sam", 9, 25, true))
    }

    @Test
    fun `off the board there's no row of yours, and one inside the rows isn't drawn twice`() = runBlocking {
        signIn()
        server.enqueue(answer(200, """{"weekStart":"2026-12-14","rows":[],"yours":null}"""))
        server.enqueue(
            answer(
                200,
                """{"weekStart":"2026-12-14","rows":[{"place":1,"name":"Sam","sigilSeed":9,"lux":25,"you":true}],""" +
                    """"yours":{"place":1,"name":"Sam","sigilSeed":9,"lux":25,"you":true}}""",
            ),
        )

        val off = (board.board() as BoardAnswer.Shown).board
        val first = (board.board() as BoardAnswer.Shown).board

        assertThat(off.rows).isEmpty()
        assertThat(off.yours).isNull()
        assertThat(first.yours).isEqualTo(Detective(1, "Sam", 9, 25, true))
        assertThat(first.yoursBelow).isNull()
    }

    @Test
    fun `a wait, a sign-out, a garbled answer and no connection each have their answer`() = runBlocking {
        signIn()
        server.enqueue(answer(429, """{"status":429,"title":"Too many tries"}""", "Retry-After" to "42"))
        // The access token turned away, then the refresh too: the phone is signed out.
        server.enqueue(answer(401, """{"status":401,"title":"Sign in again"}"""))
        server.enqueue(answer(401, """{"status":401,"title":"Sign in again"}"""))
        server.enqueue(answer(200, "not json"))

        assertThat(board.board()).isEqualTo(BoardAnswer.TooMany(42))
        assertThat(board.board()).isEqualTo(BoardAnswer.SignedOut)
        assertThat(board.board()).isEqualTo(BoardAnswer.ServerTrouble)
        server.close()
        assertThat(board.board()).isEqualTo(BoardAnswer.NoConnection)
    }

    @Test
    fun `a build without a server has no board`() = runBlocking {
        assertThat(NetworkBoardServer(Connection(null)).board()).isEqualTo(BoardAnswer.ServerTrouble)
    }
}
