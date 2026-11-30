package pos.android.documents

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import com.google.zxing.oned.Code128Writer
import pos.data.PosRepository
import pos.domain.StaffPermission
import pos.domain.money
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** Current saved barcode/price snapshot. A label neither assigns a code nor moves stock. */
internal data class AndroidBarcodeLabel(val tenantId: String, val productId: String, val unitId: String?,
    val itemName: String, val unit: String, val priceMinor: Long, val barcode: String, val contents: String?) {
    val key: String get() = unitId?.let { "$productId~$it" } ?: productId
}

internal const val LABEL_WIDTH = 945
internal const val LABEL_HEIGHT = 591
private const val WIDTH_MILS = 3150
private const val HEIGHT_MILS = 1969

internal fun PosRepository.androidBarcodeLabels(tenantId: String): List<AndroidBarcodeLabel> = featureRead(tenantId, StaffPermission.MANAGE_STOCK) {
    val units = sellingUnits(tenantId, includeArchived = true)
    products(tenantId).filterNot { it.archived }.flatMap { item -> buildList {
        item.barcode?.let { add(AndroidBarcodeLabel(tenantId, item.id, null, item.name, item.unit, item.priceMinor, it, null)) }
        units.filter { it.productId == item.id && !it.archived }.forEach { pack -> pack.barcode?.let {
            add(AndroidBarcodeLabel(tenantId, item.id, pack.id, item.name, pack.name, pack.priceMinor, it,
                "1 ${pack.name} = ${pack.baseUnitsPerUnit} ${pack.baseUnit}"))
        } }
    } }
}

internal fun PosRepository.authorizeAndroidBarcodeLabel(tenantId: String, label: AndroidBarcodeLabel) = featureRead(tenantId, StaffPermission.MANAGE_STOCK) {
    require(label.tenantId == tenantId && androidBarcodeLabels(tenantId).singleOrNull { it.key == label.key } == label) {
        "Saved label details changed or are unavailable. Close the preview, refresh and review the current label."
    }
}

/** Same Code128 dimensions, minimum module width and quiet zones as the desktop 80×50 mm format. */
internal fun renderAndroidBarcodeLabel(context: Context, label: AndroidBarcodeLabel): Bitmap {
    require(label.barcode.isNotEmpty() && label.barcode.length <= 128 && label.barcode.all { it in ' '..'~' }) {
        "This label format supports stored barcodes containing printable ASCII characters only."
    }
    val bars = Code128Writer().encode(label.barcode)
    val module = ((LABEL_WIDTH - 72) / (bars.size + 20)).coerceAtMost(4)
    require(module >= 3) { "This stored barcode is too long for the supported 80 mm label at readable size. No label was generated." }
    val bitmap = Bitmap.createBitmap(LABEL_WIDTH, LABEL_HEIGHT, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; typeface = androidDocumentFont(context); textSize = 32f }
        fun checkGlyphs(text: String) {
            require(text.codePoints().toArray().all { Character.isWhitespace(it) || paint.hasGlyph(String(Character.toChars(it))) }) {
                "The saved label text contains a character unavailable in the bundled font."
            }
        }
        fun text(value: String, x: Float, y: Float, size: Float, bold: Boolean = false) {
            paint.textSize = size; paint.typeface = androidDocumentFont(context, bold); checkGlyphs(value)
            require(paint.measureText(value) <= LABEL_WIDTH - 72) { "The saved unit or price is too long for this label." }
            canvas.drawText(value, x, y, paint)
        }
        val name = label.itemName.replace(Regex("\\s+"), " "); checkGlyphs(name)
        val lines = mutableListOf<String>(); var line = ""
        name.split(' ').forEach { word ->
            require(paint.measureText(word) <= LABEL_WIDTH - 72) { "A word in the saved item name is too long for this label." }
            val next = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(next) > LABEL_WIDTH - 72) { lines += line; line = word } else line = next
        }
        if (line.isNotEmpty()) lines += line
        require(lines.size <= 3) { "The saved item name is too long for this label. Use a larger document instead." }
        lines.forEachIndexed { index, value -> text(value, 36f, 64f + index * 38, 32f) }
        text(label.contents ?: "Selling unit: ${label.unit}", 36f, 193f, 28f)
        text("${money(label.priceMinor)} / ${label.unit}", 36f, 246f, 40f, true)
        val x = (LABEL_WIDTH - bars.size * module) / 2
        paint.isAntiAlias = false
        bars.forEachIndexed { index, black -> if (black) canvas.drawRect((x + index * module).toFloat(), 282f, (x + (index + 1) * module).toFloat(), 456f, paint) }
        paint.isAntiAlias = true; paint.textSize = 28f; paint.typeface = androidDocumentFont(context)
        text(label.barcode, (LABEL_WIDTH - paint.measureText(label.barcode)) / 2, 500f, 28f)
        text("Code128 · 80 × 50 mm · print at actual size", 36f, 554f, 22f)
        return bitmap
    } catch (failure: Throwable) { bitmap.recycle(); throw failure }
}

