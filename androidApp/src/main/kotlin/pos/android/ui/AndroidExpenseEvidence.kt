package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pos.android.documents.readAndroidExpenseEvidence
import pos.data.*
import pos.domain.*
import pos.ui.components.*
import java.util.UUID

@Composable
internal fun AndroidExpenseEvidenceScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit = {}) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Expense?>(null) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.featureRead(tenantId, StaffPermission.MANAGE_MONEY) { expenses(tenantId) } }
    selected?.let { expense -> AndroidExpenseEvidenceDetails(repo, tenantId, expense, { selected = null }, onChanged) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Expense receipts and evidence", "Attach original PDF, PNG or JPEG documents to saved cash expenses.") }
        item { Text("Evidence does not change an expense or drawer cash. Files are limited to 1 MB each, with 8 MB of retained expense evidence per shop.") }
        item { OperationsLoadState(loaded, "expenses", { revision++ }) }
        if (loaded?.getOrNull()?.isEmpty() == true) item { EmptyState("No expenses recorded", "Record an actual expense under Money before attaching its receipt.") }
        items(loaded?.getOrNull().orEmpty(), key = { it.id }) { expense -> OperationsCard {
            Text(expense.description, style = MaterialTheme.typography.titleMedium)
            LabelValueRow(expense.category, money(expense.amountMinor))
            Text("${expense.createdAt.take(19)} UTC", style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ selected = expense }) { Text("Receipt evidence and history") }
        } }
    }
}

@Composable
private fun AndroidExpenseEvidenceDetails(repo: PosRepository, tenantId: String, expense: Expense, dismiss: () -> Unit, onChanged: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var changing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var visible by remember { mutableIntStateOf(20) }
    val loaded = operationsLoad(repo, tenantId, expense.id to revision) { repo.expenseAttachmentHistory(tenantId, expense.id) }
    if (changing) {
        AndroidExpenseEvidenceEditor(repo, tenantId, expense, loaded?.getOrNull()?.lastOrNull(), { changing = false }) {
            changing = false; revision++; notice = "Receipt evidence saved on this device. Earlier files remain in history."; onChanged()
        }
        return
    }
    OperationsDialog("Expense receipt history", dismiss, "Close", action = { dismiss() }) {
        Text(expense.description)
        LabelValueRow("Original cash expense", money(expense.amountMinor))
        OperationsLoadState(loaded, "expense evidence", { revision++ })
        notice?.let { InlineNotice(it, tone = NoticeTone.Success) }
        OutlinedButton({ changing = true }, enabled = loaded?.isSuccess == true) { Text("Add, replace or remove receipt evidence") }
        loaded?.getOrNull()?.let { history ->
            if (history.isEmpty()) Text("No receipt evidence saved.")
            history.asReversed().take(visible).forEach { event -> key(event.id) {
                HorizontalDivider()
                Text("Revision ${event.version} · ${event.createdAt.take(19)} UTC", style = MaterialTheme.typography.titleSmall)
                Text(event.reason)
                if (event.attachment == null) Text("Evidence removed. Earlier files remain available below.")
                else AndroidExpenseEvidenceSave(repo, tenantId, expense.id, event)
            } }
            if (visible < history.size) TextButton({ visible += 20 }) { Text("Show earlier receipt revisions") }
        }
    }
}

