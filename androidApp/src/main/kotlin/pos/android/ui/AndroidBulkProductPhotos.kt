package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pos.android.documents.reviewAndroidProductPhotos
import pos.data.*
import pos.domain.StaffPermission
import pos.ui.components.*

@Composable
internal fun AndroidBulkProductPhotosScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit) = key(tenantId) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<ProductPhotoImport?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var page by remember { mutableIntStateOf(0) }
    var reason by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeTone by remember { mutableStateOf(NoticeTone.Info) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        picker = false
        if (uris.isEmpty()) { notice = "Photo selection cancelled. No saved photos changed."; noticeTone = NoticeTone.Info }
        else {
            busy = true; error = null; notice = null
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { repo.reviewAndroidProductPhotos(context, tenantId, uris) }
                    preview = result; selected = result.rows.filter { it.candidate != null }.map { it.filename }.toSet(); page = 0; reviewing = false
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Photos could not be reviewed. No saved images changed."; if (preview != null) { notice = "Your previous photo review is kept."; noticeTone = NoticeTone.Info } }
                finally { busy = false }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Import product photos", "Match filenames to SKU or barcode, then review each main photo") }
        item { Text("For example, SOAP-200.png matches SKU SOAP-200. Select 1–64 PNG or JPEG files, up to 8 MB each and 64 MB in total.") }
        item { Text("Selected photos become the main images in Stock and Sell. Gallery photos, stock quantities and completed receipts stay unchanged. Earlier main images remain in history.", style = MaterialTheme.typography.bodySmall) }
        item { PosButton(if (busy || picker) "Working…" else "Choose photo files", {
            error = null; notice = null; reviewing = false
            try {
                repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { Unit }
                picker = true; choose.launch(arrayOf("image/png", "image/jpeg"))
            } catch (e: Exception) { picker = false; error = e.message ?: "The image picker could not be opened." }
        }, enabled = !busy && !picker, modifier = Modifier.fillMaxWidth()) }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { item { InlineNotice("Photo import needs checking", it, NoticeTone.Danger) } }
        notice?.let { item { InlineNotice(it, tone = noticeTone) } }
        preview?.let { reviewed ->
            val skipped = reviewed.rows.count { it.candidate == null }
            item { Text("${selected.size} selected · $skipped skipped", style = MaterialTheme.typography.titleMedium) }
            item { Text("Uncheck any matched image you do not want to change. Invalid, ambiguous and duplicate matches are skipped.") }
            val start = page * 10; val end = minOf(start + 10, reviewed.rows.size)
            item { Text("Review ${if (reviewed.rows.isEmpty()) 0 else start + 1}–$end of ${reviewed.rows.size}") }
            items(reviewed.rows.drop(start).take(10), key = { it.filename }) { row -> OperationsCard {
                Text(row.filename, style = MaterialTheme.typography.titleSmall)
                val candidate = row.candidate
                if (candidate == null) Text(row.skippedReason.orEmpty()) else {
                    OperationsCheck(row.filename in selected, { checked -> selected = if (checked) selected + row.filename else selected - row.filename; reviewing = false }, candidate.product.name)
                    AndroidPhotoPreview(candidate.image, "New main photo for ${candidate.product.name}", 100)
                    Text(if (candidate.current.assetId == null) "Add a main photo" else "Replace the saved main photo · Reviewed revision ${candidate.current.version}")
                    Text("SKU ${candidate.product.sku ?: "not set"} · Barcode ${candidate.product.barcode ?: "not set"}", style = MaterialTheme.typography.bodySmall)
                }
            } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton({ page-- }, enabled = !busy && page > 0) { Text("Previous 10") }
                TextButton({ page++ }, enabled = !busy && end < reviewed.rows.size) { Text("Next 10") }
            } }
            item { PosTextField(reason, { reason = it; reviewing = false }, "Reason for changing photos", enabled = !busy) }
            item { PosButton("Review selected photos", { reviewing = true }, enabled = !busy && !picker && selected.isNotEmpty() && reason.trim().let { it.length in 3..250 && it.none(Char::isISOControl) }, modifier = Modifier.fillMaxWidth()) }
            item { TextButton({ preview = null; selected = emptySet(); reviewing = false }, enabled = !busy) { Text("Discard this photo review") } }
        }
    }
    if (reviewing) preview?.let { reviewed ->
        val approved = selected; val why = reason.trim()
        OperationsDialog("Save these main photos?", { reviewing = false }, "Save ${approved.size} main photos", action = {
            val count = withContext(Dispatchers.IO) { repo.importProductPhotos(tenantId, reviewed, approved, why) }
            reviewing = false; preview = null; selected = emptySet(); reason = ""
            notice = "$count main photos saved on this device. Earlier images remain in history."; noticeTone = NoticeTone.Success; onChanged()
        }) {
            Text("${approved.size} selected images will be applied as one batch. A stale match, changed photo or denied permission blocks the whole import.")
            Text("Reason: $why")
            reviewed.rows.filter { it.filename in approved }.forEach { Text("${it.filename} → ${it.candidate?.product?.name}") }
        }
    }
}
