package app.shilex.android.skills

import android.content.Context
import app.shilex.android.data.SealedPrefs

/** The user's skills, stored encrypted on this phone. */
class SkillStore(context: Context) {
    private val prefs = SealedPrefs(context, "skills")

    fun all(): List<Skill> = SkillRules.decodeAll(prefs.getString("all", null))

    fun get(name: String): Skill? = all().firstOrNull { it.name == name }

    private fun write(list: List<Skill>) { prefs.edit().putString("all", SkillRules.encodeAll(list)).apply() }

    /** Saves [skill]; an existing skill of that name becomes the one older version (for rollback). False if the list is full. */
    fun save(skill: Skill): Boolean {
        val list = all()
        val old = list.firstOrNull { it.name == skill.name }
        if (old == null && list.size >= SkillRules.MAX_SKILLS) return false
        val next = if (old == null) skill else skill.copy(version = old.version + 1, previous = SkillRules.toJson(old, withPrevious = false).toString())
        write(list.filterNot { it.name == skill.name } + next)
        return true
    }

    /** Replaces without making a new version (enable, disable, tested). */
    fun update(skill: Skill) = write(all().map { if (it.name == skill.name) skill else it })

    fun remove(name: String) = write(all().filterNot { it.name == name })

    /** Goes back to the older version, disabled until it is enabled again. */
    fun rollback(name: String): Skill? {
        val cur = get(name) ?: return null
        if (cur.previous.isBlank()) return null
        val old = runCatching { SkillRules.fromJson(org.json.JSONObject(cur.previous)) }.getOrNull() ?: return null
        val back = old.copy(enabled = false, version = cur.version + 1, previous = "")
        update(back)
        return back
    }
}
