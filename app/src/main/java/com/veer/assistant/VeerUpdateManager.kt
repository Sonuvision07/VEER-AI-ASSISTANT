package com.veer.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Releases based updater. Android always asks the user to confirm APK installation.
 * Release APKs must be signed with the same certificate as the installed VEER app.
 */
data class VeerUpdateInfo(
    val versionName: String,
    val downloadUrl: String,
    val sha256: String?
)

object VeerUpdateManager {
    private const val RELEASE_API =
        "https://api.github.com/repos/Sonuvision07/VEER-AI-ASSISTANT/releases/latest"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    suspend fun checkLatest(): VeerUpdateInfo? = withContext(Dispatchers.IO) {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "VEER-Android-Updater")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Update check failed (HTTP ${connection.responseCode})")
            }
            val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val tag = release.optString("tag_name").removePrefix("v").removePrefix("V")
            if (tag.isBlank() || compareVersions(tag, BuildConfig.VERSION_NAME) <= 0) return@withContext null

            val assets = release.optJSONArray("assets") ?: return@withContext null
            var apk: JSONObject? = null
            for (index in 0 until assets.length()) {
                val candidate = assets.optJSONObject(index) ?: continue
                if (candidate.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apk = candidate
                    break
                }
            }
            val asset = apk ?: return@withContext null
            val downloadUrl = asset.optString("browser_download_url")
            val uri = Uri.parse(downloadUrl)
            if (uri.scheme != "https" || uri.host.isNullOrBlank()) {
                throw IllegalStateException("Release APK URL is not a secure HTTPS URL")
            }
            val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                ?.removePrefix("sha256:")?.lowercase()
            VeerUpdateInfo(tag, downloadUrl, digest)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun downloadAndPromptInstall(context: Context, update: VeerUpdateInfo): String =
        withContext(Dispatchers.IO) {
            val connection = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VEER-Android-Updater")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("APK download failed (HTTP ${connection.responseCode})")
                }
                val directory = File(context.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(directory, "veer-update.apk")
                connection.inputStream.use { input ->
                    apkFile.outputStream().use { output -> input.copyTo(output) }
                }
                if (!apkFile.isFile || apkFile.length() == 0L) {
                    apkFile.delete()
                    throw IllegalStateException("Downloaded APK is empty")
                }
                update.sha256?.let { expected ->
                    val actual = MessageDigest.getInstance("SHA-256")
                        .digest(apkFile.readBytes())
                        .joinToString("") { "%02x".format(it) }
                    if (!actual.equals(expected, ignoreCase = true)) {
                        apkFile.delete()
                        throw SecurityException("APK SHA-256 verification failed")
                    }
                }

                withContext(Dispatchers.Main) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        !context.packageManager.canRequestPackageInstalls()
                    ) {
                        val settingsIntent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(settingsIntent)
                        "APK downloaded. Allow VEER to install updates, then tap Update again."
                    } else {
                        val apkUri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            apkFile
                        )
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(apkUri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(installIntent)
                        "Update downloaded. Confirm Install in Android's installer."
                    }
                }
            } finally {
                connection.disconnect()
            }
        }

    private fun compareVersions(left: String, right: String): Int {
        fun parts(value: String): List<Int> = value
            .substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
        val a = parts(left)
        val b = parts(right)
        for (index in 0 until maxOf(a.size, b.size)) {
            val comparison = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
            if (comparison != 0) return comparison
        }
        return 0
    }
}
