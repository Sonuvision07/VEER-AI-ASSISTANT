package app.shilex.android.tools

import app.shilex.android.health.SelfCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The assistant checking its own health. */
object HealthTools {
    fun all(): List<PhoneTool> = listOf(SelfCheckTool)

    private object SelfCheckTool : PhoneTool {
        override val name = "self_check"

        override fun declaration() = Schema.function(
            name,
            "Checks Jarvis itself: is the Gemini key present and answering, microphone, notifications, battery and alarm settings, " +
                "recent warnings in the log, running missions. Use for \"kuch kharab hai\", \"tum theek ho?\", \"check yourself\". " +
                "Tell the user what to fix first, in short steps. It never shows keys.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            Results.done(withContext(Dispatchers.IO) { SelfCheck.run(host.context) })
    }
}
