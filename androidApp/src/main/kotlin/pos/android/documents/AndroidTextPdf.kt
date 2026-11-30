package pos.android.documents

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal fun writeAndroidTextPdf(context: Context, text: String, heading: String, reference: String): File {
    require(text.isNotBlank() && text.length <= 1_000_000) { "Generate a bounded document again." }
    val folder = File(context.cacheDir, "documents").apply { check(mkdirs() || isDirectory) }
    val file = File(folder, "document-${UUID.randomUUID()}.pdf")
    val pdf = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.rgb(24, 34, 48); typeface = androidDocumentFont(context) }
    var page: PdfDocument.Page? = null
    var count = 0
    var y = 0f
    fun finish() {
        page?.let {
            val footer = Paint(paint).apply { textSize = 9f; color = Color.DKGRAY; typeface = androidDocumentFont(context) }
            it.canvas.drawText("${heading.take(35)} · Page $count", 32f, 814f, footer)
            pdf.finishPage(it)
        }
        page = null
    }
    fun start() {
        require(count < 200) { "Document exceeds 200 pages. Choose a smaller selection." }
        page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, ++count).create())
        val headingPaint = Paint(paint).apply { textSize = 10f; color = Color.rgb(8, 127, 115); typeface = androidDocumentFont(context,true) }
        page!!.canvas.drawText(heading.take(65), 32f, 35f, headingPaint)
        y = 77f
        page!!.canvas.drawText(reference.take(80), 32f, 54f, Paint(paint).apply { textSize = 9f })
    }
    try {
        start()
        for (paragraph in text.split('\n')) {
            if (paragraph.isEmpty()) { y += 8f; continue }
            var remaining = paragraph
            while (remaining.isNotEmpty()) {
                if (y > 785f) { finish(); start() }
                val fit = paint.breakText(remaining, true, 531f, null).coerceAtLeast(1)
                val end = if (fit < remaining.length) remaining.lastIndexOf(' ', fit).takeIf { it > 0 } ?: fit else fit
                page!!.canvas.drawText(remaining.substring(0, end), 32f, y, paint)
                y += 16f
                remaining = remaining.substring(end).trimStart()
            }
        }
        finish()
        FileOutputStream(file).use { pdf.writeTo(it); it.fd.sync() }
        return file
    } catch (failure: Throwable) { file.delete(); throw failure }
    finally { pdf.close() }
}
