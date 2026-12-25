package com.anadcurukovic.berylux.core.data.sync

import com.anadcurukovic.berylux.core.database.dao.Settlement
import com.anadcurukovic.berylux.core.database.dao.SyncDao
import com.anadcurukovic.berylux.core.database.entity.OutboxEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchEntity
import com.anadcurukovic.berylux.core.database.entity.SyncBatchRowEntity
import com.anadcurukovic.berylux.core.datastore.SettingsDataSource
import com.anadcurukovic.berylux.core.domain.repository.TimeSource
import com.anadcurukovic.berylux.core.model.OutgoingChange
import com.anadcurukovic.berylux.core.model.PullAnswer
import com.anadcurukovic.berylux.core.model.PullPage
import com.anadcurukovic.berylux.core.model.PushAnswer
import com.anadcurukovic.berylux.core.model.PushedChange
import com.anadcurukovic.berylux.core.network.SyncServer
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** How a sync run ended. */
sealed interface SyncRun {
    /** Everything that could go went, and the pull caught up. */
    data object Done : SyncRun

    /** No connection, or the server had trouble: try again later. */
    data object Retry : SyncRun

    /** The server asked for a pause of [seconds]. */
    data class Wait(val seconds: Long) : SyncRun

    /** Nothing to do: signed out, or signed in to an account that doesn't own this phone's ids. */
    data object Stopped : SyncRun
}

/** What the sync job needs of a sync. */
interface SyncRuns {
    suspend fun sync(): SyncRun

    /** Whether a change newer than the last push waits. One the server held back is older. */
    suspend fun changesLeft(): Boolean
}

/**
 * One sync: this phone's changes go up, then the account's changes come down. Only for the
 * account the phone's ids belong to. One run at a time.
 *
 * A batch is frozen before it's sent: its key and exact body are kept until the server answers.
 * Sent again after a lost connection or a closed app, it can't count twice. A change refused for a
 * time ahead of the server's clock waits for the next run, under a new key. Any other refusal is
 * parked: it isn't sent again until the thing changes.
 */
