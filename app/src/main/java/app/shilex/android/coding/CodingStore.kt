package app.shilex.android.coding

import android.content.Context
import app.shilex.android.data.KeyVault

/** The GitHub token (encrypted in the Keystore vault) and which repo the apps go to. */
class CodingStore(context: Context) {
    private val prefs = context.getSharedPreferences("coding", Context.MODE_PRIVATE)
    private val vault = KeyVault(context)

    var token: String?
        get() = vault.read(TOKEN)
        set(v) = if (v.isNullOrBlank()) vault.remove(TOKEN) else vault.write(TOKEN, v.trim())

    /** "owner/name" */
    var repo: String
        get() = prefs.getString("repo", "").orEmpty()
        set(v) = prefs.edit().putString("repo", v.trim().removePrefix("https://github.com/").trim('/')).apply()

    val ready: Boolean get() = token != null && Regex("^[\\w.-]+/[\\w.-]+$").matches(repo)

    fun api(): GitHubApi = GitHubApi(token ?: throw CodingException("No GitHub token yet"), repo)

    companion object {
        private const val TOKEN = "github_token"
    }
}
