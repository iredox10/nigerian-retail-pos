package pos.android.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import pos.data.*
import pos.domain.StaffPermission
import java.io.ByteArrayOutputStream

internal fun PosRepository.readAndroidExpenseEvidence(context: Context, tenantId: String, uri: Uri): SupplierInvoiceAttachmentUpload {
    featureRead(tenantId, StaffPermission.MANAGE_MONEY) { Unit }
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: "expense-receipt"
    val bytes = requireNotNull(resolver.openInputStream(uri)) { "This receipt document cannot be read." }.use { input ->
        val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count > 0) { "The document provider returned an empty read. Choose the file again." }
            require(output.size().toLong() + count <= 1_048_576) { "Choose expense evidence up to 1 MB." }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    return SupplierInvoiceAttachmentUpload.fromBytes(name, bytes)
}
