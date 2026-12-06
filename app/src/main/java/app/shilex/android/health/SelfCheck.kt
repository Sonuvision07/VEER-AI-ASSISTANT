package app.shilex.android.health

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.shilex.android.DiagFile
import app.shilex.android.agent.MissionRunner
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import java.io.File

/** Looks at the app's own state: keys (only whether they exist), permissions, log warnings. Blocking. */
object SelfCheck {
    fun run(context: Context): String {
        val vault = KeyVault(context)
        val geminiKey = vault.read(KeyVault.GEMINI_KEY) != null
        val works = if (geminiKey) runCatching { GeminiText(vault).ask("Reply with the single word: ok").isNotBlank() }.getOrDefault(false) else null
        val log = runCatching {
            File(context.filesDir, DiagFile.NAME).takeIf { it.exists() }?.readText().orEmpty()
        }.getOrDefault("")
        val warnings = HealthRules.warnings(log)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val facts = Facts(
            geminiKey = geminiKey,
            geminiWorks = works,
            elevenKey = vault.read(KeyVault.ELEVEN_KEY) != null,
            backupKey = vault.read(KeyVault.BACKUP_KEY) != null,
            pcLink = vault.read(KeyVault.PC_URL) != null,
            mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            notifications = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
            batteryExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
            exactAlarms = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S || alarms.canScheduleExactAlarms(),
            warnings = warnings.size,
            lastWarning = warnings.lastOrNull().orEmpty(),
            missionsRunning = MissionRunner(context).all().count { it.active },
        )
        return HealthRules.report(facts)
    }
}
