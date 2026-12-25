package com.anadcurukovic.berylux

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import androidx.work.testing.WorkManagerTestInitHelper
import dagger.hilt.android.testing.HiltTestApplication

/**
 * Runs instrumented tests in Hilt's test app. A test can inject what the app uses. Opening the app
 * books a sync, and Hilt's test app has no WorkManager to book it with. This gives it the test one,
 * where a job that needs a connection never runs.
 */
class HiltTestRunner : AndroidJUnitRunner() {
    override fun newApplication(classLoader: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(classLoader, HiltTestApplication::class.java.name, context)

    override fun callApplicationOnCreate(app: Application) {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        super.callApplicationOnCreate(app)
    }
}
