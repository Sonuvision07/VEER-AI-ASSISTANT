package app.shilex.android.update

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** A newer VEER Jarvis build published on this repository's GitHub releases. */
data class Update(val code: Long, val url: String, val size: Long, val sha256: String?)

/** Reading GitHub's release list and checking the downloaded file. Plain Kotlin, unit tested. */
object Releases {
    private const val REPO = "Sonuvision07/VEER-AI-ASSISTANT"
    const val API = "https://api.github.com/repos/$REPO/releases?per_page=100"
    const val APK_NAME = "VEER-Jarvis.apk"
    private const val DOWNLOADS = "https://github.com/$REPO/releases/download/"

    /** Written by the "VEER Jarvis APK" workflow; other releases in the repository are ignored. */
    private val TAG = Regex("""jarvis-v(\d{1,9})""")

    /** The newest usable build above [installed], or null. Throws if [json] isn't a release list. */
    fun newest(json: String, installed: Long): Update? {
        val list = JSONArray(json)
        return (0 until list.length())
            .mapNotNull { parse(list.getJSONObject(it)) }
            .filter { it.code > installed }
            .maxByOrNull { it.code }
    }

    private fun parse(release: JSONObject): Update? {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val code = TAG.matchEntire(release.optString("tag_name"))?.groupValues?.get(1)?.toLong() ?: return null
        val assets = release.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name") == APK_NAME } ?: return null
        val url = apk.optString("browser_download_url")
        val size = apk.optLong("size")
        if (!url.startsWith(DOWNLOADS) || size <= 0) return null
        val sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        return Update(code, url, size, sha256)
    }

    /**
     * Copies the APK, failing unless it is exactly the published size (and SHA-256, when GitHub
     * gives one). [progress] gets each new whole percentage.
     */
    fun copy(input: InputStream, output: OutputStream, update: Update, progress: (Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        var shown = -1
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            copied += read
            if (copied > update.size) break
            output.write(buffer, 0, read)
            digest.update(buffer, 0, read)
            val percent = (copied * 100 / update.size).toInt()
            if (percent != shown) {
                shown = percent
                progress(percent)
            }
        }
        if (copied != update.size) throw IOException("The download was incomplete or the wrong size.")
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (update.sha256 != null && !actual.equals(update.sha256, ignoreCase = true)) {
            throw IOException("The downloaded file doesn't match the published one.")
        }
    }
}


/** When the app may download an update on its own. Pure, so it is unit-tested. */
object AutoUpdate {
    /** Only with the user's switch on, the "install unknown apps" permission granted, and no mobile data. */
    fun shouldDownload(autoOn: Boolean, canInstall: Boolean, metered: Boolean): Boolean = autoOn && canInstall && !metered

    /** The phone looks for a new build by itself this often, even when the app is closed. */
    const val BACKGROUND_EVERY_MS = 6 * 60 * 60 * 1000L

    /** A background look only when the user left "update by itself" on. */
    fun shouldCheckInBackground(autoOn: Boolean): Boolean = autoOn

    fun foundText(update: Update) = "Build ${update.code} is available. Open the app on Wi-Fi to get it."

    fun notificationText(update: Update) = "Build ${update.code} is downloaded. Tap to install; your data stays."
}
