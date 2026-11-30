package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.data.*
import pos.domain.*
import pos.ui.components.*
import java.util.UUID

@Composable
internal fun AndroidOwnerCashScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var correction by remember { mutableStateOf<OwnerCashRecord?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.ownerCashRecords(tenantId) }
    fun saved() { adding = false; correction = null; revision++; notice = "Owner cash movement saved on this device with history."; onChanged() }
    if (adding || correction != null) AndroidOwnerCashEditor(repo, tenantId, correction, { adding = false; correction = null }, ::saved)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Owner money in or out", "Record actual owner cash separately from sales, expenses and profit.") }
        item { PosButton("Record owner cash movement", { adding = true }, Modifier.fillMaxWidth()) }
        item { OperationsCard { AndroidOwnerCashCsvExport(repo, tenantId) } }
        notice?.let { item { InlineNotice(it, tone = NoticeTone.Success) } }
        item { OperationsLoadState(loaded, "owner cash history", { revision++ }) }
        loaded?.getOrNull()?.let { rows ->
            val reversed = rows.mapNotNull { it.reversesId }.toSet()
            if (rows.isEmpty()) item { EmptyState("No owner cash movements", "Open a drawer, then record cash actually added or taken out.") }
            items(rows.asReversed(), key = { it.id }) { row -> OperationsCard {
                Text(when (row.kind) { "CONTRIBUTION" -> "Owner money added"; "DRAWING" -> "Owner money taken out"; else -> "Owner cash correction" }, style = MaterialTheme.typography.titleMedium)
                Text(row.ownerName)
                LabelValueRow("Drawer cash change", money(row.amountMinor))
                Text(row.reason)
                Text("${row.createdAt.take(19)} UTC · Drawer ${row.shiftId.takeLast(8)}", style = MaterialTheme.typography.bodySmall)
                row.reversesId?.let { Text("Corrects movement ${it.takeLast(8)}. The original remains in history.") }
                if (row.id in reversed) Text("A correction is recorded. Original history is retained.")
                else if (row.kind != "REVERSAL") OutlinedButton({ correction = row }) { Text("Record actual cash correction") }
            } }
        }
    }
}

private data class OwnerCashReview(val kind: String, val amount: Long, val owner: String, val reason: String, val shift: String, val cash: Long)

@Composable
private fun AndroidOwnerCashEditor(repo: PosRepository, tenantId: String, original: OwnerCashRecord?, dismiss: () -> Unit, saved: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf("CONTRIBUTION") }
    var amount by rememberSaveable { mutableStateOf("") }
    var owner by rememberSaveable { mutableStateOf(original?.ownerName.orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var review by remember { mutableStateOf<OwnerCashReview?>(null) }
    var confirmed by remember { mutableStateOf(false) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    fun changed() { review = null; confirmed = false }
    OperationsDialog(if (original == null) "Owner cash movement" else "Correct owner cash movement", dismiss, if (review == null) "Review actual cash" else "Save owner cash movement", action = {
        val targetKind = if (original == null) kind else "REVERSAL"
        val value = if (original == null) requireNotNull(parseNaira(amount)) { "Enter the actual cash amount." } else if (original.amountMinor < 0) -original.amountMinor else original.amountMinor
        require(value > 0) { "Enter a positive cash amount." }
        val who = owner.trim(); val why = reason.trim()
        require(who.length in 1..150 && who.none { it.isISOControl() }) { "Enter the owner's name (up to 150 printable characters)." }
        require(why.length in 3..500 && why.none { it.isISOControl() }) { "Explain this movement in 3–500 printable characters." }
        val checked = review
        if (checked == null) review = withContext(Dispatchers.IO) {
            repo.featureRead(tenantId, StaffPermission.MANAGE_MONEY) {
                synchronized(repo) {
                    val shift = requireNotNull(activeCashShift(tenantId)) { "Open a cash drawer first." }
                    OwnerCashReview(targetKind, value, who, why, shift.id, expectedCash(tenantId, shift.id))
                }
            }
        } else {
            require(checked.kind == targetKind && checked.amount == value && checked.owner == who && checked.reason == why) { "Review the changed cash details again." }
            require(confirmed) { "Confirm the cash actually added or taken out." }
            withContext(Dispatchers.IO) {
                if (original == null) repo.recordOwnerCash(tenantId, checked.kind, checked.amount, checked.owner, checked.reason, checked.shift, checked.cash, operation)
                else repo.reverseOwnerCash(tenantId, original.id, checked.reason, checked.shift, checked.cash, operation)
            }
            saved()
        }
    }) {
        if (original == null) {
            OperationsCheck(kind == "DRAWING", { kind = if (it) "DRAWING" else "CONTRIBUTION"; changed() }, "Owner is taking cash out")
            PosTextField(owner, { owner = it; changed() }, "Owner's name")
            PosTextField(amount, { amount = it; changed() }, "Actual cash amount (₦)")
        } else {
            Text("${original.ownerName} · Original movement ${original.id.takeLast(8)}")
            Text("This records an equal opposite movement in the current drawer. Move the actual cash; the original record is not deleted.")
        }
        PosTextField(reason, { reason = it; changed() }, "Reason")
        review?.let { checked ->
            val signed = if (original != null) -original.amountMinor else if (checked.kind == "DRAWING") -checked.amount else checked.amount
            val after = runCatching { Math.addExact(checked.cash, signed) }.getOrNull()
            LabelValueRow("Cash expected before movement", money(checked.cash))
            LabelValueRow(if (signed > 0) "Cash actually added" else "Cash actually taken out", money(checked.amount))
            if (after != null && after >= 0) LabelValueRow("Cash expected after movement", money(after), emphasized = true)
            else Text("This movement exceeds the recorded cash or supported amount. Change it and review again.")
            OperationsCheck(confirmed, { confirmed = it }, if (signed > 0) "I actually added this cash to the drawer." else "I actually took this cash out of the drawer.")
            TextButton({ changed() }) { Text("Review again") }
        }
    }
}
