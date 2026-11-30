package pos.android.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import pos.data.*
import pos.domain.StaffPermission
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

internal const val ANDROID_PHOTO_IMPORT_FILES = 64
internal const val ANDROID_PHOTO_FILE_BYTES = 8_388_608
internal const val ANDROID_PHOTO_BATCH_BYTES = 64 * 1024 * 1024

internal fun androidPhotoImportFilename(name: String): String {
    require(name.length in 1..180 && name.none { it.isISOControl() || it == '/' || it == '\\' } && name !in setOf(".", "..")) { "Choose photos with readable filenames, without path separators or control characters." }
    require(name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("png", "jpg", "jpeg")) { "Name each chosen file with its SKU or barcode and a PNG/JPG/JPEG extension." }
    return name
}

/** Copy bounded selected documents privately, review using the shared rules, then delete raw staging files. */
internal fun PosRepository.reviewAndroidProductPhotos(context: Context, tenantId: String, uris: List<Uri>): ProductPhotoImport {
    featureRead(tenantId, StaffPermission.MANAGE_STOCK) { Unit }
    require(uris.size in 1..ANDROID_PHOTO_IMPORT_FILES && uris.distinct().size == uris.size) { "Choose 1–64 different photo files." }
    val root = File(context.cacheDir, "product-photo-imports").apply { check(mkdirs() || isDirectory) }
    val folder = File(root, UUID.randomUUID().toString()).apply { check(mkdir()) }
    try {
        val used = mutableSetOf<String>()
        var total = 0L
        for (uri in uris) {
            featureRead(tenantId, StaffPermission.MANAGE_STOCK) { Unit }
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                require(cursor.moveToFirst()) { "A chosen photo has no readable filename." }
                androidPhotoImportFilename(requireNotNull(cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))) { "A chosen photo has no filename." })
            } ?: error("A chosen photo's filename cannot be read.")
            require(used.add(name.lowercase(Locale.ROOT))) { "Two chosen files have the same name. Choose one photo for each item." }
            var size = 0L
            requireNotNull(context.contentResolver.openInputStream(uri)) { "A chosen photo cannot be read." }.use { input ->
                FileOutputStream(File(folder, name)).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(count > 0) { "A chosen photo could not be read completely." }
                        size += count; total += count
                        require(size <= ANDROID_PHOTO_FILE_BYTES) { "Each photo must be at most 8 MB." }
                        require(total <= ANDROID_PHOTO_BATCH_BYTES) { "Choose at most 64 MB of original photos in one batch." }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            }
        }
        return reviewProductPhotoFolder(tenantId, folder.toPath())
    } finally { check(folder.deleteRecursively()) { "Temporary photo files could not be removed." } }
}
