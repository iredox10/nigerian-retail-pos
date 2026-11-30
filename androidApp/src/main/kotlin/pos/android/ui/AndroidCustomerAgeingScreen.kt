package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pos.android.documents.authorizeAndroidCustomerAgeingExport
import pos.data.*
import pos.domain.*
import pos.output.*
import pos.ui.components.*
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun AndroidCustomerAgeingScreen(repo: PosRepository, tenantId: String) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    val today = remember(revision) { LocalDate.now(ZoneId.of("Africa/Lagos")) }
    var historical by rememberSaveable { mutableStateOf(false) }
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    var customBands by rememberSaveable { mutableStateOf(false) }
    var bands by rememberSaveable { mutableStateOf("7,30,60,90") }
    var search by rememberSaveable { mutableStateOf("") }
    var pastDueOnly by rememberSaveable { mutableStateOf(false) }
    var receipts by remember { mutableStateOf<CreditReviewRow?>(null) }
    val schedule = remember(bands) { runCatching { AgeingSchedule.parse(bands) } }
    val reviewDate = remember(date, historical, today) { runCatching {
        if (!historical) today else {
            require(isValidCreditDueDate(date)) { "Enter a valid date as YYYY-MM-DD." }
            LocalDate.parse(date).also { require(!it.isAfter(today)) { "Choose today or an earlier WAT date." } }
        }
    } }
    val loaded = operationsLoad(repo, tenantId, Triple(historical, date, revision)) {
        repo.featureRead(tenantId, StaffPermission.MANAGE_CUSTOMERS) {
            val day = reviewDate.getOrThrow()
            val adjustments = debtAdjustments(tenantId)
            if (historical) HistoricalCreditService.build(tenantId, customers(tenantId), sales(tenantId), repayments(tenantId),
                repaymentAllocations(tenantId, includeReversed = true), allocationReversals(tenantId), day, creditReturnReductions(tenantId), adjustments).rows
            else DebtAgeingService.build(tenantId, customers(tenantId), sales(tenantId), repayments(tenantId), day,
                repaymentAllocations(tenantId), creditReturnReductions(tenantId), adjustments)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            SectionHeader("Customer debt ageing", if (historical) "Recorded history through $date · WAT" else "Current saved balances · $today · WAT")
            OperationsCheck(historical, { historical = it }, "Review an earlier date")
            if (historical) {
                PosTextField(date, { date = it }, "Include records through (YYYY-MM-DD)")
                Text("Balances use actions recorded by the end of that WAT date. Later payments and assignment corrections are excluded. Customer names and contact details are current.")
            }
            Text("Exact overdue amounts need payments assigned to receipts. Unassigned payments already reduce customer debt, but cannot silently settle specific receipts. No due date is assumed for undated debt.")
            OperationsCheck(customBands, { customBands = it }, "Change ageing bands")
            if (customBands) PosTextField(bands, { bands = it }, "Increasing late-day limits, for example 15,45")
            schedule.exceptionOrNull()?.let { InlineNotice("Check the ageing bands", it.message.orEmpty(), NoticeTone.Warning) }
            PosTextField(search, { search = it }, "Find a customer by name or phone")
            OperationsCheck(pastDueOnly, { pastDueOnly = it }, "Customers with unpaid receipts past their due date")
            OutlinedButton(onClick = { revision++ }) { Text("Refresh ageing") }
            OperationsLoadState(loaded, "customer ageing", { revision++ })
        }
        loaded?.getOrNull()?.let { rows ->
            val day = reviewDate.getOrThrow()
            item {
                schedule.getOrNull()?.let { selectedSchedule ->
                    AndroidReviewedCsvSave(repo, tenantId, StaffPermission.MANAGE_CUSTOMERS, "Preview all customer ageing CSV", "customer-ageing-$day.csv", authorize = { repo.authorizeAndroidCustomerAgeingExport(tenantId) }) {
                        repo.featureRead(tenantId, StaffPermission.VIEW_SALES) { ConfigurableAgeingService.csv(tenantId, rows, day, selectedSchedule, historical) }
                    }
                    Text("Export includes all customer debts in this review, including those hidden by the name and past-due filters. Saved local records only; other devices may have unshared work.")
                }
            }
            val matching = rows.filter { row ->
                (row.customer.name.contains(search, true) || row.customer.phone?.contains(search) == true) &&
                    (!pastDueOnly || row.invoiceBalances.any { it.remainingMinor > 0 && it.sale.dueDate?.let { due -> LocalDate.parse(due).isBefore(day) } == true })
            }
            if (matching.isEmpty()) item { Text("No matching customer debts. Review another date or clear the filters.") }
            items(matching, key = { it.customer.id }) { row ->
                OperationsCard {
                    Text(row.customer.name, style = MaterialTheme.typography.titleMedium)
                    Text(row.customer.phone ?: "Phone not recorded")
                    LabelValueRow(if (historical) "Debt at selected date" else "Current debt · all recorded dates", money(row.currentDebtMinor), emphasized = true)
                    LabelValueRow("Repayments included in review", money(row.repaymentsTotalMinor))
                    LabelValueRow("Payments not assigned to receipts", money(row.unallocatedRepaymentsMinor))
                    schedule.getOrNull()?.let { selectedSchedule ->
                        val values = ConfigurableAgeingService.amounts(row, day, selectedSchedule)
                        if (values == null) InlineNotice("Exact ageing unavailable", "Payments of ${money(row.unallocatedRepaymentsMinor)} were unassigned at this review date. Assign existing payments in customer history; this analysis does not make assignments.", NoticeTone.Warning)
                        else selectedSchedule.labels.forEachIndexed { index, label -> LabelValueRow(label, money(values[index])) }
                    }
                    Text("Due today or later and undated debt remain separate from days-late bands.")
                    OutlinedButton(onClick = { receipts = row }) { Text("Review unpaid receipt balances") }
                }
            }
        }
    }
    receipts?.let { row ->
        var visible by remember(row.customer.id) { mutableIntStateOf(20) }
        val unpaid = row.invoiceBalances.filter { it.remainingMinor > 0 }
        OperationsDialog("Unpaid receipt balances", { receipts = null }, "Close", action = { receipts = null }) {
            Text(row.customer.name, style = MaterialTheme.typography.titleMedium)
            Text(if (row.unallocatedRepaymentsMinor > 0) "These receipt balances are before unassigned payments. The customer debt already includes those payments." else "Balances reflect explicit assignments, credit returns and debt corrections included in the review.")
            unpaid.take(visible).forEach { balance ->
                HorizontalDivider()
                Text("Receipt ${balance.sale.id.takeLast(8)}")
                Text(balance.sale.dueDate?.let { "Agreed due date $it" } ?: "No agreed due date")
                LabelValueRow("Remaining on receipt", money(balance.remainingMinor))
            }
            if (unpaid.size > visible) TextButton(onClick = { visible += 20 }) { Text("Show more receipts") }
        }
    }
}
