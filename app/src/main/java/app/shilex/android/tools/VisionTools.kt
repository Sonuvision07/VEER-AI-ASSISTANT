package app.shilex.android.tools

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import app.shilex.android.Diag
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Pure helpers for looking at a photo, unit-tested. */
object VisionParse {
    /** Power-of-two shrink so the longer side ends up at most [max] pixels (1 when it already fits). */
    fun sampleSize(width: Int, height: Int, max: Int): Int {
        var size = 1
        var longest = maxOf(width, height)
        while (longest > max) {
            longest = (longest + 1) / 2
            size *= 2
        }
        return size
    }

    /** A fast text+picture model from a models list (JSON from the models endpoint), or null. */
    fun pickModel(json: String): String? {
        val models = JSONObject(json).optJSONArray("models") ?: return null
        val names = (0 until models.length()).map { models.getJSONObject(it) }
            .filter { m ->
                val methods = m.optJSONArray("supportedGenerationMethods")
                methods != null && (0 until methods.length()).any { methods.getString(it) == "generateContent" }
            }
            .map { it.optString("name").removePrefix("models/") }
            .filter { n -> "flash" in n && listOf("image", "live", "tts", "audio", "embed", "robotics", "computer").none { it in n } }
        return names.sortedDescending().firstOrNull()
    }

    /** The text of a generateContent answer, or null. */
    fun text(json: String): String? {
        val candidates = JSONObject(json).optJSONArray("candidates") ?: return null
        for (i in 0 until candidates.length()) {
            val parts = candidates.getJSONObject(i).optJSONObject("content")?.optJSONArray("parts") ?: continue
            val text = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optString("text").takeIf { t -> t.isNotBlank() } }
            if (text.isNotEmpty()) return text.joinToString("\n").trim()
        }
        return null
    }
}

/**
 * "What is this?" about the newest photo or screenshot on the phone. The picture goes to Gemini
 * with the user's own key, only when they ask, and nothing is kept.
 */
object VisionTools {
    fun all(): List<PhoneTool> = listOf(LookAtPhoto, CameraLook, FindPhotos, LiveCamera)

    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
    private const val FIRST_MODEL = "gemini-flash-latest"
    private const val MAX_SIDE = 1024

