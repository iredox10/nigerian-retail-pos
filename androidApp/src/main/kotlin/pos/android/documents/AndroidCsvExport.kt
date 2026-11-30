package pos.android.documents

import pos.data.PosRepository
import pos.domain.*
import java.math.BigDecimal
import java.time.Instant
import java.io.OutputStream
import pos.output.CsvData

/** Typed text and numeric cells prevent untrusted spreadsheet formulas without changing signed amounts. */
sealed interface AndroidCsvCell {
    data class Text(val value: String): AndroidCsvCell
    data class Number(val value: String): AndroidCsvCell {
        init { require(value.matches(Regex("-?\\d+(\\.\\d+)?"))) { "CSV numbers must be plain decimals." } }
    }
}

enum class AndroidCsvKind(val label: String, val requiredPermission: StaffPermission, val scopeNote: String) {
    SALES("Sales", StaffPermission.VIEW_SALES, "Original saved receipts across all recorded dates. Cash, customer credit and manually recorded unconfirmed external amounts remain separate. Later payments and returns do not rewrite original sales."),
    STOCK("Stock", StaffPermission.MANAGE_STOCK, "Current catalogue and on-hand quantities, including archived items. This is a snapshot taken when the preview was generated, not historical stock valuation."),
    CUSTOMERS("Customers", StaffPermission.MANAGE_CUSTOMERS, "Current names, contact details, credit limits and debt. This is a current snapshot, not a dated customer statement."),
    CASH("Cash movements", StaffPermission.MANAGE_MONEY, "Signed actual cash movement records across all dates and shifts, including unassigned entries. Opening counts are separate; this is not the current drawer balance."),
    STOCK_RECEIPTS("Stock received", StaffPermission.MANAGE_STOCK, "Original stock receipts across all recorded dates. Item names, buying units, unit conversions, buying costs, cash and supplier credit remain as recorded at receipt; later supplier payments do not rewrite purchase cash or credit."),
    STOCK_MOVEMENTS("Stock movements", StaffPermission.MANAGE_STOCK, "All recorded stock movements, including archived goods. Signed changes use the item's base unit and retain original movement and source IDs. Item names are current. Unknown legacy opening stock is marked unknown and is not invented."),
    LOW_STOCK("Low stock", StaffPermission.MANAGE_STOCK, "Current active goods at or below their configured low-stock reminder level. Goods without a reminder and archived goods are excluded. This snapshot does not reconstruct low stock on an earlier date."),
    PAYMENT_ASSIGNMENTS("Payment assignments", StaffPermission.MANAGE_CUSTOMERS, "All original assignments of customer payments to credit receipts, including assignments later undone. Original payment, receipt and assignment IDs remain visible alongside current status and any correction reason. Assigning or undoing an assignment does not receive or refund cash."),
    ASSIGNMENT_CORRECTIONS("Assignment corrections", StaffPermission.MANAGE_CUSTOMERS, "All recorded assignment corrections with original assignment/customer IDs, recorded reasons and correction times. These events undo an assignment; they do not delete the original payment, reverse received cash or forgive customer debt."),
}

data class AndroidCsvExport(
    val tenantId: String, val kind: AndroidCsvKind, val generatedAt: String, val rowCount: Int,
    val csv: String, val previewCsv: String,
)

