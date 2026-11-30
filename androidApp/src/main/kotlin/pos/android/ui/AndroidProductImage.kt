package pos.android.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import pos.data.*
import pos.domain.StaffPermission
import pos.ui.components.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun AndroidProductPicture(repo: PosRepository, tenantId: String, productId: String, revision: Int, modifier: Modifier = Modifier) {
    val image = remember(tenantId, productId, revision) { runCatching { repo.imageSelection(tenantId, "product", productId).assetId?.let { repo.imageBytes(tenantId, it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull() }
    image?.let { Image(it, "Product photo", modifier.height(120.dp).fillMaxWidth(), contentScale = ContentScale.Fit) }
}

private data class ManagedProductPhotos(val name: String, val main: LocalImageSelection, val mainImage: ImageUpload?,
    val mainHistory: List<LocalImageChange>, val galleryHistory: List<ProductGalleryChange>, val galleryImages: Map<String, ImageUpload>)
private data class PhotoEditTarget(val main: Boolean, val gallery: ProductGalleryChange? = null)

@Composable
internal fun AndroidProductImageEditor(repo: PosRepository, tenantId: String, productId: String, onChanged: () -> Unit) = key(tenantId, productId) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Product photos") }
    if (open) AndroidProductPhotosDialog(repo, tenantId, productId, { changed -> open = false; if (changed) onChanged() })
}

@Composable
private fun AndroidProductPhotosDialog(repo: PosRepository, tenantId: String, productId: String, close: (Boolean) -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var changed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PhotoEditTarget?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(false) }
    var historyLimit by remember { mutableIntStateOf(10) }
    var notice by remember { mutableStateOf<String?>(null) }
    // Freeze reviewed versions until an explicit reload; a cloud update must not silently replace them.
    val loaded = operationsLoad(repo, tenantId, revision) {
        repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) {
            val main = imageSelection(tenantId, "product", productId)
            val events = productGalleryHistory(tenantId, productId)
            val active = events.associateBy { it.photoId }.values.filter { it.assetId != null }
            ManagedProductPhotos(products(tenantId, true).single { it.id == productId }.name, main,
                main.assetId?.let { ImageUpload.fromStoredBytes(imageBytes(tenantId, it)) }, imageHistory(tenantId, "product", productId), events,
                active.associate { requireNotNull(it.assetId) to ImageUpload.fromStoredBytes(imageBytes(tenantId, requireNotNull(it.assetId))) })
        }
    }
    val data = loaded?.getOrNull()
    val active = data?.galleryHistory.orEmpty().associateBy { it.photoId }.values.filter { it.assetId != null }
    if (editing == null && viewing == null) AlertDialog(onDismissRequest = { close(changed) }, title = { Text("Product photos") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OperationsLoadState(loaded, "product photos", { revision++ })
            data?.let { photos ->
                Text(photos.name, style = MaterialTheme.typography.titleMedium)
                notice?.let { InlineNotice(it, tone = NoticeTone.Success) }
                Text("Main photo", style = MaterialTheme.typography.titleSmall)
                Text("Stock and Sell use this photo.", style = MaterialTheme.typography.bodySmall)
                AndroidPhotoPreview(photos.mainImage, "Current main product photo", 140)
                if (photos.mainImage == null) Text("No main photo saved.")
                OutlinedButton({ editing = PhotoEditTarget(true) }, Modifier.heightIn(min = 48.dp)) { Text(if (photos.mainImage == null) "Add main photo" else "Edit main photo") }
                HorizontalDivider()
                Text("Additional photos", style = MaterialTheme.typography.titleMedium)
                Text("${active.size} of $PRODUCT_GALLERY_LIMIT views saved. These do not replace the main photo.", style = MaterialTheme.typography.bodySmall)
                if (active.isEmpty()) Text("No additional photos saved.")
                active.forEachIndexed { index, photo ->
                    AndroidPhotoPreview(photos.galleryImages[photo.assetId], "Additional product photo ${index + 1}", 120)
                    OutlinedButton({ editing = PhotoEditTarget(false, photo) }, Modifier.heightIn(min = 48.dp)) { Text("Edit photo ${index + 1}") }
                }
                OutlinedButton({ editing = PhotoEditTarget(false) }, enabled = active.size < PRODUCT_GALLERY_LIMIT, modifier = Modifier.heightIn(min = 48.dp)) { Text("Add additional photo") }
                TextButton({ revision++; notice = null }) { Text("Reload saved photos") }
                TextButton({ history = !history }) { Text(if (history) "Hide image history" else "View image history") }
                if (history) {
                    Text("Image history", style = MaterialTheme.typography.titleMedium)
                    val entries = (photos.mainHistory.map { PhotoHistory("Main photo", it.version, it.reason, Instant.parse(it.createdAt), it.assetId) } +
                        photos.galleryHistory.map { PhotoHistory("Additional photo", it.version, it.reason, it.recordedAt, it.assetId) }).sortedByDescending { it.at }
                    if (entries.isEmpty()) Text("No image changes recorded.")
                    entries.take(historyLimit).forEach { entry ->
                        HorizontalDivider()
                        Text("${entry.label} · Revision ${entry.version}", style = MaterialTheme.typography.titleSmall)
                        Text(if (entry.asset == null) "Image removed" else "Image saved")
                        Text(entry.reason)
                        Text(photoDate(entry.at), style = MaterialTheme.typography.bodySmall)
                        entry.asset?.let { asset -> TextButton({ viewing = asset }) { Text("View saved image") } }
                    }
                    if (entries.size > historyLimit) TextButton({ historyLimit += 10 }) { Text("Show older changes") }
                }
            }
        }
    }, confirmButton = { TextButton({ close(changed) }) { Text("Close") } })
    editing?.let { target -> data?.let { reviewed ->
        val original = if (target.main) reviewed.mainImage else reviewed.galleryImages[target.gallery?.assetId]
        AndroidPhotoForm(if (target.main) "Main product photo" else if (target.gallery == null) "Add product photo" else "Additional product photo", original,
            dismiss = { editing = null }, authorize = { repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { Unit } },
            save = { upload, reason, request ->
                if (target.main) repo.saveImage(tenantId, "product", productId, upload, reviewed.main.version, reason, request)
                else repo.saveGalleryPhoto(tenantId, productId, target.gallery?.photoId, upload, target.gallery?.version ?: 0, reason, request)
                Unit
            }, saved = { removed -> changed = true; editing = null; revision++; notice = if (removed) "Image removed. Earlier images remain in history." else "Image saved on this device. Earlier versions are kept." })
    } }
    viewing?.let { asset -> AndroidPhotoHistoryPreview(repo, tenantId, asset) { viewing = null } }
}

private data class PhotoHistory(val label: String, val version: Long, val reason: String, val at: Instant, val asset: String?)
private fun photoDate(at: Instant): String = DateTimeFormatter.ofPattern("dd MMM uuuu, HH:mm 'WAT'", Locale.ENGLISH).withZone(ZoneId.of("Africa/Lagos")).format(at)

@Composable
private fun AndroidPhotoHistoryPreview(repo: PosRepository, tenantId: String, asset: String, dismiss: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val image = operationsLoad(repo, tenantId, asset to revision) {
        repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { ImageUpload.fromStoredBytes(imageBytes(tenantId, asset)) }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Saved image history") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OperationsLoadState(image, "saved image", { revision++ })
            AndroidPhotoPreview(image?.getOrNull(), "Historical product image", 260)
            Text("Viewing an earlier image does not replace the current photo.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(dismiss) { Text("Close") } })
}
