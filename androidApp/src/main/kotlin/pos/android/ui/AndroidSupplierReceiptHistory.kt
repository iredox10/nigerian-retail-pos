package pos.android.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.data.*
import pos.domain.*
import pos.output.SupplierStatementService
import pos.ui.components.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal fun supplierEventTime(value: String): String = Instant.parse(value).atZone(ZoneId.of("Africa/Lagos"))
    .format(DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm:ss 'WAT'"))

@Composable
internal fun AndroidSupplierReceiptHistory(repo: PosRepository, tenantId: String, receipt: StockReceipt, dismiss: () -> Unit, onChanged: () -> Unit) = key(tenantId, receipt.id) {
    var revision by remember { mutableIntStateOf(0) }
    var returning by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
    var visible by remember { mutableIntStateOf(20) }
    val loaded = operationsLoad(repo, tenantId, receipt.id to revision) {
        repo.featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) {
            val current = stockReceipts(tenantId).single { it.id == receipt.id }
            val payments = supplierPayments(tenantId, receipt.id)
            val returns = purchaseReturns(tenantId).filter { it.receiptId == receipt.id }
            val credits = supplierCreditAllocations(tenantId).filter { it.receiptId == receipt.id }
            val from = Instant.parse(current.createdAt).atZone(ZoneId.of("Africa/Lagos")).toLocalDate()
            val through = (listOf(current.createdAt) + payments.map { it.createdAt } + returns.map { it.createdAt } + credits.map { it.createdAt })
                .maxOf { Instant.parse(it).atZone(ZoneId.of("Africa/Lagos")).toLocalDate() }
            Triple(SupplierStatementService.build(tenantId, current.supplierName, listOf(current), payments, from, through, returns, credits),
                supplierReceiptLinks(tenantId).singleOrNull { it.receiptId == current.id }, supplierOutstanding(tenantId, current.id))
        }
    }
    OperationsDialog("Buying receipt history", dismiss, "Close", action = { dismiss() }) {
        Text(receipt.productName, style = MaterialTheme.typography.titleMedium)
        Text("${receipt.supplierName} · Receipt ${receipt.id.takeLast(8)}")
        Text("Original buying unit: ${quantityLabel(receipt.quantity.toLong(), receipt.quantityPrecision)} ${receipt.unit}. Later unit edits do not change this receipt.")
        OperationsLoadState(loaded, "buying receipt history", { revision++ })
        loaded?.getOrNull()?.let { (statement, link, outstanding) ->
            LabelValueRow("Current amount owed", money(outstanding), emphasized = true)
            Text(if (link == null) "Historical name-only receipt. No supplier account is assigned." else "Explicit supplier account link retained: ${link.supplierId.takeLast(8)}")
            if (link == null) OutlinedButton(onClick = { linking = true }) { Text("Link receipt to supplier account") }
            OutlinedButton(onClick = { returning = true }) { Text("Return goods to supplier") }
            Text("Returns reduce this receipt’s debt first. Only an actual cash reimbursement is recorded as cash received.")
            statement.events.take(visible).forEach { event ->
                HorizontalDivider()
                AndroidSupplierStatementEvent(event)
                statement.returns.singleOrNull { it.id == event.id }?.let { returned ->
                    Text("Returned ${quantityLabel(returned.quantity.toLong(), receipt.quantityPrecision)} ${receipt.unit}")
                    Text("Stock: ${quantityLabel(returned.stockBefore, receipt.basePrecision)} → ${quantityLabel(returned.stockAfter, receipt.basePrecision)} ${receipt.baseUnit}")
                    Text("Reason: ${returned.reason}")
                }
            }
            if (statement.events.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show more history") }
        }
    }
    if (returning) AndroidPurchaseReturn(repo, tenantId, receipt, { returning = false }) { returning = false; revision++; onChanged() }
    if (linking) AndroidLinkSupplierReceipt(repo, tenantId, receipt, { linking = false }) { linking = false; revision++; onChanged() }
}

@Composable
private fun AndroidPurchaseReturn(repo: PosRepository, tenantId: String, receipt: StockReceipt, dismiss: () -> Unit, saved: () -> Unit) {
    var quantity by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var receiveCash by rememberSaveable { mutableStateOf(false) }
    var review by remember { mutableStateOf<PurchaseReturnReview?>(null) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    val preview = review
    OperationsDialog(if (preview == null) "Return goods to supplier" else "Review supplier return", dismiss,
        if (preview == null) "Review return" else if (preview.cashReceivedMinor > 0) "Record cash received and save" else "Save return", action = {
        if (preview == null) {
            val count = requireNotNull(quantityCount(quantity, receipt.quantityPrecision)) { "Enter a positive quantity in ${receipt.unit} using the receipt’s precision." }
            require(reason.trim().length in 3..500 && reason.trim().none { it.isISOControl() }) { "Enter a reason from 3 to 500 printable characters." }
            review = withContext(Dispatchers.IO) { repo.reviewPurchaseReturn(tenantId, receipt.id, count, receiveCash) }
        } else {
            try { withContext(Dispatchers.IO) { repo.savePurchaseReturn(tenantId, preview, reason, operation) }; saved() }
            catch (failure: Exception) { review = null; throw failure }
        }
    }) {
        Text("${receipt.productName} · ${receipt.supplierName}")
        if (preview == null) {
            PosTextField(quantity, { quantity = it }, "Quantity in original ${receipt.unit}")
            PosTextField(reason, { reason = it }, "Reason for return")
            OperationsCheck(receiveCash, { receiveCash = it }, "Receive any difference in cash from the supplier")
            Text("Debt is reduced first. Cash above the debt requires an open drawer and money permission. Do not save until you receive that cash.")
        } else {
            LabelValueRow("Returning", "${quantityLabel(preview.quantity.toLong(), receipt.quantityPrecision)} ${receipt.unit}")
            LabelValueRow("Remove from stock", "${quantityLabel(preview.stockBefore - preview.stockAfter, receipt.basePrecision)} ${receipt.baseUnit}")
            LabelValueRow("Stock after return", "${quantityLabel(preview.stockAfter, receipt.basePrecision)} ${receipt.baseUnit}")
            LabelValueRow("Owed before return", money(preview.owedBeforeMinor))
            LabelValueRow("Debt reduction", money(preview.creditMinor))
            LabelValueRow("Owed after return", money(preview.owedBeforeMinor - preview.creditMinor), emphasized = true)
            LabelValueRow("Actual cash to receive", money(preview.cashReceivedMinor))
            Text("Reason: ${reason.trim()}")
            if (preview.cashReceivedMinor > 0) Text("Save only after receiving this cash from the supplier.")
            TextButton(onClick = { review = null }) { Text("Edit return") }
        }
    }
}

@Composable
private fun AndroidLinkSupplierReceipt(repo: PosRepository, tenantId: String, receipt: StockReceipt, dismiss: () -> Unit, saved: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<SupplierProfile?>(null) }
    var reviewed by remember { mutableStateOf(false) }
    var visible by remember { mutableIntStateOf(20) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.supplierProfiles(tenantId) }
    OperationsDialog("Link historical buying receipt", dismiss, if (reviewed) "Save supplier account link" else "Review account link", action = {
        val supplier = requireNotNull(selected) { "Choose the supplier account that owns this receipt." }
        withContext(Dispatchers.IO) {
            repo.featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) {
                require(supplierProfiles(tenantId).singleOrNull { it.id == supplier.id } == supplier) { "Supplier details changed. Reopen this link and review the supplier again." }
                if (reviewed) linkSupplierReceipt(tenantId, receipt.id, supplier.id, operation)
            }
        }
        if (reviewed) saved() else reviewed = true
    }) {
        Text("Recorded name: ${receipt.supplierName} · Receipt ${receipt.id.takeLast(8)}")
        Text("Choose the actual supplier deliberately. Similar names are not proof of identity. This permanent link changes account grouping only; original receipt names, stock, cash and debt stay intact.")
        OperationsLoadState(loaded, "supplier accounts", { revision++ })
        loaded?.getOrNull()?.let { profiles ->
            if (profiles.isEmpty()) Text("Add or restore a supplier account before linking this receipt.")
            profiles.take(visible).forEach { profile ->
                OperationsCheck(selected?.id == profile.id, { selected = if (it) profile else null; reviewed = false },
                    "${profile.details.name} · ${profile.details.phone ?: "No phone recorded"} · Account ${profile.id.takeLast(8)}")
            }
            if (profiles.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show more accounts") }
        }
        if (reviewed) Text("Link this receipt permanently to ${selected?.details?.name} (${selected?.id?.takeLast(8)}). Review the supplier identity before saving.")
    }
}