object AndroidCsvCodec {
    fun encode(headers: List<String>, rows: List<List<AndroidCsvCell>>): String {
        require(headers.isNotEmpty() && rows.all { it.size == headers.size }) { "CSV rows must match their columns." }
        fun quote(value: String) = "\"${value.replace("\"", "\"\"")}\""
        fun text(value: String): String {
            val first = value.dropWhile { it.isWhitespace() || it == '\uFEFF' }.firstOrNull()
            return if (first in listOf('=', '+', '-', '@') || value.firstOrNull() in listOf('\t', '\r', '\n')) "'$value" else value
        }
        return buildString {
            append(headers.joinToString(",") { quote(text(it)) }); append("\r\n")
            rows.forEach { row ->
                append(row.joinToString(",") { cell -> quote(when(cell) {is AndroidCsvCell.Text -> text(cell.value); is AndroidCsvCell.Number -> cell.value}) })
                append("\r\n")
            }
        }
    }
    fun amount(minor: Long): AndroidCsvCell.Number = AndroidCsvCell.Number(BigDecimal.valueOf(minor, 2).toPlainString())
    fun sales(tenantId: String, values: List<Sale>): Pair<List<String>, List<List<AndroidCsvCell>>> {
        require(values.all { it.tenantId == tenantId }) { "Sales include another shop." }
        return listOf("Sale ID", "Recorded at UTC", "Original sale total NGN", "Cash applied at sale NGN", "Original customer credit NGN", "Customer ID", "Agreed repayment due date WAT", "External amount recorded NGN", "External recording status", "External references", "Cash given NGN", "Change at sale NGN", "Sale note", "Order ID", "Order deposit applied NGN") to values.map { sale ->
            listOf(t(sale.id), t(sale.createdAt), amount(sale.totalMinor), amount(sale.cashMinor), amount(sale.creditMinor), t(sale.customerId.orEmpty()), t(sale.dueDate.orEmpty()), amount(sale.externalRecordedMinor),
                t(if(sale.externalPayments.isEmpty()) "" else "Manually recorded - unconfirmed"), t(sale.externalPayments.joinToString("; ") { "${it.method}: ${it.reference} @ ${it.receivingAccount} = ${BigDecimal.valueOf(it.amountMinor,2).toPlainString()} NGN" }),
                sale.cashGivenMinor?.let(::amount) ?: t(""), sale.changeMinor?.let(::amount) ?: t(""), t(sale.note.orEmpty()), t(sale.orderPayment?.orderId.orEmpty()), sale.orderPayment?.depositMinor?.let(::amount) ?: t(""))
        }
    }
    fun products(tenantId: String, values: List<Product>): Pair<List<String>, List<List<AndroidCsvCell>>> {
        require(values.all { it.tenantId == tenantId }) { "Stock includes another shop." }
        return listOf("Product ID", "Current name", "Stock unit", "Current selling price NGN", "Current stock quantity", "Quantity decimal places", "Barcode", "Archived", "SKU", "Category", "Brand", "Aliases", "Favourite") to values.map {
            listOf(t(it.id),t(it.name),t(it.unit),amount(it.priceMinor),AndroidCsvCell.Number(it.stockLabel),AndroidCsvCell.Number(it.quantityPrecision.toString()),t(it.barcode.orEmpty()),t(it.archived.toString()),t(it.sku.orEmpty()),t(it.category.orEmpty()),t(it.brand.orEmpty()),t(it.aliases.joinToString(" | ")),t(it.favourite.toString()))
        }
    }
    fun customers(tenantId: String, values: List<Customer>): Pair<List<String>, List<List<AndroidCsvCell>>> {
        require(values.all { it.tenantId == tenantId }) { "Customers include another shop." }
        return listOf("Customer ID", "Current name", "Current debt NGN", "Phone", "Address", "Credit limit NGN (blank means no limit)") to values.map {
            listOf(t(it.id),t(it.name),amount(it.balanceMinor),t(it.phone.orEmpty()),t(it.address.orEmpty()),it.creditLimitMinor?.let(::amount) ?: t(""))
        }
    }
    fun cash(tenantId: String, values: List<CashEntry>): Pair<List<String>, List<List<AndroidCsvCell>>> {
        require(values.all { it.tenantId == tenantId }) { "Cash records include another shop." }
        return listOf("Entry ID", "Recorded at UTC", "Shift ID (blank means unassigned)", "Kind", "Description", "Signed cash movement NGN") to values.map {
            listOf(t(it.id),t(it.createdAt),t(it.shiftId.orEmpty()),t(it.kind),t(it.description),amount(it.amountMinor))
        }
    }
    private fun t(value: String) = AndroidCsvCell.Text(value)
}

