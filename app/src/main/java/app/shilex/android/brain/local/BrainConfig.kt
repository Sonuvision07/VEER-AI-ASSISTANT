package app.shilex.android.brain.local

import app.shilex.android.data.KeyVault

/** Where the independent brain lives. Everything is kept in the encrypted vault, the token too. */
object BrainConfig {
    const val MODE = "brain_mode"
    const val LAN = "brain_lan_url"
    const val CLOUD = "brain_cloud_url"
    const val FAST = "brain_fast_model"
    const val REASON = "brain_reason_model"
    const val EMBED = "brain_embed_model"
    const val CODE = "brain_code_model"
    const val TOKEN = "brain_token"
    const val BLOCKED_NOTE = "Live voice needs an external AI, which is off in this brain mode. Type or speak: answers come from your own server."

    fun mode(v: KeyVault) = BrainMode.parse(v.read(MODE))

    fun url(v: KeyVault): String? = (if (mode(v) == BrainMode.Cloud) v.read(CLOUD) else v.read(LAN))?.takeIf { it.isNotBlank() }

    fun configured(v: KeyVault) = url(v) != null

    fun externalBlocked(v: KeyVault) = !LocalRules.externalAllowed(mode(v), configured(v))

    fun fastModel(v: KeyVault) = v.read(FAST)?.takeIf { it.isNotBlank() } ?: LocalRules.DEFAULT_FAST
    fun reasonModel(v: KeyVault) = v.read(REASON)?.takeIf { it.isNotBlank() } ?: LocalRules.DEFAULT_REASON
    fun codeModel(v: KeyVault) = v.read(CODE)?.takeIf { it.isNotBlank() } ?: LocalRules.DEFAULT_CODE
    fun embedModel(v: KeyVault) = v.read(EMBED)?.takeIf { it.isNotBlank() } ?: LocalRules.DEFAULT_EMBED

    fun modelFor(v: KeyVault, layer: Layer) = if (LocalRules.usesBigModel(layer)) reasonModel(v) else fastModel(v)
}
