package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pos.android.documents.*
import pos.data.PosRepository
import pos.ui.components.*

/** Current-price stock tool; pending output retains the explicitly selected label snapshot. */
@Composable
fun AndroidBarcodeLabelsScreen(repo: PosRepository, tenantId: String) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<AndroidBarcodeLabel?>(null) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.androidBarcodeLabels(tenantId) }
    selected?.let { label -> key(label) { AndroidBarcodeLabelPreview(repo, tenantId, label) { selected = null } } }
    LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Barcode & price labels", "Current saved goods and selling packs · No barcode is assigned or changed") }
        item { Text("Code128 · 80 × 50 mm · 300 DPI PNG. Labels use saved barcodes and current prices. Physical printer and scanner compatibility still needs testing.") }
        item { PosTextField(search, { search = it }, "Find goods, unit or barcode") }
        item { OutlinedButton({ revision++ }) { Text("Refresh saved label details") } }
        item { OperationsLoadState(loaded, "saved label details", { revision++ }) }
        val labels = loaded?.getOrNull().orEmpty().filter { it.itemName.contains(search, true) || it.unit.contains(search, true) || it.barcode.contains(search, true) }
        if (loaded?.isSuccess == true && labels.isEmpty()) item { EmptyState("No matching stored barcodes", "Save a barcode on an active item or selling pack in Stock, or change your search. No code is invented automatically.") }
        items(labels, key = { it.key }) { label -> OperationsCard {
            Text(label.itemName, style = MaterialTheme.typography.titleMedium)
            Text("${label.unit} · ${label.barcode}")
            LabelValueRow("Current saved price", "${pos.domain.money(label.priceMinor)} / ${label.unit}")
            label.contents?.let { Text(it) }
            PosButton("Review barcode label", { selected = label }, Modifier.fillMaxWidth())
        } }
    }
}

@Composable
private fun AndroidBarcodeLabelPreview(repo: PosRepository, tenantId: String, label: AndroidBarcodeLabel, dismiss: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var copies by rememberSaveable { mutableStateOf("1") }
    var pending by remember { mutableStateOf<AndroidBarcodeLabel?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val preview = produceState<Result<android.graphics.Bitmap>?>(null, label) {
        var bitmap: android.graphics.Bitmap? = null
        try {
            value = withContext(Dispatchers.Default) { runCatching { renderAndroidBarcodeLabel(context, label).also { bitmap = it } } }
            awaitCancellation()
        } finally { bitmap?.recycle() }
    }.value
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val reviewed = pending; pending = null
        if (uri == null) { busy = false; notice = "Label export cancelled. No records changed." }
        else scope.launch {
            try {
                withContext(Dispatchers.IO) { repo.saveAndroidBarcodeLabel(tenantId, context, requireNotNull(reviewed), uri) }
                notice = "One reviewed label PNG saved to the selected document. No stock or sale changed."
            } catch (failure: CancellationException) { notice = "Export interrupted. The selected document may be incomplete."; throw failure }
            catch (failure: Exception) { notice = "${failure.message ?: "Label not saved."} The selected document may be incomplete; check it before retrying." }
            finally { busy = false }
        }
    }
    OperationsDialog("Review barcode & price label", { if (!busy) dismiss() }, "Print labels", action = {
        require(!busy) { "Wait for the current label output to finish." }
        require(preview?.isSuccess == true) { "Wait for a valid label preview." }
        val count = requireNotNull(copies.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1..100 }) { "Print from 1 to 100 labels." }
        printAndroidBarcodeLabels(context, repo, tenantId, label, count)
        notice = "Print settings opened. Check the system print job and printer for actual output; opening settings does not mean labels printed."
    }) {
        Text(label.itemName, style = MaterialTheme.typography.titleMedium)
        Text("${label.unit} · ${label.barcode}"); label.contents?.let { Text(it) }
        LabelValueRow("Reviewed price", "${pos.domain.money(label.priceMinor)} / ${label.unit}")
        when {
            preview == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            preview.isFailure -> InlineNotice("This label cannot be generated", preview.exceptionOrNull()?.message.orEmpty(), NoticeTone.Warning)
            else -> Image(requireNotNull(preview.getOrNull()).asImageBitmap(), "Label preview for ${label.itemName}, ${label.unit}, barcode ${label.barcode}", Modifier.fillMaxWidth().aspectRatio(1.6f))
        }
        Text("Save PNG creates one 300 DPI label. Copies apply to printing. Print at actual size on suitable paper: the barcode is not shrunk to fit. Changed saved details require closing and reopening the preview.")
        PosTextField(copies, { if (!busy) copies = it }, "Number of printed labels (1–100)")
        OutlinedButton({
            busy = true; notice = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { repo.authorizeAndroidBarcodeLabel(tenantId, label) }
                    pending = label
                    save.launch("barcode-label.png")
                } catch (failure: Exception) { pending = null; busy = false; notice = failure.message ?: "Document picker unavailable. No label saved." }
            }
        }, enabled = !busy && preview?.isSuccess == true, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (busy) "Working…" else "Save label PNG") }
        notice?.let { InlineNotice(it, tone = NoticeTone.Info) }
    }
}
