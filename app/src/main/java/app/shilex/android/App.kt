package app.shilex.android

import android.app.Application
import app.shilex.android.orb.FloatingOrb

/**
 * Starts the diagnostic log file before any screen, service or receiver runs, and brings the
 * floating orb back whenever the process starts (after an update, a kill or a reboot, Android
 * restarts phone control and notification access, which starts the process).
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.start(DiagFile(filesDir))
        app.shilex.android.crash.CrashReporter.install(this)
        app.shilex.android.crash.CrashReporter.sendPending(this)
        runCatching { app.shilex.android.data.Sealed.migrate(this) }
        // Several quick restarts after a crash: do only what is needed until the app has stayed up for a minute.
        val safeMode = runCatching { app.shilex.android.selfhealth.SafeStart.onStart(this) }.getOrDefault(false)
        if (!safeMode) {
            FloatingOrb.sync(this)
            // Sync is optional and runs off the main thread; with no server or no internet it quietly does nothing.
            Thread { runCatching { app.shilex.android.sync.SyncRunner.syncNow(this) } }.start()
            // Ads and billing (Play build) and statistics: failures here never stop anything else.
            runCatching { app.shilex.android.store.Store.start(this) }
            runCatching { app.shilex.android.data.UsageStats.applyConsent(this) }
        }
        // After an update: check the new build against known answers and record whether it is healthy.
        Thread { runCatching { app.shilex.android.selfhealth.SafeUpdate.afterStart(this) } }.start()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { app.shilex.android.selfhealth.SafeStart.stable(this) } }, 60_000)
    }
}