@Singleton
class Syncer @Inject internal constructor(
    private val server: SyncServer,
    private val sync: SyncDao,
    private val settings: SettingsDataSource,
    private val changes: OutgoingChanges,
    private val pages: PageApplier,
    private val time: TimeSource,
) : SyncRuns {
    private val lock = Mutex()

    /** Each change this phone makes, as its number in the outbox. */
    val newChanges: Flow<Long> = risesOf(sync.observeLatestSeq())

    /** The signed-in account, once it owns this phone's ids. Null for a guest or another account. */
    val syncingAccount: Flow<String?> =
        combine(server.accounts, sync.observeOwner()) { account, owner -> account?.takeIf { it == owner } }
            .distinctUntilChanged()

    /**
     * Pushes, then pulls. A change made during the pull goes in another round, up to
     * [MAX_ROUNDS]: a booking made while a run is going doesn't start another.
     */
    override suspend fun sync(): SyncRun = lock.withLock {
        val account = server.account()
        if (account == null || sync.owner() != account) return@withLock SyncRun.Stopped
        var run: SyncRun
        var rounds = 0
        do {
            run = round(account)
            rounds++
        } while (run == SyncRun.Done && rounds < MAX_ROUNDS && changedSincePush())
        run
    }

    override suspend fun changesLeft(): Boolean = lock.withLock { changedSincePush() }

    private var pushedUpTo: Long? = null

    private suspend fun round(account: String): SyncRun {
        val parts = profileParts(account)
        changes.markSettingsIfChanged(account, parts, time.now())
        val pushed = push(account, parts)
        if (pushed != SyncRun.Done) return pushed
        pushedUpTo = sync.observeLatestSeq().first()
        val pulled = pullAll(account)
        if (pulled == SyncRun.Done) pages.takeServerLuxIfNothingWaits(account)
        return pulled
    }

    /** A row newer than the last push: a change made during the pull. Held and parked rows are older. */
    private suspend fun changedSincePush(): Boolean {
        val upTo = pushedUpTo ?: return sync.toSend().isNotEmpty()
        return sync.toSend().any { it.seq > upTo }
    }

    private suspend fun profileParts(account: String): ProfileParts {
        val row = sync.accountRow(account)
        return ProfileParts(
            settings = settings.settings.first(),
            zone = ProfileParts.zoneOf(time.zone()),
            onLeaderboard = row?.onLeaderboard ?: false,
            serverProfileAt = row?.serverProfileAt,
        )
    }

    private suspend fun push(account: String, parts: ProfileParts): SyncRun {
        // Rows sent in this run aren't sent again in it, whatever the answer: a held change waits for the next run.
        val sentNow = mutableSetOf<Long>()
        var ended: SyncRun? = null
        while (ended == null) {
            val frozen = sync.frozen()?.takeIf { it.account == account }
                ?: run {
                    sync.dropBatch()
                    freezeNext(account, parts, sentNow)
                }
            ended = if (frozen == null) SyncRun.Done else send(frozen, sentNow)
        }
        return ended
    }

    /** Null when the batch is settled and the next one can go. */
    private suspend fun send(frozen: SyncBatchEntity, sentNow: MutableSet<Long>): SyncRun? {
        val rows = sync.frozenRows(frozen.key)
        sentNow += rows.map { it.seq }
        return when (val answer = server.push(frozen.body)) {
            is PushAnswer.Answered -> null.also {
                sync.settle(rows, rows.indices.map { settlementOf(answer.changes, it) })
            }
            PushAnswer.KeyUsed -> null.also { sync.dropBatch() }
            PushAnswer.SignedOut -> SyncRun.Stopped
            is PushAnswer.TooMany -> SyncRun.Wait(answer.waitSeconds)
            PushAnswer.NoConnection, PushAnswer.ServerTrouble -> SyncRun.Retry
        }
    }

    /** The next batch: at most [MAX_CHANGES] changes and [MAX_BYTES] of body. Null when nothing waits. */
    private suspend fun freezeNext(account: String, parts: ProfileParts, sentNow: Set<Long>): SyncBatchEntity? {
        val waiting = sync.toSend()
            .filter { it.seq !in sentNow }
            .sortedWith(compareBy<OutboxEntity>({ changes.order(it) }, { it.seq }))
        val key = UUID.randomUUID().toString()
        val picked = mutableListOf<Pair<OutboxEntity, OutgoingChange>>()
        var body = server.encode(key, emptyList())
        for (row in waiting) {
            val change = changes.changeOf(row, parts)
            if (change == null) {
                sync.forget(row.kind, row.entity)
            } else {
                val longer = server.encode(key, picked.map { it.second } + change)
                if (picked.size == MAX_CHANGES || longer.toByteArray(Charsets.UTF_8).size > MAX_BYTES) break
                picked += row to change
                body = longer
            }
        }
        if (picked.isEmpty()) return null
        val batch = SyncBatchEntity(key = key, account = account, body = body)
        sync.freeze(
            batch,
            picked.mapIndexed { index, (row, _) -> SyncBatchRowEntity(key, index, row.kind, row.entity, row.seq) },
        )
        return batch
    }

    private suspend fun pullAll(account: String): SyncRun {
        var after = sync.cursor(account) ?: 0
        var ended: SyncRun? = null
        while (ended == null) {
            ended = when (val answer = server.pull(after)) {
                is PullAnswer.Page -> {
                    apply(account, answer.page)
                    after = answer.page.cursor
                    SyncRun.Done.takeIf { !answer.page.more }
                }
                PullAnswer.SignedOut -> SyncRun.Stopped
                is PullAnswer.TooMany -> SyncRun.Wait(answer.waitSeconds)
                PullAnswer.NoConnection, PullAnswer.ServerTrouble -> SyncRun.Retry
            }
        }
        return ended
    }

    /**
     * Not cancellable: the page and the start hour it brings are written together. Cut off between
     * them, the moved cursor would never bring the start hour again.
     */
    private suspend fun apply(account: String, page: PullPage) = withContext(NonCancellable) {
        val newer = pages.apply(account, page, time.now())
        // The start hour lives in settings. Taken from the server, it isn't this phone's change to send.
        if (newer != null) {
            settings.scheduleDayStartHour(newer.dayStartHour, newer.nextDayStartHour, newer.nextHourFrom)
            sync.setPushedSettings(account, profileParts(account).settingsLine)
        }
    }

    private companion object {
        const val MAX_CHANGES = 100
        const val MAX_BYTES = 64 * 1024
        const val MAX_ROUNDS = 3
    }
}

/** What becomes of a sent row, by the server's answer to it. */
private fun settlementOf(answers: List<PushedChange>, index: Int): Settlement {
    val answer = answers.firstOrNull { it.index == index } ?: return Settlement.HELD
    return when {
        answer.outcome != PushedChange.Outcome.REFUSED -> Settlement.SENT
        answer.aheadOfServer -> Settlement.HELD
        else -> Settlement.PARKED
    }
}

/**
 * The outbox's newest number each time it rises past every number seen before. The numbers only
 * rise. What waits at start and the outbox emptying after a push aren't changes.
 */
internal fun risesOf(latest: Flow<Long?>): Flow<Long> = flow {
    var highest: Long? = null
    var started = false
    latest.collect { seq ->
        val top = highest
        if (seq != null && (top == null || seq > top)) {
            if (started) emit(seq)
            highest = seq
        }
        started = true
    }
}
