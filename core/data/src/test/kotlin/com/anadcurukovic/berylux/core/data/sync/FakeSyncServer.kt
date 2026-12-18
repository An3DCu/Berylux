package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.model.OutgoingChange
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.model.PushedChange
import com.anadcurukovic.berylux.core.network.SyncServer
import com.anadcurukovic.berylux.core.network.encodePush
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The server, played by the test. Pushes are kept as sent. An answer not set by the test changes
 * every change of a push, and a pull not set brings nothing new.
 */
internal class FakeSyncServer(account: String? = ACCOUNT) : SyncServer {
    private val signedIn = MutableStateFlow(account)
    override val accounts: StateFlow<String?> = signedIn

    /** Every push body, in the order sent. */
    val pushed = mutableListOf<String>()

    /** Every cursor a pull started from. */
    val pulledAfter = mutableListOf<Long>()

    val pushAnswers = ArrayDeque<(String) -> PushAnswer>()
    val pullAnswers = ArrayDeque<(Long) -> PullAnswer>()

    fun signOut() {
        signedIn.value = null
    }

    fun signIn(account: String) {
        signedIn.value = account
    }

    override fun encode(key: String, changes: List<OutgoingChange>): String = encodePush(key, changes)

    override suspend fun push(body: String): PushAnswer {
        pushed += body
        return pushAnswers.removeFirstOrNull()?.invoke(body) ?: allChanged(body)
    }

    override suspend fun pull(after: Long): PullAnswer {
        pulledAfter += after
        return pullAnswers.removeFirstOrNull()?.invoke(after)
            ?: PullAnswer.Page(PullPage(emptyList(), after, more = false, lux = null))
    }

    override suspend fun account(): String? = signedIn.value

    companion object {
        const val ACCOUNT = "11111111-1111-4111-8111-111111111111"

        /** How many changes a body carries: each has one `"kind"`. */
        fun count(body: String): Int = Regex("\"kind\"").findAll(body).count()

        fun allChanged(body: String) =
            PushAnswer.Answered(List(count(body)) { PushedChange(it, PushedChange.Outcome.CHANGED) })
    }
}
