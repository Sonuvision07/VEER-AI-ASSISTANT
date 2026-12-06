package app.shilex.android.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/** The six-hourly alarm (and the phone starting up): look for a new build even when the app is closed. */
class UpdateCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Updater.scheduleBackground(app)
            return
        }
        val result = goAsync()
        thread {
            try {
                Updater.backgroundCheck(app)
            } finally {
                result.finish()
            }
        }
    }
}