    private val PERMISSION =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    internal object LookAtPhoto : PhoneTool {
        override val name = "look_at_photo"

        override fun declaration() = Schema.function(
            name,
            "Looks at the newest photo or screenshot on the phone and answers a question about it " +
                "(what it shows, read its text, translate it). The picture is sent to Gemini only for this question.",
            Schema.string("question", "What the user wants to know about the picture.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val question = args.text("question").ifEmpty { return Results.failed("no_question", "Ask what the user wants to know about the picture.") }
            val key = KeyVault(host.context).read(KeyVault.GEMINI_KEY)
                ?: return Results.failed("no_key", "This needs the Gemini key. Ask the user to add it in Settings.")
            if (!host.hasPermission(PERMISSION)) {
                host.requestPermission(PERMISSION)
                return Results.needsPermission("Photos")
            }
            return try {
                val jpeg = withContext(Dispatchers.IO) { newestAsJpeg(host) }
                    ?: return Results.failed("no_photo", "There is no photo on the phone to look at.")
                val answer = withContext(Dispatchers.IO) { ask(host, key, question, jpeg) }
                    ?: return Results.failed("no_answer", "Gemini gave no answer for that picture.")
                Diag.i("vision: answered")
                Results.done(answer)
            } catch (e: IOException) {
                Diag.w("vision: failed (${Diag.clean(e.message)})")
                Results.failed("vision_failed", e.message ?: "Gemini couldn't look at it. Try again in a minute.")
            }
        }

        private fun newestAsJpeg(host: ToolHost): ByteArray? {
            val resolver = host.context.contentResolver
            val uri = resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                null,
                null,
                MediaStore.Images.Media.DATE_ADDED + " DESC",
            )?.use { c ->
                if (!c.moveToFirst()) return null
                android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0))
            } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply { inSampleSize = VisionParse.sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE) }
            val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        }

        fun ask(host: ToolHost, key: String, question: String, jpeg: ByteArray): String? {
            val parts = JSONArray()
                .put(JSONObject().put("text", question + " Answer briefly, in the language of the question."))
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .toString().toRequestBody("application/json".toMediaType())
            val client = host.http.newBuilder().readTimeout(java.time.Duration.ofSeconds(60)).build()
            fun call(model: String) = client.newCall(
                Request.Builder().url("$BASE/models/$model:generateContent").header("x-goog-api-key", key).post(body).build(),
            ).execute()
            var response = call(FIRST_MODEL)
            if (response.code == 404) {
                // That name isn't offered to this key: use the best fast model it does list.
                response.close()
                val listed = client.newCall(Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", key).build())
                    .execute().use { l -> if (l.isSuccessful) l.body?.string().orEmpty() else "" }
                val model = if (listed.isEmpty()) null else VisionParse.pickModel(listed)
                    ?: throw IOException("This Gemini key has no model that can look at pictures.")
                response = call(model ?: throw IOException("Gemini couldn't list its models. Try again in a minute."))
            }
            response.use { r ->
                if (!r.isSuccessful) {
                    throw IOException(
                        when (r.code) {
                            429 -> "Gemini's limit is used up for now. Try later."
                            503 -> "Gemini is busy. Try again in a minute."
                            else -> "Gemini couldn't look at the picture (HTTP ${r.code})."
                        },
                    )
                }
                return VisionParse.text(r.body?.string().orEmpty())
            }
        }
    }

    /** "Camera chalu karo": the camera stays on and Jarvis answers about it only when asked. */
    private object LiveCamera : PhoneTool {
        override val name = "live_camera"

        override fun declaration() = Schema.function(
            name,
            "Turns on the live camera: the phone's camera stays open and you can see what it shows (about one picture a second) " +
                "while the user talks. Use when they say 'camera chalu karo', 'live dekho', 'dekhte raho'. Once on, never describe the " +
                "pictures by yourself: answer only when the user asks, about what you see right then. It closes by itself after 5 minutes.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val intent = android.content.Intent(host.context, app.shilex.android.ui.LiveCameraActivity::class.java)
            return host.openApp(
                intent,
                "Live camera",
                "The live camera is opening. Tell the user in one short line: camera chalu hai, jo dikhana hai uske saamne rakho, " +
                    "aur jab puchoge tabhi bataungi. Then stay quiet until they ask.",
            )
        }
    }

    /** Seconds the user gets to take the picture before giving up. */
    private const val WAIT_MS = 90_000L

    /** "Dekho ye kya hai": opens the camera, waits for the user's shot, then answers about it. */
    private object CameraLook : PhoneTool {
        override val name = "camera_look"

        override fun declaration() = Schema.function(
            name,
            "Opens the phone camera so the user can take a picture of something right now (a product, a plant, a bill, a sign, a document) " +
                "and then tells them what you see, answering their question. Use when they want you to look at something in front of them. " +
                "Say you are opening the camera and they should take the photo.",
            Schema.string("question", "What the user wants to know about it, e.g. what is this, read this, translate this.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val question = args.text("question").ifEmpty { "What is this? Answer briefly." }
            val key = KeyVault(host.context).read(KeyVault.GEMINI_KEY)
                ?: return Results.failed("no_key", "This needs the Gemini key. Ask the user to add it in Settings.")
            val resolver = host.context.contentResolver
            val values = android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "veer-look-" + System.currentTimeMillis() + ".jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/VEER")
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return Results.failed("no_storage", "I couldn't prepare a place for the photo.")
            val intent = android.content.Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            return host.openApp(intent, "Camera", "The camera is opening. Tell the user to take the photo; you will answer right after.") {
                val jpeg = withContext(Dispatchers.IO) { waitForShot(host, uri) }
                if (jpeg == null) {
                    runCatching { resolver.delete(uri, null, null) }
                    "No photo was taken."
                } else {
                    val answer = runCatching { withContext(Dispatchers.IO) { LookAtPhoto.ask(host, key, question, jpeg) } }.getOrNull()
                    "Photo answer: " + (answer ?: "Gemini couldn't look at the photo. Say so and offer to try again.")
                }
            }
        }

        /** Polls until the camera has written the picture, up to [WAIT_MS]; null if the user never took one. */
        private suspend fun waitForShot(host: ToolHost, uri: android.net.Uri): ByteArray? {
            val resolver = host.context.contentResolver
            val started = android.os.SystemClock.elapsedRealtime()
            while (android.os.SystemClock.elapsedRealtime() - started < WAIT_MS) {
                kotlinx.coroutines.delay(1_500)
                val size = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: 0L
                if (size <= 0L) continue
                kotlinx.coroutines.delay(1_000) // the camera may still be writing
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0) continue
                val options = BitmapFactory.Options().apply { inSampleSize = VisionParse.sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE) }
                val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: continue
                return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            }
            return null
        }
    }
}
