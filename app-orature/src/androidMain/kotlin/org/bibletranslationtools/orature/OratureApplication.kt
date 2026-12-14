package org.bibletranslationtools.orature

import android.app.Application
import org.bibletranslationtools.orature.crash.GithubCrashReportUploader
import org.bibletranslationtools.orature.crash.OratureCrashReporter
import org.bibletranslationtools.orature.crash.SentryCrashReporter
import org.bibletranslationtools.orature.di.oratureDirectoryProviderModule
import org.bibletranslationtools.orature.di.oratureViewModelModule
import org.bibletranslationtools.otter.common.api.persistence.IAppDirectories
import org.bibletranslationtools.otter.common.utils.UnhandledErrors
import org.bibletranslationtools.shared.di.koin.sharedAndroidModules
import org.bibletranslationtools.shared.logging.logFailure
import org.bibletranslationtools.shared.di.koin.sharedCommonModules
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import java.io.File
import kotlin.system.exitProcess

class OratureApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val koin = startKoin {
            androidLogger()
            androidContext(this@OratureApplication)
            modules(
                sharedCommonModules + sharedAndroidModules + oratureDirectoryProviderModule +
                    oratureViewModelModule
            )
        }.koin

        // An error nothing is waiting for goes to UnhandledErrors, whose default hands it to the
        // thread's uncaught-exception handler, which kills the process. (It replaced RxJava's
        // global handler, which once turned a disposed init subscription into a fatal
        // `UndeliverableException: RuntimeException: InterruptedException` rather than a log line.)
        // Losing an error nobody can consume is not worth a crash, so log it and carry on. Errors
        // that something does wait for are unaffected and reach it as normal.
        UnhandledErrors.handler = { e ->
            logFailure(this, "an error nothing was waiting for", e)
        }

        // Global crash handler (JVM: OtterExceptionHandler). No separate window on Android, so the
        // root composable shows the crash screen; close = quit the process.
        val directoryProvider = koin.get<IAppDirectories>()
        OratureCrashReporter.install(
            uploaders = listOfNotNull(
                GithubCrashReportUploader.fromClasspath(),
                SentryCrashReporter.fromClasspath()
            ),
            logProvider = {
                runCatching { File(directoryProvider.logsDirectory, "orature.log").readText() }.getOrNull()
            },
            closeApp = { exitProcess(1) }
        )
    }
}
