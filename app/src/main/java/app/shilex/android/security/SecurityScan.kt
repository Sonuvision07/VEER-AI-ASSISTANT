package app.shilex.android.security

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.time.LocalDate

/** Reads what the check-up needs from this phone. Everything stays on the phone. */
object SecurityScan {
    private val SENSITIVE = mapOf(
        Manifest.permission.READ_SMS to SecurityReport.SMS,
        Manifest.permission.RECEIVE_SMS to SecurityReport.SMS,
        Manifest.permission.READ_CALL_LOG to SecurityReport.CALLS,
        Manifest.permission.READ_CONTACTS to SecurityReport.CONTACTS,
        Manifest.permission.RECORD_AUDIO to SecurityReport.MIC,
        Manifest.permission.CAMERA to SecurityReport.CAMERA,
        Manifest.permission.ACCESS_FINE_LOCATION to SecurityReport.LOCATION,
        Manifest.permission.SYSTEM_ALERT_WINDOW to SecurityReport.OVERLAY,
        Manifest.permission.REQUEST_INSTALL_PACKAGES to SecurityReport.INSTALL,
    )

    fun run(context: Context): String {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val packages = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
        val apps = packages.filter { it != context.packageName }.mapNotNull { pkg ->
            runCatching {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
                val app = info.applicationInfo ?: return@runCatching null
                if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@runCatching null
                val requested = info.requestedPermissions ?: return@runCatching null
                val flags = info.requestedPermissionsFlags ?: return@runCatching null
                val granted = requested.indices.filter { flags[it] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
                    .mapNotNull { SENSITIVE[requested[it]] }.toSet()
                val installer = if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
                AppAccess(app.loadLabel(pm).toString(), installer != "com.android.vending", granted)
            }.getOrNull()
        }
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val accessibility = enabled.split(':').filter { it.isNotBlank() }.map { it.substringBefore('/') }
            .filter { it != context.packageName }.distinct().map { pkg ->
                runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)
            }
        val patch = runCatching { LocalDate.parse(Build.VERSION.SECURITY_PATCH) }.getOrNull()
        val adb = Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
        return SecurityReport.build(SecurityReport.Settings(secure, adb, patch, accessibility, apps, LocalDate.now()))
    }
}
