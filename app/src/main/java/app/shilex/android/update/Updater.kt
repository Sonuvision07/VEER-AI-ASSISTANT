package app.shilex.android.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import app.shilex.android.BuildConfig
import app.shilex.android.Diag
import app.shilex.android.selfhealth.SafeUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val update: Update) : UpdateState
    data class Downloading(val update: Update, val percent: Int) : UpdateState
    data object Installing : UpdateState

    /** Android wants the user's OK: [screen] is its own install prompt. */
    data class Confirm(val screen: Intent) : UpdateState

    /** [update] is set when a found build failed to install, so it can be tried again. */
    data class Failed(val message: String, val update: Update? = null) : UpdateState
}

/**
 * Updates the app in place from GitHub releases (github build only). Android replaces the app
 * only if the new file is signed with the same key, so data, the saved API key and permissions
 * stay. Nothing is installed until the user taps Update.
 */
object Updater {
    private const val CHECK_EVERY_MS = 30 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = mutable.asStateFlow()
    private val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
    private var checkedAt: Long? = null
    private var installing: Update? = null

    /** The install session this app started last; answers about any other session are old news. */
    @Volatile private var session = -1

    fun isCurrent(id: Int) = id == session

    @Volatile private var appContext: Context? = null

    private fun prefs(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** "Update by itself" (default on): download a new build as soon as it is found, on Wi-Fi. */
    fun autoOn(context: Context) = prefs(context).getBoolean("auto", true)

    fun setAuto(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("auto", on).apply()
        scheduleBackground(context)
    }

    private fun backgroundIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 7701, Intent(context, UpdateCheckReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Arms (or cancels) the next look for a new build, so it happens even when the app is closed. */
    fun scheduleBackground(context: Context) {
        if (!BuildConfig.SELF_UPDATE) return
        val app = context.applicationContext
        val alarms = app.getSystemService(android.app.AlarmManager::class.java)
        if (!AutoUpdate.shouldCheckInBackground(autoOn(app))) {
            alarms.cancel(backgroundIntent(app))
            return
        }
        alarms.setAndAllowWhileIdle(
            android.app.AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + AutoUpdate.BACKGROUND_EVERY_MS,
            backgroundIntent(app),
        )
    }

    /** The alarm went off: look, download on Wi-Fi if found, then arm the next look. Blocking, off the main thread. */
    internal fun backgroundCheck(context: Context) {
        val app = context.applicationContext
        appContext = app
        scheduleBackground(app)
        if (!BuildConfig.SELF_UPDATE || !autoOn(app)) return
        check(fromBackground = true)
        // The check runs on its own thread; wait (briefly) so a quick download isn't cut off.
        val end = SystemClock.elapsedRealtime() + 50_000
        while (SystemClock.elapsedRealtime() < end) {
            val s = mutable.value
            if (s !is UpdateState.Checking && s !is UpdateState.Downloading) break
            Thread.sleep(500)
        }
    }


    /** Called when the app comes to the front; asks GitHub at most every half hour. */
    fun checkIfDue(context: Context) {
        appContext = context.applicationContext
        scheduleBackground(context)
        val last = checkedAt
        if (last == null || SystemClock.elapsedRealtime() - last >= CHECK_EVERY_MS) check()
    }

    @Synchronized
    fun check(fromBackground: Boolean = false) {
        if (!BuildConfig.SELF_UPDATE) return
        val now = mutable.value
        if (now !is UpdateState.Idle && now !is UpdateState.UpToDate && now !is UpdateState.Failed) return
        checkedAt = SystemClock.elapsedRealtime()
        mutable.value = UpdateState.Checking
        scope.launch {
            mutable.value = try {
                val request = Request.Builder().url(Releases.API).header("Accept", "application/vnd.github+json").build()
                val body = http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("GitHub answered HTTP ${response.code}")
                    response.body?.string().orEmpty()
                }
                val found = Releases.newest(body, BuildConfig.VERSION_CODE.toLong())
                if (found == null) UpdateState.UpToDate else UpdateState.Available(found).also {
                    if (!autoDownload(found) && fromBackground) notifyFound(found)
                }
            } catch (e: Exception) {
                Diag.w("update: check failed (${Diag.clean(e.message)})")
                UpdateState.Failed("Couldn't check for updates. Check the internet and try again.")
            }
        }
    }

    /** Starts the download by itself when the user allowed that and the phone is on Wi-Fi. */
    private fun autoDownload(update: Update): Boolean {
        val app = appContext ?: return false
        val connectivity = app.getSystemService(android.net.ConnectivityManager::class.java)
        val metered = connectivity.isActiveNetworkMetered
        if (AutoUpdate.shouldDownload(autoOn(app), app.packageManager.canRequestPackageInstalls(), metered)) {
            Diag.i("update: downloading build ${update.code} by itself")
            install(app, update)
            return true
        }
        return false
    }

    /** Tells the user a build was found when it could not be downloaded in the background (mobile data, no permission). */
    private fun notifyFound(update: Update) {
        val app = appContext ?: return
        runCatching {
            val manager = app.getSystemService(android.app.NotificationManager::class.java)
            manager.createNotificationChannel(
                android.app.NotificationChannel("update", "App update", android.app.NotificationManager.IMPORTANCE_HIGH),
            )
            val open = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
            val tap = PendingIntent.getActivity(app, 7702, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = androidx.core.app.NotificationCompat.Builder(app, "update")
                .setSmallIcon(app.resources.getIdentifier("ic_notification", "drawable", app.packageName))
                .setContentTitle("VEER Jarvis update")
                .setContentText(AutoUpdate.foundText(update))
                .setContentIntent(tap).setAutoCancel(true).build()
            manager.notify(7702, n)
        }
    }

    /** Downloads [update] and hands it to Android's installer. */
    @Synchronized
    fun install(context: Context, update: Update) {
        if (!BuildConfig.SELF_UPDATE) return
        val now = mutable.value
        if (now !is UpdateState.Available && now !is UpdateState.Failed) return
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            // One-time switch in Android's settings; the user comes back and taps Update again.
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        installing = update
        mutable.value = UpdateState.Downloading(update, 0)
        scope.launch {
            runCatching { SafeUpdate.beforeInstall(app) } // data snapshot first, so a bad build can be rolled back
            try {
                downloadAndCommit(app, update)
            } catch (e: Exception) {
                Diag.w("update: install failed (${Diag.clean(e.message)})")
                mutable.value = UpdateState.Failed(e.message ?: "The download failed.", update)
            }
        }
    }

    private fun downloadAndCommit(app: Context, update: Update) {
        val installer = app.packageManager.packageInstaller
        // Leftovers from an earlier try that was cancelled or interrupted.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(update.size)
            // Android 12+ may then update without asking again; otherwise it shows its prompt.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            // Android 14+: this app becomes the update owner, so later updates can install without asking.
            if (Build.VERSION.SDK_INT >= 34) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        session = id
        try {
            installer.openSession(id).use { session ->
                http.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("The download failed (HTTP ${response.code}).")
                    val body = response.body ?: throw IOException("The download was empty.")
                    session.openWrite("base.apk", 0, update.size).use { out ->
                        Releases.copy(body.byteStream(), out, update) { mutable.value = UpdateState.Downloading(update, it) }
                        session.fsync(out)
                    }
                }
                // Mutable: Android adds the result to this intent.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java), flags)
                // Set before commit, so a quick answer from Android isn't overwritten.
                mutable.value = UpdateState.Installing
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    fun needsConfirm(screen: Intent) {
        mutable.value = UpdateState.Confirm(screen)
        notifyReady(screen)
    }

    /** A notification so the one tap is possible even when the app is closed. */
    private fun notifyReady(screen: Intent) {
        val app = appContext ?: return
        val update = installing ?: return
        runCatching {
            val manager = app.getSystemService(android.app.NotificationManager::class.java)
            manager.createNotificationChannel(
                android.app.NotificationChannel("update", "App update", android.app.NotificationManager.IMPORTANCE_HIGH),
            )
            val tap = PendingIntent.getActivity(app, 7700, screen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = androidx.core.app.NotificationCompat.Builder(app, "update")
                .setSmallIcon(app.resources.getIdentifier("ic_notification", "drawable", app.packageName))
                .setContentTitle("VEER Jarvis update ready")
                .setContentText(AutoUpdate.notificationText(update))
                .setContentIntent(tap).setAutoCancel(true).build()
            manager.notify(7700, n)
        }
    }

    fun installed() {
        mutable.value = UpdateState.UpToDate
        runCatching { appContext?.getSystemService(android.app.NotificationManager::class.java)?.cancel(7700) }
    }

    fun installFailed(status: Int, reason: String? = null) {
        mutable.value = UpdateState.Failed(
            when (status) {
                PackageInstaller.STATUS_FAILURE_ABORTED ->
                    "Android stopped the update. If you didn't cancel it, close other floating bubbles or overlays and try again, or tap Browser."
                PackageInstaller.STATUS_FAILURE_INVALID -> "Android says the downloaded file is not a valid app."
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free space on the phone."
                PackageInstaller.STATUS_FAILURE_BLOCKED -> "The phone blocked the update (check Play Protect)."
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
                -> "Android refused it: this build has a different signing key or doesn't fit this phone."
                else -> "Android couldn't install it (code $status)."
            } + (reason?.takeIf { it.isNotBlank() }?.let { " Android said: ${it.take(160)}" } ?: ""),
            installing,
        )
    }
}
