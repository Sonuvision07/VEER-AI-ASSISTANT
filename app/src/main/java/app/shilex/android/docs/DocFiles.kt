package app.shilex.android.docs

import android.content.ContentValues
import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream

/** Saving files in Documents/VEER and drawing plain-text PDFs. */
object DocFiles {
    fun pdf(title: String, body: String): ByteArray {
        val doc = PdfDocument()
        val text = Paint().apply { textSize = 12f }
        val head = Paint().apply { textSize = 18f; isFakeBoldText = true }
        DocRules.pages(DocRules.wrap(body)).forEachIndexed { index, lines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            var y = 56f
            if (index == 0) { page.canvas.drawText(title.take(45), 40f, y, head); y += 34f }
            for (line in lines) { page.canvas.drawText(line, 40f, y, text); y += 16f }
            doc.finishPage(page)
        }
        return ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
    }

    /** Saves [bytes] as [fileName] in Documents/VEER; null if it could not be saved. */
    fun save(context: Context, fileName: String, mime: String, bytes: ByteArray): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, DocRules.FOLDER)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("no stream")
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }
}
