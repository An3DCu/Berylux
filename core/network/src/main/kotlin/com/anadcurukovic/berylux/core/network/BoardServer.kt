package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.BoardAnswer
import com.anadcurukovic.berylux.core.model.Detective
import com.anadcurukovic.berylux.core.model.OnlineBoard
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import retrofit2.Response
import retrofit2.http.GET
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

// `GET /leaderboard`'s JSON, as Berylux-API's docs/openapi.yaml describes it. Nothing here leaves this module.

@Serializable
internal data class BoardAnswerBody(
    val weekStart: String,
    val rows: List<BoardRowBody>,
    val yours: BoardRowBody? = null,
)

@Serializable
internal data class BoardRowBody(val place: Int, val name: String, val sigilSeed: Long, val lux: Int, val you: Boolean)

internal interface BoardApi {
    @GET("leaderboard")
    suspend fun board(): Response<BoardAnswerBody>
}

/** The board's route, in the app's words. */
interface BoardServer {
    suspend fun board(): BoardAnswer
}

@Singleton
internal class NetworkBoardServer @Inject constructor(private val connection: Connection) : BoardServer {
    override suspend fun board(): BoardAnswer {
        val api = connection.board ?: return BoardAnswer.ServerTrouble
        return try {
            val response = api.board()
            val answer = response.body()
            when {
                response.isSuccessful && answer != null -> BoardAnswer.Shown(boardOf(answer))
                Connection.isUnauthorized(response.code()) -> BoardAnswer.SignedOut
                response.code() == TOO_MANY -> BoardAnswer.TooMany(waitOf(response))
                else -> BoardAnswer.ServerTrouble
            }
        } catch (_: IOException) {
            BoardAnswer.NoConnection
        } catch (_: SerializationException) {
            BoardAnswer.ServerTrouble
        } catch (_: DateTimeParseException) {
            BoardAnswer.ServerTrouble
        }
    }

    private fun waitOf(response: Response<*>): Long =
        response.headers()["Retry-After"]?.toLongOrNull()?.takeIf { it > 0 } ?: Answers.DEFAULT_WAIT_SECONDS

    private companion object {
        const val TOO_MANY = 429

        fun boardOf(body: BoardAnswerBody) = OnlineBoard(
            weekStart = LocalDate.parse(body.weekStart),
            rows = body.rows.map(::detectiveOf),
            yours = body.yours?.let(::detectiveOf),
        )

        fun detectiveOf(row: BoardRowBody) = Detective(row.place, row.name, row.sigilSeed, row.lux, row.you)
    }
}
