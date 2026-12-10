package app.shilex.android.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Pictures for a Short when Gemini can't draw them (the free key has no picture quota).
 * 1) a free picture service that needs no key, 2) a plain coloured card, so a video always comes out.
 */
object PictureFallback {
    fun url(prompt: String, seed: Int): String =
        "https://image.pollinations.ai/prompt/" + URLEncoder.encode(prompt.take(400), "UTF-8").replace("+", "%20") +
            "?width=720&height=1280&nologo=true&seed=$seed"

    /** Looks like a real picture (JPEG/PNG/WebP) and not an error page. */
    fun isPicture(bytes: ByteArray): Boolean = bytes.size > 3000 && (
        (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) ||
            (bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) ||
            (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte())
        )

    /** Soft colour pairs, picked by scene so the video isn't one flat colour. */
    val PALETTE = listOf(
        0xFF1E3C72.toInt() to 0xFF2A5298.toInt(), 0xFF42275A.toInt() to 0xFF734B6D.toInt(), 0xFF134E5E.toInt() to 0xFF71B280.toInt(),
        0xFF614385.toInt() to 0xFF516395.toInt(), 0xFF8E2DE2.toInt() to 0xFF4A00E0.toInt(), 0xFFB24592.toInt() to 0xFFF15F79.toInt(),
    )

    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()

    fun download(prompt: String, seed: Int, out: File): Boolean = runCatching {
        client.newCall(Request.Builder().url(url(prompt, seed)).build()).execute().use { r ->
            val bytes = if (r.isSuccessful) r.body?.bytes() else null
            if (bytes != null && isPicture(bytes)) { out.writeBytes(bytes); true } else false
        }
    }.getOrDefault(false)

    fun card(index: Int, out: File) {
        val (a, b) = PALETTE[index.mod(PALETTE.size)]
        val bmp = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 720f, 1280f, a, b, Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, 720f, 1280f, paint)
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        bmp.recycle()
    }
}
