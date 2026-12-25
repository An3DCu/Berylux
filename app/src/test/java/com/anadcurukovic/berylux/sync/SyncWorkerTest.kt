package com.anadcurukovic.berylux.sync

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.anadcurukovic.berylux.core.data.sync.SyncRun
import com.anadcurukovic.berylux.core.data.sync.SyncRuns
import com.anadcurukovic.berylux.core.testing.FakeAccountRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The job on its own: what it books after each way a sync can end. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SyncWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Ends(private val run: SyncRun, private val left: Boolean) : SyncRuns {
        override suspend fun sync() = run
        override suspend fun changesLeft() = left
    }

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    private fun runJob(run: SyncRun, left: Boolean): ListenableWorker.Result {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ) = SyncWorker(
                appContext,
                workerParameters,
                Ends(run, left),
                SyncScheduler(appContext, FakeAccountRepository()),
            )
        }
        return runBlocking {
            TestListenableWorkerBuilder<SyncWorker>(context).setWorkerFactory(factory).build().doWork()
        }
    }

    private fun bookedDelays(): List<Long> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(SyncScheduler.NAME).get()
            .filter { it.state == WorkInfo.State.ENQUEUED }
            .map { it.initialDelayMillis }

    @Test
    fun `a sync that ends with newer changes waiting books another, 5 seconds later`() {
        assertThat(runJob(SyncRun.Done, left = true)).isEqualTo(ListenableWorker.Result.success())
        assertThat(bookedDelays()).containsExactly(5_000L)
    }

    @Test
    fun `a sync with nothing left books none`() {
        assertThat(runJob(SyncRun.Done, left = false)).isEqualTo(ListenableWorker.Result.success())
        assertThat(bookedDelays()).isEmpty()
    }

    @Test
    fun `a pause the server asks for is the only wait booked, and a retry or a sign-out books none`() {
        assertThat(runJob(SyncRun.Wait(90), left = true)).isEqualTo(ListenableWorker.Result.success())
        assertThat(bookedDelays()).containsExactly(90_000L)

        WorkManager.getInstance(context).cancelUniqueWork(SyncScheduler.NAME).result.get()
        assertThat(runJob(SyncRun.Retry, left = true)).isEqualTo(ListenableWorker.Result.retry())
        assertThat(runJob(SyncRun.Stopped, left = true)).isEqualTo(ListenableWorker.Result.success())
        assertThat(bookedDelays()).isEmpty()
    }
}