@Composable
private fun AndroidExpenseEvidenceEditor(repo: PosRepository, tenantId: String, expense: Expense, current: ExpenseAttachmentRevision?, dismiss: () -> Unit, saved: () -> Unit) {
    val baseline = remember(expense.id) { current }
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var upload by remember { mutableStateOf<SupplierInvoiceAttachmentUpload?>(null) }
    var removing by remember { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    var reviewed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) { busy = false; notice = "File selection cancelled. Saved evidence is unchanged." }
        else scope.launch {
            try {
                val selected = withContext(Dispatchers.IO) { repo.readAndroidExpenseEvidence(context, tenantId, uri) }
                upload = selected; removing = false; reviewed = false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "This receipt could not be read." }
            finally { busy = false }
        }
    }
    OperationsDialog("Change expense evidence", dismiss, if (reviewed) "Save receipt evidence" else "Review receipt evidence", action = {
        require(!busy) { "Finish choosing the document first." }
        require(removing || upload != null) { "Choose a receipt file or explicitly remove the saved evidence." }
        require(!removing || baseline?.attachment != null) { "There is no current evidence to remove." }
        val why = reason.trim(); val chosen = if (removing) null else upload
        require(why.length in 3..250 && why.none { it.isISOControl() }) { "Enter a reason from 3 to 250 printable characters." }
        if (!reviewed) {
            withContext(Dispatchers.IO) { require(repo.expenseAttachment(tenantId, expense.id)?.version == baseline?.version) { "Evidence changed. Reopen its history and review the latest revision." } }
            reviewed = true
        } else {
            withContext(Dispatchers.IO) { repo.saveExpenseAttachment(tenantId, expense.id, chosen, baseline?.version ?: 0, why, operation) }
            saved()
        }
    }) {
        Text(expense.description)
        Text("Editing evidence revision ${baseline?.version ?: 0}. Changes saved elsewhere require reopening the history.")
        Text("Only evidence changes. The original expense, amount and drawer cash remain recorded.")
        baseline?.attachment?.let { Text("File when this editor opened: ${it.fileName}") }
        OutlinedButton(enabled = !busy, onClick = {
            busy = true; reviewed = false; error = null; notice = null
            try { repo.featureRead(tenantId, StaffPermission.MANAGE_MONEY) { Unit }; choose.launch(arrayOf("application/pdf", "image/png", "image/jpeg")) }
            catch (e: Exception) { busy = false; error = e.message ?: "The document picker could not be opened." }
        }) { Text(if (busy) "Working…" else "Choose receipt document") }
        upload?.let { Text("Chosen: ${it.reference.fileName} · ${it.reference.mediaType} · ${it.reference.byteSize} bytes") }
        if (baseline?.attachment != null) OperationsCheck(removing, { removing = it; reviewed = false }, "Remove current evidence; retain earlier files in history")
        PosTextField(reason, { reason = it; reviewed = false }, "Reason for changing evidence", enabled = !busy)
        if (reviewed) Text(if (removing) "Ready to record removal as revision ${(baseline?.version ?: 0) + 1}." else "Ready to save the chosen file as revision ${(baseline?.version ?: 0) + 1}.")
        notice?.let { Text(it) }
        error?.let { InlineNotice("Receipt needs checking", it, NoticeTone.Danger) }
    }
}

@Composable
private fun AndroidExpenseEvidenceSave(repo: PosRepository, tenantId: String, expenseId: String, revision: ExpenseAttachmentRevision) {
    val ref = revision.attachment ?: return
    val resolver = LocalContext.current.contentResolver; val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ref.mediaType)) { uri ->
        val frozen = bytes; bytes = null
        if (uri == null) { busy = false; notice = "Document save cancelled. Evidence history is retained." }
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.featureRead(tenantId, StaffPermission.MANAGE_MONEY) { Unit }
                    val payload = frozen ?: repo.expenseAttachmentBytes(tenantId, expenseId, revision.version)
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "This document destination cannot be written." }.use { output ->
                        output.write(payload); output.flush()
                    }
                }
                notice = "Original receipt for revision ${revision.version} saved to the chosen document."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = "${e.message ?: "Receipt export failed."} The chosen document may be incomplete." }
            finally { busy = false }
        }
    }
    Text("${ref.fileName} · ${ref.mediaType} · ${ref.byteSize} bytes")
    OutlinedButton(enabled = !busy, onClick = {
        busy = true; notice = null; error = null
        scope.launch {
            try {
                bytes = withContext(Dispatchers.IO) { repo.expenseAttachmentBytes(tenantId, expenseId, revision.version) }
                save.launch(ref.fileName)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { bytes = null; busy = false; error = e.message ?: "This saved receipt is unavailable." }
        }
    }) { Text(if (busy) "Working…" else "Save original receipt") }
    notice?.let { Text(it) }
    error?.let { InlineNotice("Receipt export needs checking", it, NoticeTone.Danger) }
}