/** A consistent local read; no generated amount or export action changes the financial records. */
fun PosRepository.prepareAndroidCsv(tenantId: String, kind: AndroidCsvKind): AndroidCsvExport = featureRead(tenantId, StaffPermission.VIEW_REPORTS) {
    featureRead(tenantId, kind.requiredPermission) {
        fun snapshot(count:Int,csv:String,preview:String)=AndroidCsvExport(tenantId,kind,Instant.now().toString(),count,csv,preview)
        fun rows(value:Pair<List<String>,List<List<AndroidCsvCell>>>):AndroidCsvExport {
            val (headers,records)=value
            return snapshot(records.size,AndroidCsvCodec.encode(headers,records),AndroidCsvCodec.encode(headers,records.take(20)))
        }
        when(kind) {
            AndroidCsvKind.SALES -> rows(AndroidCsvCodec.sales(tenantId, sales(tenantId)))
            AndroidCsvKind.STOCK -> rows(AndroidCsvCodec.products(tenantId, products(tenantId, true)))
            AndroidCsvKind.CUSTOMERS -> rows(AndroidCsvCodec.customers(tenantId, customers(tenantId)))
            AndroidCsvKind.CASH -> rows(AndroidCsvCodec.cash(tenantId, cashEntries(tenantId)))
            AndroidCsvKind.STOCK_RECEIPTS -> {
                val values=stockReceipts(tenantId)
                snapshot(values.size,CsvData.stockReceipts(tenantId,values),CsvData.stockReceipts(tenantId,values.take(20)))
            }
            AndroidCsvKind.STOCK_MOVEMENTS -> {
                val goods=products(tenantId,true)
                val values=goods.flatMap {inventoryMovements(tenantId,it.id)}
                snapshot(values.size,CsvData.inventoryMovements(tenantId,goods,values),CsvData.inventoryMovements(tenantId,goods,values.take(20)))
            }
            AndroidCsvKind.LOW_STOCK -> {
                val values=lowStockProducts(tenantId)
                snapshot(values.size,CsvData.products(tenantId,values),CsvData.products(tenantId,values.take(20)))
            }
            AndroidCsvKind.PAYMENT_ASSIGNMENTS -> {
                val values=repaymentAllocations(tenantId,includeReversed=true)
                val corrections=allocationReversals(tenantId)
                val preview=values.take(20)
                val previewIds=preview.map {it.id}.toSet()
                snapshot(values.size,CsvData.repaymentAllocations(tenantId,values,corrections),CsvData.repaymentAllocations(tenantId,preview,corrections.filter {it.allocationId in previewIds}))
            }
            AndroidCsvKind.ASSIGNMENT_CORRECTIONS -> {
                val values=allocationReversals(tenantId)
                snapshot(values.size,CsvData.allocationReversals(tenantId,values),CsvData.allocationReversals(tenantId,values.take(20)))
            }
        }
    }
}
fun PosRepository.authorizeAndroidCsvSave(tenantId: String, export: AndroidCsvExport) = featureRead(tenantId, StaffPermission.VIEW_REPORTS) {
    require(export.tenantId == tenantId) { "Choose a preview from this shop." }
    featureRead(tenantId, export.kind.requiredPermission) { Unit }
}

/** The document is opened only after both report and dataset permissions are rechecked. */
fun PosRepository.saveAndroidCsv(tenantId:String,export:AndroidCsvExport,open:()->OutputStream)=featureRead(tenantId,StaffPermission.VIEW_REPORTS) {
    authorizeAndroidCsvSave(tenantId,export)
    open().use {output ->output.write(export.csv.toByteArray(Charsets.UTF_8));output.flush()}
}
