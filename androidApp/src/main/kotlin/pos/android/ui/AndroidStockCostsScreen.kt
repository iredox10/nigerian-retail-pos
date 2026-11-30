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
import pos.android.documents.authorizeAndroidStockCostsExport
import pos.android.documents.authorizeAndroidPurchasePricesExport
import pos.data.*
import pos.domain.*
import pos.output.InventoryCostingCsv
import pos.output.PurchaseCostCsv
import pos.ui.components.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Composable
internal fun AndroidStockCostsScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit) = key(tenantId) {
    var date by rememberSaveable { mutableStateOf(LocalDate.now(ZoneId.of("Africa/Lagos")).toString()) }
    var revision by remember { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<InventoryItemCost?>(null) }
    var ledger by remember { mutableStateOf<InventoryItemCost?>(null) }
    var purchases by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val loaded = operationsLoad(repo, tenantId, date to revision) {
        require(isValidCreditDueDate(date)) { "Enter a valid WAT date as YYYY-MM-DD." }
        repo.inventoryCosting(tenantId, LocalDate.parse(date)) to repo.canSetOpeningInventoryCost(tenantId)
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            SectionHeader("Stock value & costs", "FIFO purchase basis · saved local records")
            PosTextField(date, { date = it }, "Through WAT date (YYYY-MM-DD)")
            Text("Earlier lots are consumed first. Values use saved buying totals and the latest owner-declared opening cost, including in historical reviews. Delivery allocations stay separate. This is not complete profit.")
            OutlinedButton(onClick = { revision++ }) { Text("Refresh costs") }
            OutlinedButton(onClick = { purchases = true }) { Text("Purchase prices and supplier comparison") }
            OperationsLoadState(loaded, "stock costs", { revision++ })
            notice?.let { InlineNotice(it, tone = NoticeTone.Success) }
        }
        loaded?.getOrNull()?.let { (report, canEdit) ->
            item {
                OperationsCard {
                    Text("Through ${report.through} · inclusive WAT date", style = MaterialTheme.typography.titleMedium)
                    LabelValueRow("Stock value", report.stockValueMinor?.let(::money) ?: "Unavailable · incomplete cost coverage", emphasized = true)
                    LabelValueRow("COGS after returns", report.netSalesCogsMinor?.let(::money) ?: "Unavailable · incomplete cost coverage")
                    LabelValueRow("Non-restocked return losses", report.nonRestockedReturnCostMinor?.let(::money) ?: "Unavailable · incomplete cost coverage")
                    LabelValueRow("Delivery allocations · separate", money(report.landedCostsExcludedMinor))
                    Text("Cost coverage ${report.items.count { it.stockValueMinor != null }} of ${report.items.size} items. Missing costs stay unknown; no selling price is substituted.")
                    AndroidReviewedCsvSave(repo, tenantId, StaffPermission.VIEW_REPORTS, "Preview all stock costs and sources CSV", "stock-costs-${report.through}.csv", authorize = { repo.authorizeAndroidStockCostsExport(tenantId) }) {
                        repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { InventoryCostingCsv.review(report) }
                    }
                }
                PosTextField(search, { search = it }, "Find an item")
            }
            val matching = report.items.filter { it.product.matchesCatalogueSearch(search) }
            if (matching.isEmpty()) item { Text("No matching stock items at this date.") }
            items(matching, key = { it.product.id }) { row ->
                OperationsCard {
                    Text(row.product.name, style = MaterialTheme.typography.titleMedium)
                    LabelValueRow("On hand at review date", row.quantityScaled?.let { "${quantityLabel(it, row.product.quantityPrecision)} ${row.product.unit}" } ?: "Unavailable")
                    LabelValueRow("Stock value", row.stockValueMinor?.let(::money) ?: "Unavailable")
                    LabelValueRow("Original-sale COGS", row.originalSalesCogsMinor?.let(::money) ?: "Unavailable")
                    LabelValueRow("Cost restored by returns", row.restoredReturnCostMinor?.let(::money) ?: "Unavailable")
                    LabelValueRow("Non-restocked return losses", row.nonRestockedReturnCostMinor?.let(::money) ?: "Unavailable")
                    LabelValueRow("COGS after returns", row.netSalesCogsMinor?.let(::money) ?: "Unavailable")
                    row.openingBasis?.let { Text("Opening cost ${money(it.totalCostMinor)} · Declaration ${it.version}") }
                    row.gaps.forEach { Text(it) }
                    OutlinedButton(onClick = { ledger = row }) { Text("View source ledger") }
                    if (canEdit && row.product.openingStock != null && row.product.createdAt != null) OutlinedButton(onClick = { editing = row }) { Text("Declare opening cost and view history") }
                    if (!canEdit) Text("An owner with staff-management permission can declare opening costs.")
                }
            }
        }
    }
    ledger?.let { row -> AndroidCostSourceLedger(row, { ledger = null }) }
    editing?.let { row -> key(row.product.id, row.openingBasis?.version) {
        AndroidOpeningCostDeclaration(repo, tenantId, row, { editing = null }) { editing = null; revision++; notice = "Opening cost declaration saved with history."; onChanged() }
    } }
    if (purchases) AndroidPurchaseCostHistory(repo, tenantId, { purchases = false })
}

