package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.CaseStatus
import com.anadcurukovic.berylux.core.model.OutgoingChange
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PulledChange
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.model.PushedChange
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** A push's body, exactly as the API takes it. */
fun encodePush(key: String, changes: List<OutgoingChange>): String =
    ApiJson.encodeToString(PushBody.serializer(), PushBody(key, changes.map(NetworkSyncServer::bodyOf)))

internal interface SyncApi {
    @GET("sync")
    suspend fun pull(@Query("after") after: Long): Response<PullAnswerBody>

    @POST("sync")
    suspend fun push(@Body body: okhttp3.RequestBody): Response<PushAnswerBody>
}

/** The sync routes, in the app's words. */
interface SyncServer {
    /** The batch as it's sent: kept as it is until the server answers it. */
    fun encode(key: String, changes: List<OutgoingChange>): String

    suspend fun push(body: String): PushAnswer

    suspend fun pull(after: Long): PullAnswer

    /** The signed-in account's id, or null when the phone is signed out. */
    suspend fun account(): String?

    /** The same, as it changes. */
    val accounts: Flow<String?>
}

@Singleton
internal class NetworkSyncServer @Inject constructor(
    private val connection: Connection,
    private val tokens: TokenStore,
) : SyncServer {
    override fun encode(key: String, changes: List<OutgoingChange>): String = encodePush(key, changes)

    override suspend fun push(body: String): PushAnswer {
        val api = connection.sync ?: return PushAnswer.ServerTrouble
        return try {
            val response = api.push(body.toRequestBody(JSON))
            val answer = response.body()
            when {
                response.isSuccessful && answer != null -> PushAnswer.Answered(answer.results.map(::pushedOf))
                Connection.isUnauthorized(response.code()) -> PushAnswer.SignedOut
                response.code() == TOO_MANY -> PushAnswer.TooMany(waitOf(response))
                response.code() == BAD_REQUEST && keyUsed(response) -> PushAnswer.KeyUsed
                else -> PushAnswer.ServerTrouble
            }
        } catch (_: IOException) {
            PushAnswer.NoConnection
        } catch (_: SerializationException) {
            PushAnswer.ServerTrouble
        }
    }

    override suspend fun pull(after: Long): PullAnswer {
        val api = connection.sync ?: return PullAnswer.ServerTrouble
        return try {
            val response = api.pull(after)
            val answer = response.body()
            when {
                response.isSuccessful && answer != null -> PullAnswer.Page(pageOf(answer))
                Connection.isUnauthorized(response.code()) -> PullAnswer.SignedOut
                response.code() == TOO_MANY -> PullAnswer.TooMany(waitOf(response))
                else -> PullAnswer.ServerTrouble
            }
        } catch (_: IOException) {
            PullAnswer.NoConnection
        } catch (_: SerializationException) {
            PullAnswer.ServerTrouble
        } catch (_: DateTimeParseException) {
            PullAnswer.ServerTrouble
        } catch (_: IllegalArgumentException) {
            PullAnswer.ServerTrouble
        }
    }

    override suspend fun account(): String? =
        if (tokens.undecided()) null else tokens.current()?.access?.let(::subjectOf)

    override val accounts: Flow<String?> = tokens.account

    private fun keyUsed(response: Response<*>): Boolean =
        response.errorBody()?.string()?.let { body ->
            runCatching { ApiJson.decodeFromString(Problem.serializer(), body) }.getOrNull()
        }?.problems?.get("key") == "used_for_other_changes"

    private fun waitOf(response: Response<*>): Long =
        response.headers()["Retry-After"]?.toLongOrNull()?.takeIf { it > 0 } ?: Answers.DEFAULT_WAIT_SECONDS

    internal companion object {
        private val JSON = "application/json".toMediaType()
        private const val BAD_REQUEST = 400
        private const val TOO_MANY = 429

        /**
         * The access token's subject: the account's id. The token is the API's own. Its signature
         * isn't checked here.
         */
        fun subjectOf(access: String): String? = runCatching {
            val payload = String(Base64.getUrlDecoder().decode(access.split('.')[1]))
            ApiJson.parseToJsonElement(payload).jsonObject["sub"]?.jsonPrimitive?.content
        }.getOrNull()

        fun bodyOf(change: OutgoingChange): ChangeBody = when (change) {
            is OutgoingChange.Profile -> ChangeBody(
                kind = "profile",
                profile = ProfileState(
                    name = change.name,
                    sigilSeed = change.sigilSeed,
                    timeZone = change.timeZone,
                    dayStartHour = change.dayStartHour,
                    nextDayStartHour = change.nextDayStartHour,
                    nextHourFrom = change.nextHourFrom?.toString(),
                    onLeaderboard = change.onLeaderboard,
                    updatedAt = change.updatedAt.toString(),
                ),
            )
            is OutgoingChange.Case -> ChangeBody(
                kind = "case",
                case = CaseState(
                    id = change.id,
                    challengeId = change.challengeId,
                    ownChallengeId = change.ownChallengeId,
                    status = change.status.name,
                    isDaily = change.isDaily,
                    acceptedAt = change.acceptedAt.toString(),
                    acceptedOn = change.acceptedOn.toString(),
                    closedAt = change.closedAt?.toString(),
                    closedOn = change.closedOn?.toString(),
                    updatedAt = change.updatedAt.toString(),
                ),
            )
            is OutgoingChange.OwnChallenge -> ChangeBody(
                kind = "ownChallenge",
                ownChallenge = OwnChallengeState(
                    change.id,
                    change.title,
                    change.description,
                    change.updatedAt.toString(),
                ),
            )
            is OutgoingChange.OwnChallengeDeleted -> ChangeBody(kind = "ownChallenge", deleted = true, id = change.id)
            is OutgoingChange.Commendation -> ChangeBody(
                kind = "commendation",
                commendation = CommendationState(change.key, change.unlockedAt.toString()),
            )
        }

        fun pushedOf(result: PushResultBody) = PushedChange(
            index = result.index,
            outcome = when (result.result) {
                "changed" -> PushedChange.Outcome.CHANGED
                "unchanged" -> PushedChange.Outcome.UNCHANGED
                else -> PushedChange.Outcome.REFUSED
            },
            problems = result.problems,
        )

        fun pageOf(answer: PullAnswerBody) = PullPage(
            changes = answer.changes.mapNotNull(::pulledOf),
            cursor = answer.cursor,
            more = answer.more,
            lux = answer.stats?.lux,
            fileStartedAt = answer.fileStartedAt?.let(::instant),
            hasFile = answer.hasFile,
        )

        /** Null for a kind this app doesn't know, or a profile that's gone: neither changes anything here. */
        private fun pulledOf(body: PulledBody): PulledChange? = when {
            body.kind !in KNOWN_KINDS -> null
            body.deleted -> goneKindOf(body.kind)?.let { PulledChange.Gone(it, body.id) }
            else -> body.profile?.let(::profileOf)
                ?: body.case?.let(::caseOf)
                ?: body.ownChallenge?.let(::ownOf)
                ?: body.commendation?.let { PulledChange.Commendation(it.key, instant(it.unlockedAt)) }
        }

        private val KNOWN_KINDS = setOf("profile", "case", "ownChallenge", "commendation")

        /** A profile is never gone from a pull: deleting the account ends the sign-in. */
        private fun goneKindOf(kind: String) = when (kind) {
            "case" -> PulledChange.Kind.CASE
            "ownChallenge" -> PulledChange.Kind.OWN_CHALLENGE
            "commendation" -> PulledChange.Kind.COMMENDATION
            else -> null
        }

        /** Null for a profile without its pick seed: the app can't take a profile in part. */
        private fun profileOf(p: ProfileState) = p.pickSeed?.let { pickSeed ->
            PulledChange.Profile(
                name = p.name,
                sigilSeed = p.sigilSeed,
                pickSeed = pickSeed,
                dayStartHour = p.dayStartHour,
                nextDayStartHour = p.nextDayStartHour,
                nextHourFrom = p.nextHourFrom?.let(::instant),
                onLeaderboard = p.onLeaderboard,
                updatedAt = instant(p.updatedAt),
            )
        }

        private fun caseOf(c: CaseState) = PulledChange.Case(
            id = c.id,
            challengeId = c.challengeId,
            ownChallengeId = c.ownChallengeId,
            status = CaseStatus.valueOf(c.status),
            isDaily = c.isDaily,
            acceptedAt = instant(c.acceptedAt),
            acceptedOn = LocalDate.parse(c.acceptedOn),
            closedAt = c.closedAt?.let(::instant),
            closedOn = c.closedOn?.let(LocalDate::parse),
            updatedAt = instant(c.updatedAt),
        )

        // The API writes times with an offset. Instant.parse takes only "Z" on older Android.
        private fun ownOf(o: OwnChallengeState) =
            PulledChange.OwnChallenge(o.id, o.title, o.description, instant(o.updatedAt))

        private fun instant(text: String): Instant = OffsetDateTime.parse(text).toInstant()
    }
}
