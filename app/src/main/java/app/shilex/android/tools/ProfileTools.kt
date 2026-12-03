package app.shilex.android.tools

import app.shilex.android.memory.ProfileStore
import org.json.JSONObject

/** What JARVIS knows about the user for good: told to it, kept on the phone, given to Gemini at each start. */
object ProfileTools {
    fun all(): List<PhoneTool> = listOf(ProfileAdd, ProfileRemove)

    private object ProfileAdd : PhoneTool {
        override val name = "profile_add"

        override fun declaration() = Schema.function(
            name,
            "Saves a lasting fact the user told you about themselves or their life (name, family, work, likes, habits, " +
                "languages) so you know it in every future chat. One short fact per call, in their words. Not for one-off " +
                "notes (use remember) and never passwords, PINs, OTPs or card numbers.",
            Schema.string("fact", "One short fact, e.g. \"Name: Sonu\" or \"Younger sister is called Riya\".", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            if (ProfileStore.get(host.context).add(args.text("fact"))) Results.done("Saved. You will know this in every chat.")
            else Results.failed("not_saved", "That was empty or looks like a password, PIN or card number, so it isn't kept.")
    }

    private object ProfileRemove : PhoneTool {
        override val name = "profile_remove"

        override fun declaration() = Schema.function(
            name,
            "Removes facts about the user that match all the given words (\"all\" removes everything).",
            Schema.string("query", "Key words of the fact to remove, or all.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val removed = ProfileStore.get(host.context).remove(args.text("query"))
            return Results.done(if (removed == 0) "Nothing matched." else "Removed $removed.")
        }
    }
}
