package app.shilex.android.crash

import android.content.Context
import android.os.Build
import app.shilex.android.BuildConfig
import app.shilex.android.Diag
import app.shilex.android.DiagFile
import app.shilex.android.telegram.TelegramBot
import app.shilex.android.telegram.TelegramStore
import java.io.File
import kotlin.concurrent.thread

/**
 * Remembers a crash on the phone (always, private), and, only if the user turned it on and paired the
 * bot, sends a short report to their own Telegram chat the next time the app starts.
 */
object CrashReporter {
    private const val FILE = "crash.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val log = File(app.filesDir, DiagFile.NAME).takeIf { it.exists() }?.readText()?.takeLast(8_000).orEmpty()
                File(app.filesDir, FILE).writeText(
                    CrashRules.report(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT, "${Build.MANUFACTURER} ${Build.MODEL}", t.name, e, log),
                )
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** Sends the saved report if allowed; the file is removed either way once it was dealt with. */
    fun sendPending(context: Context) {
        val app = context.applicationContext
        val file = File(app.filesDir, FILE)
        if (!file.exists()) return
        thread(name = "crash-report") {
            try {
                val store = TelegramStore(app)
                val token = store.token
                val owner = store.ringOwner
                if (!store.crashReport || token == null || owner == 0L) return@thread // keep it for later
                TelegramBot(token).sendMessage(owner, file.readText())
                file.delete()
                Diag.i("crash: report sent")
            } catch (e: Exception) {
                Diag.w("crash: report not sent (${Diag.clean(e.message)})")
            }
        }
    }

    fun pending(context: Context): Boolean = File(context.filesDir, FILE).exists()
}