/** Bitmap.compress omits physical resolution; retain desktop's explicit 300 DPI pHYs chunk. */
internal fun androidBarcodeLabelPng(context: Context, label: AndroidBarcodeLabel): ByteArray {
    val bitmap = renderAndroidBarcodeLabel(context, label)
    val png = try { ByteArrayOutputStream().use { bytes -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)); bytes.toByteArray() } } finally { bitmap.recycle() }
    val data = ByteBuffer.allocate(9).putInt(11811).putInt(11811).put(1.toByte()).array()
    val type = "pHYs".toByteArray(Charsets.US_ASCII)
    val crc = CRC32().apply { update(type); update(data) }.value.toInt()
    val chunk = ByteBuffer.allocate(21).putInt(9).put(type).put(data).putInt(crc).array()
    require(png.size > 33 && String(png, 12, 4, Charsets.US_ASCII) == "IHDR")
    return png.copyOfRange(0, 33) + chunk + png.copyOfRange(33, png.size)
}

/** Reauthorize immediately before opening the destination; provider failures never imply success. */
internal fun PosRepository.saveAndroidBarcodeLabel(tenantId: String, context: Context, label: AndroidBarcodeLabel, uri: android.net.Uri) {
    require(uri.scheme == "content") { "Choose a document location." }
    val png = androidBarcodeLabelPng(context, label)
    featureRead(tenantId, StaffPermission.MANAGE_STOCK) {
        authorizeAndroidBarcodeLabel(tenantId, label)
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "The selected destination cannot be written." }.use { it.write(png); it.flush() }
    }
}

internal fun requireAndroidBarcodeLabelMedia(attributes: PrintAttributes) {
    val paper = requireNotNull(attributes.mediaSize); val margins = requireNotNull(attributes.minMargins)
    require(paper.widthMils - margins.leftMils - margins.rightMils >= WIDTH_MILS && paper.heightMils - margins.topMils - margins.bottomMils >= HEIGHT_MILS) {
        "The printer's imageable area is smaller than 80 × 50 mm. Select suitable paper; the barcode will not be shrunk."
    }
}

internal fun printAndroidBarcodeLabels(context: Context, repo: PosRepository, tenantId: String, label: AndroidBarcodeLabel, copies: Int) {
    require(copies in 1..100) { "Print from 1 to 100 labels at a time." }
    repo.authorizeAndroidBarcodeLabel(tenantId, label)
    // Validate every drawing constraint before opening the system print UI.
    renderAndroidBarcodeLabel(context, label).recycle()
    val manager = requireNotNull(context.getSystemService(Context.PRINT_SERVICE) as? PrintManager) { "The Android print service is unavailable. Save a PNG instead." }
    val media = PrintAttributes.MediaSize("retail-pos-label-80-50", "Label 80 × 50 mm", WIDTH_MILS, HEIGHT_MILS)
    val attributes = PrintAttributes.Builder().setMediaSize(media).setMinMargins(PrintAttributes.Margins.NO_MARGINS).setResolution(PrintAttributes.Resolution("label-300", "300 DPI", 300, 300)).build()
    manager.print("Barcode & price labels", object : PrintDocumentAdapter() {
        private var selected: PrintAttributes? = null
        override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: android.os.Bundle?) {
            if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
            try {
                repo.authorizeAndroidBarcodeLabel(tenantId, label)
                requireAndroidBarcodeLabelMedia(newAttributes)
                selected = newAttributes
                callback.onLayoutFinished(PrintDocumentInfo.Builder("barcode-labels.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(copies).build(), oldAttributes != newAttributes)
            } catch (failure: Exception) { selected = null; callback.onLayoutFailed(failure.message ?: "Labels unavailable. Review current saved details.") }
        }
        override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
            if (cancellationSignal.isCanceled) { callback.onWriteCancelled(); return }
            try {
                repo.authorizeAndroidBarcodeLabel(tenantId, label)
                val settings = requireNotNull(selected) { "Review print paper settings first." }
                val paper = requireNotNull(settings.mediaSize); val margins = requireNotNull(settings.minMargins)
                val bitmap = renderAndroidBarcodeLabel(context, label)
                val pdf = PdfDocument()
                try {
                    for (index in 0 until copies) if (pages.any { index in it.start..it.end }) {
                        if (cancellationSignal.isCanceled) { callback.onWriteCancelled(); return }
                        val page = pdf.startPage(PdfDocument.PageInfo.Builder(kotlin.math.ceil(paper.widthMils * 72.0 / 1000).toInt(), kotlin.math.ceil(paper.heightMils * 72.0 / 1000).toInt(), index + 1).create())
                        val left = margins.leftMils * 72f / 1000; val top = margins.topMils * 72f / 1000
                        page.canvas.drawBitmap(bitmap, null, RectF(left, top, left + 80f * 72 / 25.4f, top + 50f * 72 / 25.4f), Paint(Paint.FILTER_BITMAP_FLAG))
                        pdf.finishPage(page)
                    }
                    repo.authorizeAndroidBarcodeLabel(tenantId, label)
                    FileOutputStream(destination.fileDescriptor).use { pdf.writeTo(it) }
                } finally { try { pdf.close() } finally { bitmap.recycle() } }
                if (cancellationSignal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(pages)
            } catch (failure: Exception) { callback.onWriteFailed(failure.message ?: "Labels were not written. Review the destination and saved item.") }
        }
    }, attributes)
}
