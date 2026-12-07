package app.shilex.android.tools

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import app.shilex.android.Diag
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Pure helpers for searching the photo library, unit-tested. */
object PhotoRules {
    const val MAX_LIST = 8
    const val MAX_LOOKS = 10

    fun dayStart(iso: String, zone: ZoneId = ZoneId.systemDefault()): Long? =
        runCatching { LocalDate.parse(iso.trim()).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()

    /** The start of the day after [iso], so "to" includes the whole last day. */
    fun dayEnd(iso: String, zone: ZoneId = ZoneId.systemDefault()): Long? =
        runCatching { LocalDate.parse(iso.trim()).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()

    /** "%text%" for a LIKE with % _ and \ taken literally. */
    fun like(text: String): String = "%" + text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    /**
     * WHERE clause and arguments. Dates use the time the picture was taken, or when it was added if
     * the camera didn't record that.
     */
    fun selection(fromMs: Long?, toMs: Long?, album: String, name: String): Pair<String?, Array<String>> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (fromMs != null) {
            parts += "((datetaken > 0 AND datetaken >= ?) OR ((datetaken IS NULL OR datetaken <= 0) AND date_added >= ?))"
            args += listOf(fromMs.toString(), (fromMs / 1000).toString())
        }
        if (toMs != null) {
            parts += "((datetaken > 0 AND datetaken < ?) OR ((datetaken IS NULL OR datetaken <= 0) AND date_added < ?))"
            args += listOf(toMs.toString(), (toMs / 1000).toString())
        }
        if (album.isNotBlank()) {
            parts += "bucket_display_name LIKE ? ESCAPE '\\'"
            args += like(album)
        }
        if (name.isNotBlank()) {
            parts += "_display_name LIKE ? ESCAPE '\\'"
            args += like(name)
        }
        return (if (parts.isEmpty()) null else parts.joinToString(" AND ")) to args.toTypedArray()
    }

    fun prompt(what: String) =
        "Does this picture show or match: \"${what.take(200)}\"? Answer with only YES or NO."

    fun isYes(answer: String?): Boolean = answer?.trim()?.uppercase()?.startsWith("YES") == true

    fun line(index: Int, name: String, millis: Long, album: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val date = if (millis > 0) java.time.Instant.ofEpochMilli(millis).atZone(zone).format(DateTimeFormatter.ISO_LOCAL_DATE) else "date unknown"
        return "$index) $name, $date" + if (album.isNotBlank()) ", album $album" else ""
    }
}

private val PERMISSION =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

private data class Shot(val id: Long, val name: String, val millis: Long, val album: String)

/**
 * "Find that photo": looks through the phone's pictures by date, album or file name and, only when
 * the user describes what is in it, lets Gemini (their own key) check the newest few candidates.
 */
internal object FindPhotos : PhoneTool {
    override val name = "find_photos"

    override fun declaration() = Schema.function(
        name,
        "Finds photos on the phone. Filter by date range, album/folder name (e.g. Camera, Screenshots, WhatsApp Images), " +
            "part of the file name, and/or what is in the picture (then up to ${PhotoRules.MAX_LOOKS} of the newest matching photos are checked by Gemini). " +
            "Can open the best match in the gallery. Dates are YYYY-MM-DD; work them out from today's date for 'last month', 'Diwali' etc.",
        Schema.string("from", "Earliest day, YYYY-MM-DD."),
        Schema.string("to", "Latest day, YYYY-MM-DD (included)."),
        Schema.string("album", "Album or folder name, or part of it."),
        Schema.string("file_name", "Part of the file name."),
        Schema.string("what", "What the picture shows, e.g. 'a dog on a beach', 'a printed bill'. Only the newest few matching the other filters are checked."),
        Schema.boolean("open", "True to open the best match in the gallery."),
    )

    override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
        if (!host.hasPermission(PERMISSION)) {
            host.requestPermission(PERMISSION)
            return Results.needsPermission("Photos")
        }
        val from = args.text("from").takeIf { it.isNotEmpty() }?.let { PhotoRules.dayStart(it) ?: return Results.failed("bad_date", "from must look like 2026-11-30.") }
        val to = args.text("to").takeIf { it.isNotEmpty() }?.let { PhotoRules.dayEnd(it) ?: return Results.failed("bad_date", "to must look like 2026-11-30.") }
        val what = args.text("what")
        val key = KeyVault(host.context).read(KeyVault.GEMINI_KEY)
        if (what.isNotEmpty() && key == null) return Results.failed("no_key", "Looking inside photos needs the Gemini key. Ask the user to add it in Settings.")
        val open = args.optBoolean("open", false)
        return try {
            val candidates = withContext(Dispatchers.IO) { query(host, from, to, args.text("album"), args.text("file_name")) }
            if (candidates.isEmpty()) return Results.done("No photos match that.")
            val matches = if (what.isEmpty()) candidates else withContext(Dispatchers.IO) {
                candidates.take(PhotoRules.MAX_LOOKS).filter { shot -> matches(host, key!!, shot, what) }
            }
            if (matches.isEmpty()) {
                return Results.done("Checked the newest ${minOf(candidates.size, PhotoRules.MAX_LOOKS)} of ${candidates.size} photos; none shows \"$what\". Say so, and offer a narrower date or album.")
            }
            val listed = matches.take(PhotoRules.MAX_LIST).mapIndexed { i, s -> PhotoRules.line(i + 1, s.name, s.millis, s.album) }
            val summary = (if (what.isEmpty()) "${candidates.size} photo(s) match." else "${matches.size} of the checked photos show it.") +
                " Newest first:\n" + listed.joinToString("\n")
            Diag.i("photos: found ${matches.size}")
            if (!open) return Results.done(summary)
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, matches.first().id)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            host.openApp(view, "Gallery", "$summary\nOpening number 1 in the gallery.")
        } catch (e: Exception) {
            Diag.w("photos: failed (${Diag.clean(e.message)})")
            Results.failed("photos_failed", "I couldn't search the photos right now.")
        }
    }

    private fun query(host: ToolHost, from: Long?, to: Long?, album: String, fileName: String): List<Shot> {
        val (selection, selectionArgs) = PhotoRules.selection(from, to, album, fileName)
        val out = mutableListOf<Shot>()
        host.context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            ),
            selection,
            selectionArgs,
            "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < 300) {
                val taken = c.getLong(2)
                out += Shot(c.getLong(0), c.getString(1).orEmpty(), if (taken > 0) taken else c.getLong(3) * 1000, c.getString(4).orEmpty())
            }
        }
        return out
    }

    private fun matches(host: ToolHost, key: String, shot: Shot, what: String): Boolean {
        val resolver = host.context.contentResolver
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, shot.id)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return false
        val options = BitmapFactory.Options().apply { inSampleSize = VisionParse.sampleSize(bounds.outWidth, bounds.outHeight, 512) }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return false
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        return runCatching { PhotoRules.isYes(VisionTools.LookAtPhoto.ask(host, key, PhotoRules.prompt(what), jpeg)) }.getOrDefault(false)
    }
}
