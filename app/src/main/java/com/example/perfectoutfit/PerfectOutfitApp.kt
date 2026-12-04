package com.example.perfectoutfit

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.perfectoutfit.feature.backup.DriveBackup
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

@HiltAndroidApp
class PerfectOutfitApp : PerfectOutfitBaseApp() {

    @Inject lateinit var driveBackup: DriveBackup

    override fun onCreate() {
        super.onCreate()
        // Here, not in the base class: Hilt test applications have no component yet in onCreate.
        driveBackup.ensureScheduled()
    }
}

/**
 * Everything the app class does besides being the Hilt root, shared with the androidTest
 * application (`@CustomTestApplication` builds on it). Hilt test applications can't have
 * `@Inject` fields, so the worker factory comes through an entry point.
 */
open class PerfectOutfitBaseApp : Application(), Configuration.Provider {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerFactoryEntryPoint {
        fun workerFactory(): HiltWorkerFactory
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                EntryPointAccessors.fromApplication(this, WorkerFactoryEntryPoint::class.java).workerFactory()
            )
            .build()
}
