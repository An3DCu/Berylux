package com.anadcurukovic.berylux

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.anadcurukovic.berylux.core.domain.repository.AccountRepository
import com.anadcurukovic.berylux.reminder.ReminderNotice
import com.anadcurukovic.berylux.reminder.ReminderSync
import com.anadcurukovic.berylux.sync.SyncTriggers
import com.anadcurukovic.berylux.widget.WidgetSync
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Hilt builds the app-wide object graph from here: database, settings, repositories. WorkManager
 * starts from here too, with Hilt's factory, which hands the reminder's and the widgets' workers
 * their repositories. The home screen widgets are kept in step from here while the app runs, and
 * a sync is booked after each change. A sign-in left unsettled by a closed app is ended here.
 */
@HiltAndroidApp
class BeryluxApplication : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var reminderNotice: ReminderNotice

    @Inject lateinit var reminderSync: ReminderSync

    @Inject lateinit var widgetSync: WidgetSync

    @Inject lateinit var syncTriggers: SyncTriggers

    @Inject lateinit var accounts: AccountRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        reminderNotice.createChannel()
        scope.launch { reminderSync.run() }
        scope.launch { widgetSync.run() }
        scope.launch { syncTriggers.run() }
        // Once a process: a sign-in this app closed before its file question was settled is ended.
        scope.launch { accounts.dropUnfinishedSignIn() }
    }
}
