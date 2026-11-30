package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import pos.android.documents.writeAndroidTextPdf
import pos.data.PosRepository
import pos.domain.StaffPermission
import pos.domain.money
import pos.output.SupplierStatement
import pos.output.SupplierStatementService
import pos.ui.components.*

/** Uses the existing bounded native A4 renderer; supplier authority is checked again at destination write. */
@Composable
internal fun AndroidSupplierStatementPdfSave(repo: PosRepository, tenantId: String, statement: SupplierStatement, scopeNote: String, displayName: String = statement.supplierName) = key(tenantId, statement, scopeNote, displayName) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reviewed by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun authorize() = repo.featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) {
        require(statement.tenantId == tenantId) { "Review a statement from this shop." }
        SupplierStatementService.csv(statement)
        Unit
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val document = pending; pending = null
        if (uri == null) { busy = false; notice = "PDF export cancelled. No records changed." }
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    authorize()
                    val file = writeAndroidTextPdf(context, requireNotNull(document) { "Review the supplier statement again." }, "Supplier statement", "${statement.from} through ${statement.through} · WAT")
                    try {
                        authorize()
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "The selected document cannot be written." }.use { output ->
                            file.inputStream().use { it.copyTo(output) }; output.flush()
                        }
                    } finally { file.delete() }
                }
                notice = "Reviewed supplier statement PDF saved to the selected document."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "PDF was not saved. The selected document may be incomplete." }
            finally { busy = false }
        }
    }
    OutlinedButton(enabled = !busy, onClick = { reviewed = true; error = null; notice = null }) { Text(if (busy) "Saving PDF…" else "Review supplier statement PDF") }
    error?.let { InlineNotice("PDF needs checking", it, NoticeTone.Danger) }
    notice?.let { Text(it) }
    if (reviewed) OperationsDialog("Review supplier statement PDF", { reviewed = false }, "Choose document and save PDF", action = {
        val document = withContext(Dispatchers.IO) {
            authorize()
            val text = buildString {
                appendLine("Supplier statement · $displayName")
                appendLine(scopeNote)
                appendLine("${statement.from} through ${statement.through} · Inclusive WAT dates")
                appendLine("Saved local records only. Other devices may have unshared work.")
                appendLine("Opening owed: ${money(statement.openingMinor)}")
                statement.events.forEach { event ->
                    appendLine("${supplierEventTime(event.createdAt)} · ${event.activity}")
                    appendLine("Receipt: ${event.receiptId} · Event: ${event.id}")
                    appendLine("Purchase: ${money(event.purchaseMinor)} · Arrival cash paid: ${money(event.paidAtReceiptMinor)}")
                    appendLine("Later cash paid: ${money(event.laterPaymentMinor)} · Return debt reduction: ${money(event.returnCreditMinor)}")
                    appendLine("Cash received on return: ${money(event.returnCashMinor)} · Credit note adjustment: ${money(event.creditNoteMinor)}")
                    appendLine("Owed after event: ${money(event.balanceAfterMinor)}")
                    appendLine()
                }
                appendLine("Closing owed through date: ${money(statement.closingMinor)}")
                appendLine("Current owed, all dates: ${money(statement.currentOutstandingMinor)}")
                appendLine("Unallocated credit notes are separate and do not reduce receipt balances until applied.")
            }
            require(text.length <= 1_000_000) { "Choose a smaller statement period." }
            text
        }
        pending = document; busy = true
        try { save.launch("supplier-statement-${statement.from}-${statement.through}.pdf"); reviewed = false }
        catch (e: Exception) { pending = null; busy = false; throw e }
    }) {
        Text(displayName, style = MaterialTheme.typography.titleMedium)
        Text(scopeNote)
        Text("${statement.from} through ${statement.through} · Inclusive WAT dates")
        Text("The PDF includes all ${statement.events.size} chronological events, including rows beyond the screen’s current page. This saves the reviewed local snapshot.")
        LabelValueRow("Opening owed", money(statement.openingMinor))
        LabelValueRow("Closing owed through date", money(statement.closingMinor))
        LabelValueRow("Current owed · all dates", money(statement.currentOutstandingMinor))
    }
}