@Composable
private fun AndroidCostSourceLedger(row: InventoryItemCost, dismiss: () -> Unit) {
    var visible by remember { mutableIntStateOf(20) }
    OperationsDialog("Stock cost source ledger", dismiss, "Close", action = { dismiss() }) {
        Text(row.product.name, style = MaterialTheme.typography.titleMedium)
        Text("Latest sources first. Full source ledger is included in the stock-cost CSV. Unknown source costs remain unavailable.")
        if (row.ledger.isEmpty()) Text("No source movements at this date.")
        row.ledger.asReversed().take(visible).forEach { event ->
            HorizontalDivider()
            Text("${event.kind} · ${supplierEventTime(event.createdAt)}")
            Text("Source ${event.sourceId}")
            LabelValueRow("Quantity", "${quantityLabel(event.quantityScaled, row.product.quantityPrecision)} ${row.product.unit}")
            LabelValueRow("Source cost", event.costMinor?.let(::money) ?: "Unavailable")
            Text(event.detail)
        }
        if (row.ledger.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show earlier sources") }
    }
}

@Composable
private fun AndroidOpeningCostDeclaration(repo: PosRepository, tenantId: String, row: InventoryItemCost, dismiss: () -> Unit, saved: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf(row.openingBasis?.totalCostMinor?.let { BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var reviewed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var visible by remember { mutableIntStateOf(20) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.openingInventoryCostHistory(tenantId, row.product.id) }
    OperationsDialog("Declare total opening cost", dismiss, if (reviewed) "Save opening cost declaration" else "Review opening cost", action = {
        val value = requireNotNull(parseNaira(amount)) { "Enter a non-negative total opening cost in naira. An actual zero must be entered as 0." }
        require(value >= 0 && reason.trim().length in 3..500 && reason.trim().none { it.isISOControl() }) { "Enter a non-negative cost and a reason from 3 to 500 printable characters." }
        if (!reviewed) {
            withContext(Dispatchers.IO) {
                require(repo.canSetOpeningInventoryCost(tenantId)) { "Owner permission is required to declare opening cost." }
                require(repo.openingInventoryCostHistory(tenantId, row.product.id).lastOrNull()?.version == row.openingBasis?.version) { "Opening cost changed. Reopen the item and review its latest declaration." }
            }
            reviewed = true
        } else {
            try {
                withContext(Dispatchers.IO) { repo.saveOpeningInventoryCost(tenantId, row.product.id, value, row.openingBasis?.version ?: 0, reason, operation) }
                saved()
            } catch (failure: Exception) { reviewed = false; throw failure }
        }
    }) {
        Text(row.product.name, style = MaterialTheme.typography.titleMedium)
        Text("Original opening quantity: ${row.product.openingStock?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }} ${row.product.unit}")
        Text("Enter the total buying value of that original quantity. New declarations recalculate historical reviews and retain earlier declarations and reasons. No stock, cash or debt is posted.")
        PosTextField(amount, { amount = it; reviewed = false }, "Total opening-stock cost (₦)")
        PosTextField(reason, { reason = it; reviewed = false }, "Source or reason for this cost")
        if (reviewed) LabelValueRow("Total opening cost to declare", money(requireNotNull(parseNaira(amount))), emphasized = true)
        OperationsLoadState(loaded, "opening-cost history", { revision++ })
        loaded?.getOrNull()?.let { history ->
            if (history.isEmpty()) Text("No opening cost declaration recorded.")
            history.asReversed().take(visible).forEach { event ->
                HorizontalDivider()
                Text("Declaration ${event.version} · ${supplierEventTime(event.createdAt)}")
                LabelValueRow("Total opening cost", money(event.totalCostMinor))
                Text(event.reason)
            }
            if (history.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show earlier declarations") }
        }
    }
}

@Composable
private fun AndroidPurchaseCostHistory(repo: PosRepository, tenantId: String, dismiss: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var visible by remember { mutableIntStateOf(20) }
    var search by rememberSaveable { mutableStateOf("") }
    var comparison by remember { mutableStateOf<PurchaseCostRecord?>(null) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.purchaseCostHistory(tenantId) to repo.landedCostTotalsForPurchases(tenantId) }
    OperationsDialog(if (comparison == null) "Purchase cost history" else "Compare supplier prices", dismiss, "Close", action = { dismiss() }) {
        Text("Prices use each receipt’s saved buying-unit conversion. Approximate stock-unit prices are rounded to the nearest kobo. Comparison uses only explicitly linked supplier identities.")
        PosTextField(search, { search = it; visible = 20 }, "Find a purchase or supplier")
        comparison?.let { Text("Latest saved price per supplier for ${it.receipt.productName}"); TextButton(onClick = { comparison = null; visible = 20 }) { Text("Back to all purchases") } }
        OperationsLoadState(loaded, "purchase costs", { revision++ })
        loaded?.getOrNull()?.let { (records, landed) ->
            val selected = comparison
            val rows = (if (selected == null) records else records.latestSupplierPrices(tenantId, selected.receipt.productId, selected.receipt.baseUnit))
                .filter { it.receipt.productName.contains(search, true) || it.receipt.supplierName.contains(search, true) || it.supplier?.details?.name?.contains(search, true) == true || it.receipt.id.contains(search, true) }
            if (rows.isEmpty()) Text("No matching purchases. Supplier comparison requires explicitly linked receipts.")
            rows.take(visible).forEach { row ->
                val receipt = row.receipt
                HorizontalDivider()
                Text(receipt.productName, style = MaterialTheme.typography.titleMedium)
                Text(supplierEventTime(receipt.createdAt))
                Text("Original supplier: ${receipt.supplierName}")
                Text("Account: ${row.supplier?.details?.name ?: "Unlinked historical name"}")
                LabelValueRow("Received", "${receipt.quantityLabel} ${receipt.unit}")
                LabelValueRow("Receipt unit price", "${money(receipt.unitCostMinor)} / ${receipt.unit}")
                LabelValueRow("${if (row.baseCostIsRounded) "Approx. " else ""}Stock-unit price", "${money(row.roundedBaseCostMinor)} / ${receipt.baseUnit}")
                if (receipt.purchaseUnitId != null) Text("1 ${receipt.unit} = ${receipt.baseUnitsPerUnit} ${receipt.baseUnit}")
                if (selected == null) landed[receipt.id]?.takeIf { it > 0 }?.let { LabelValueRow("Delivery allocations · separate", money(it)) }
                Text("Receipt ${receipt.id}")
                if (selected == null) TextButton(onClick = { comparison = row; visible = 20 }) { Text("Compare suppliers") }
            }
            if (rows.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show more purchases") }
            AndroidReviewedCsvSave(repo, tenantId, StaffPermission.MANAGE_STOCK, "Preview displayed purchase prices CSV", "purchase-prices.csv", authorize = { repo.authorizeAndroidPurchasePricesExport(tenantId) }) {
                repo.featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) { PurchaseCostCsv.encode(tenantId, rows) }
            }
        }
    }
}
