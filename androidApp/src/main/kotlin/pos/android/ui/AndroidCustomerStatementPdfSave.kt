package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import pos.android.documents.*
import pos.data.PosRepository
import pos.output.DatedCustomerStatement
import pos.ui.components.*

@Composable
internal fun AndroidCustomerStatementPdfSave(repo: PosRepository, tenantId: String, statement: DatedCustomerStatement) = key(tenantId, statement) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var preview by remember { mutableStateOf<AndroidCustomerStatementDocument?>(null) }
    var pending by remember { mutableStateOf<AndroidCustomerStatementDocument?>(null) }
    var busy by remember { mutableStateOf(false) };var notice by remember { mutableStateOf<String?>(null) }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val reviewed=pending;pending=null
        if(uri==null){busy=false;notice="PDF export cancelled. No records changed."}
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val document=requireNotNull(reviewed) { "Review the customer statement again." }
                    repo.authorizeAndroidCustomerStatementDocument(tenantId,document)
                    val file=writeAndroidTextPdf(context,document.text,"CUSTOMER STATEMENT","${statement.complete.customer.id} · ${statement.range.from} through ${statement.range.through} WAT")
                    try {
                        repo.authorizeAndroidCustomerStatementDocument(tenantId,document)
                        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")) { "The selected destination cannot be written." }.use { output ->
                            file.inputStream().use { it.copyTo(output) };output.flush()
                        }
                    } finally { file.delete() }
                }
                notice="Reviewed customer statement PDF saved. No sales or payments changed."
            } catch(e:CancellationException){notice="Export interrupted. The selected document may be incomplete.";throw e}
            catch(e:Exception){notice="${e.message ?: "PDF was not saved."} The selected document may be incomplete; check or remove it before retrying."}
            finally {busy=false}
        }
    }
    OutlinedButton(enabled=!busy,onClick={
        busy=true;notice=null
        scope.launch {
            try {preview=withContext(Dispatchers.IO){repo.prepareAndroidCustomerStatementDocument(tenantId,statement)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){notice=e.message ?: "Customer statement unavailable."}
            finally {busy=false}
        }
    }) { Text(if(busy)"Working…" else "Review customer statement PDF") }
    notice?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
    preview?.let { document ->
        OperationsDialog("Review customer statement PDF",{if(!busy)preview=null},"Choose document and save PDF",action={
            repo.authorizeAndroidCustomerStatementDocument(tenantId,document)
            pending=document;busy=true
            try {save.launch("customer-statement-${statement.complete.customer.id}-${statement.range.from}-${statement.range.through}.pdf");preview=null}
            catch(e:Exception){pending=null;busy=false;throw e}
        }) {
            Text("Inclusive WAT dates. The PDF includes all ${statement.events.size} activities, including rows beyond the screen’s current page. Current contact details and all-date debt remain separate from the closing date balance.")
            Text("Saved local records only. Other devices may have unshared work.")
            Text("Text review · first ${minOf(4000,document.text.length)} characters. PDF includes the complete statement.")
            SelectionContainer { Text(document.text.take(4000),style=MaterialTheme.typography.bodySmall) }
        }
    }
}
