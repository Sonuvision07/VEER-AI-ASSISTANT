package app.shilex.android.tools

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import app.shilex.android.Diag
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Picking a model and reading Gemini's answer for pictures. Pure, so it is unit-tested. */
object ImageParse {
    /** The best image-making model in a models list (JSON from the models endpoint), or null. */
    fun pickModel(json: String): String? {
        val models = JSONObject(json).optJSONArray("models") ?: return null
        val names = (0 until models.length()).map { models.getJSONObject(it) }
            .filter { m ->
                val methods = m.optJSONArray("supportedGenerationMethods")
                methods != null && (0 until methods.length()).any { methods.getString(it) == "generateContent" }
            }
            .map { it.optString("name").removePrefix("models/") }
            .filter { "image" in it && "imagen" !in it && "preview-tts" !in it && "live" !in it }
        // Fast "flash" models first (cheaper on the free tier); newest name last in sort order.
        return names.sortedWith(compareByDescending<String> { "flash" in it }.thenByDescending { it }).firstOrNull()
    }

    class Picture(val mime: String, val bytes: ByteArray)

    /** The first picture in a generateContent answer, or null. */
    fun picture(json: String): Picture? {
        val candidates = JSONObject(json).optJSONArray("candidates") ?: return null
        for (i in 0 until candidates.length()) {
            val parts = candidates.getJSONObject(i).optJSONObject("content")?.optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.getJSONObject(j)
                val data = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data") ?: continue
                val b64 = data.optString("data")
                if (b64.isEmpty()) continue
                val mime = data.optString("mimeType").ifEmpty { data.optString("mime_type").ifEmpty { "image/png" } }
                return Picture(mime, java.util.Base64.getMimeDecoder().decode(b64))
            }
        }
        return null
    }
}

/**
 * Pictures made with the user's own Gemini key. The picture is saved in Pictures/VEER, opened,
 * and can then be shared to a WhatsApp contact; the user always taps Send themselves.
 */
object ImageTools {
    fun all(): List<PhoneTool> = listOf(CreateImage, ShareImage)

    @Volatile private var last: Uri? = null
    @Volatile private var lastMime = "image/png"
    private const val API = "https://generativelanguage.googleapis.com/v1beta"

    private object CreateImage : PhoneTool {
        override val name = "create_image"

        override fun declaration() = Schema.function(
            name,
            "Makes a picture from a description with Gemini and opens it. Write the prompt in English, " +
                "detailed (subject, style, mood). To send the result to someone, call share_image afterwards.",
            Schema.string("prompt", "What the picture should show.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val prompt = args.text("prompt").ifEmpty { return Results.failed("no_prompt", "Ask what the picture should show.") }
            val key = KeyVault(host.context).read(KeyVault.GEMINI_KEY)
                ?: return Results.failed("no_key", "Pictures need the Gemini key. Ask the user to add it in Settings.")
            val picture = try {
                withContext(Dispatchers.IO) { generate(host, key, prompt) }
            } catch (e: IOException) {
                Diag.w("image: failed (${Diag.clean(e.message)})")
                return Results.failed("image_failed", e.message ?: "The picture could not be made. Try again in a minute.")
            } ?: return Results.failed("no_image", "Gemini made no picture for that. Try describing it differently.")
            val uri = withContext(Dispatchers.IO) { save(host, picture) }
                ?: return Results.failed("save_failed", "The picture was made but could not be saved on the phone.")
            last = uri
            lastMime = picture.mime
            Diag.i("image: made and saved")
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, picture.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            return host.openApp(view, "Picture", "The picture is saved in Pictures/VEER and opens after you speak. Say what it shows in one line.")
        }

        private fun generate(host: ToolHost, key: String, prompt: String): ImageParse.Picture? {
            val models = host.http.newCall(Request.Builder().url("$API/models?pageSize=200").header("x-goog-api-key", key).build())
                .execute().use { r ->
                    if (!r.isSuccessful) throw IOException(explain(r.code))
                    r.body?.string().orEmpty()
                }
            val model = ImageParse.pickModel(models)
                ?: throw IOException("This Gemini key has no picture model. Pictures may need billing turned on in Google AI Studio.")
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
                .toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url("$API/models/$model:generateContent").header("x-goog-api-key", key).post(body).build()
            host.http.newBuilder().readTimeout(java.time.Duration.ofSeconds(90)).build().newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException(explain(r.code))
                return ImageParse.picture(r.body?.string().orEmpty())
            }
        }

        private fun explain(code: Int) = when (code) {
            429 -> "Gemini's limit for pictures is used up for now. Try later, or turn on billing for the key."
            400, 403 -> "Gemini refused the picture request. The key may not allow pictures yet."
            503 -> "Gemini is busy. Try again in a minute."
            else -> "Gemini didn't make the picture (HTTP $code)."
        }

        private fun save(host: ToolHost, picture: ImageParse.Picture): Uri? {
            val resolver = host.context.contentResolver
            val extension = if (picture.mime.endsWith("jpeg")) "jpg" else "png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "VEER-${System.currentTimeMillis()}.$extension")
                put(MediaStore.Images.Media.MIME_TYPE, picture.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/VEER")
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            return try {
                resolver.openOutputStream(uri)?.use { it.write(picture.bytes) } ?: return null
                uri
            } catch (e: IOException) {
                resolver.delete(uri, null, null)
                null
            }
        }
    }

    private object ShareImage : PhoneTool {
        override val name = "share_image"

        override fun declaration() = Schema.function(
            name,
            "Opens WhatsApp with the picture made last (create_image) ready for a contact; the user taps Send. " +
                "Without a recipient it opens WhatsApp's own chat picker.",
            Schema.string("name", "Contact name as the user said it. Empty if they gave a number or no one."),
            Schema.string("number", "Phone number, only if the user said one."),
            Schema.string("which", "Which of the contact's numbers, e.g. mobile or work."),
            Schema.string("caption", "Optional text to send with the picture."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val uri = last ?: return Results.failed("no_image", "No picture was made yet. Make one first with create_image.")
            val send = Intent(Intent.ACTION_SEND)
                .setType(lastMime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            args.text("caption").takeIf { it.isNotEmpty() }?.let { send.putExtra(Intent.EXTRA_TEXT, it) }
            var who = "WhatsApp's chat picker"
            if (args.text("name").isNotEmpty() || args.text("number").isNotEmpty()) {
                val to = when (val r = Recipients.resolve(args, host, "send the picture to")) {
                    is Recipients.Result.Found -> r
                    is Recipients.Result.Answer -> return r.json
                }
                val digits = CommsTools.internationalDigits(host.context, to.number)
                    ?: return Results.failed("bad_number", "That number doesn't look complete. Ask for it with the country code.")
                send.putExtra("jid", "$digits@s.whatsapp.net")
                who = to.name
            }
            val installed = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull {
                runCatching { host.context.packageManager.getPackageInfo(it, 0) }.isSuccess
            } ?: return Results.failed("no_whatsapp", "WhatsApp isn't installed. Offer to open the picture so the user can share it themselves.")
            send.setPackage(installed)
            return host.openApp(
                send,
                "WhatsApp",
                "WhatsApp will open with the picture for $who after you speak; the user checks it and taps Send. It is not sent yet.",
            )
        }
    }
}
