package app.shilex.android.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.shilex.android.Diag

/** Android's answers about an update this app started (declared in the github manifest only). */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        // An older session being cleaned up reports "aborted" too; it must not spoil the current one.
        if (!Updater.isCurrent(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))) {
            Diag.i("update: ignored an answer about an older session")
            return
        }
        val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Diag.i("update: installer status $status ${Diag.clean(reason)}")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val screen = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (screen != null) Updater.needsConfirm(screen) else Updater.installFailed(status)
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installed()
            else -> Updater.installFailed(status, reason)
        }
    }
}
