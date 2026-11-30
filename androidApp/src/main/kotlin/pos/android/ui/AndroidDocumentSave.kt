package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pos.android.documents.*
import pos.data.PosRepository
import pos.ui.components.*

@Composable
internal fun AndroidDocumentSave(repo: PosRepository, tenantId: String, label: String, textAvailable: Boolean = false, prepare: () -> AndroidBusinessDocument) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<AndroidBusinessDocument?>(null) }
    var pending by remember { mutableStateOf<Pair<AndroidBusinessDocument, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }; var notice by remember { mutableStateOf<String?>(null) }
    val callback: (android.net.Uri?) -> Unit = { uri ->
        val reviewed = pending; pending = null
        if (uri == null) { busy = false; notice = "Export cancelled. No records changed." }
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val (document, text) = requireNotNull(reviewed) { "Review the document again." }
                    repo.authorizeAndroidBusinessDocument(tenantId, document)
                    val file = if (text) null else writeAndroidBusinessDocumentPdf(context, document)
                    try {
                        repo.authorizeAndroidBusinessDocument(tenantId, document)
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "The destination cannot be written." }.use { output ->
                            if (text) output.write(document.text.toByteArray(Charsets.UTF_8)) else requireNotNull(file).inputStream().use { it.copyTo(output) }
                            output.flush()
                        }
                    } finally { file?.delete() }
                }
                notice = "Reviewed document saved. No sales, stock or money changed."
            } catch (e: CancellationException) { notice = "Export interrupted. The selected document may be incomplete."; throw e }
            catch (e: Exception) { notice = "${e.message ?: "Export failed."} The selected document may be incomplete; check or remove it before retrying." }
            finally { busy = false }
        }
    }
    val pdfSave = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf"), callback)
    val textSave = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), callback)
    OutlinedButton(onClick = {
        busy = true; notice = null
        scope.launch {
            try { preview = withContext(Dispatchers.IO) { prepare() } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = e.message ?: "Document unavailable." }
            finally { busy = false }
        }
    }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (busy) "Working…" else label) }
    notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    preview?.let { document ->
        OperationsDialog("Review ${document.kind.heading.lowercase()}", { if (!busy) preview = null }, "Choose document and save PDF", action = {
            repo.authorizeAndroidBusinessDocument(tenantId, document)
            pending = document to false; busy = true
            try { pdfSave.launch("${document.kind.name.lowercase()}-${document.reference}.pdf"); preview = null }
            catch (e: Exception) { pending = null; busy = false; throw e }
        }) {
            Text("Saved record copy. Export does not receive money or confirm an external payment.")
            Text("Text review · first ${minOf(document.text.length, 4000)} characters. Export includes the complete document.")
            SelectionContainer { Text(document.text.take(4000), style = MaterialTheme.typography.bodySmall) }
            if (textAvailable) OutlinedButton(onClick = {
                try {
                    repo.authorizeAndroidBusinessDocument(tenantId, document)
                    pending = document to true; busy = true
                    textSave.launch("quotation-${document.reference}.txt"); preview = null
                } catch (e: Exception) { pending = null; busy = false; notice = e.message }
            }, enabled = !busy) { Text("Choose document and save text") }
        }
    }
}
