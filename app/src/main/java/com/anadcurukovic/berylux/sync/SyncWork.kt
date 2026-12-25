package com.anadcurukovic.berylux.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anadcurukovic.berylux.core.data.sync.SyncRun
import com.anadcurukovic.berylux.core.data.sync.SyncRuns
import com.anadcurukovic.berylux.core.data.sync.Syncer
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject

/**
 * One sync. A pause the server asks for books the next one after it. A change made too late for
 * this one does too. Its own booking was dropped while this one was going.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val runs: SyncRuns,
    private val scheduler: SyncScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (val run = runs.sync()) {
        SyncRun.Done -> {
            if (runs.changesLeft()) scheduler.afterThis(SyncScheduler.AFTER_A_CHANGE)
            Result.success()
        }
        SyncRun.Stopped -> Result.success()
        SyncRun.Retry -> Result.retry()
        is SyncRun.Wait -> {
            scheduler.afterThis(Duration.ofSeconds(run.seconds))
            Result.success()
        }
    }
}

/**
 * Hands syncs to WorkManager, each waiting for a connection. One sync is booked at a time. A
 * booking made while one waits or runs is dropped. The run takes every change made before its
 * pull, and goes round again for one made during it. For one made later, it books the next run. A
 * retry's backoff and a 429's wait stay booked. No expedited work: that needs a foreground
 * service, which the app doesn't use. A build without a server books none.
 */
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    accounts: AccountRepository,
) {
    private val serverThere = accounts.available
    private val work: WorkManager get() = WorkManager.getInstance(context)

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** A few seconds after a change: changes made together go together. */
    fun soon() {
        if (serverThere) work.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request(AFTER_A_CHANGE))
    }

    /** When the app opens. */
    fun now() {
        if (serverThere) work.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request(Duration.ZERO))
    }

    /** From the worker itself: after the pause the server asked for, or for a change made too late. */
    fun afterThis(wait: Duration) = work.enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request(wait))

    /** Every six hours, while the app is closed too. */
    fun everySixHours() {
        if (!serverThere) return
        work.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofHours(EVERY_HOURS)).setConstraints(online).build(),
        )
    }

    private fun request(delay: Duration): OneTimeWorkRequest = OneTimeWorkRequestBuilder<SyncWorker>()
        .setInitialDelay(delay)
        .setConstraints(online)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)
        .build()

    companion object {
        const val NAME = "sync"
        const val PERIODIC = "sync_every_six_hours"
        private const val EVERY_HOURS = 6L
        val AFTER_A_CHANGE: Duration = Duration.ofSeconds(5)
        private val BACKOFF: Duration = Duration.ofSeconds(30)
    }
}

/**
 * While the app runs: books the six-hourly sync, one a few seconds after each change this phone
 * makes, and one at once when the signed-in account comes to own the phone's ids, as at register.
 */
class SyncTriggers @Inject constructor(
    private val syncer: Syncer,
    private val scheduler: SyncScheduler,
) {
    suspend fun run() = coroutineScope {
        scheduler.everySixHours()
        // The account at start isn't a change. Opening the app syncs anyway.
        launch { syncer.syncingAccount.drop(1).filterNotNull().collect { scheduler.now() } }
        syncer.newChanges.collect { scheduler.soon() }
    }
}
