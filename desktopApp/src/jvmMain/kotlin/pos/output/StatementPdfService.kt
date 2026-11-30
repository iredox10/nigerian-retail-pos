package pos.output

import pos.domain.Tenant
import pos.domain.money
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Printable views of reconciled local history; exporting never records a financial event. */
object StatementPdfService {
    private val wat=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'WAT'").withZone(ZoneId.of("Africa/Lagos"))
    private fun date(value:String)=wat.format(Instant.parse(value))

    fun customer(tenant:Tenant,value:DatedCustomerStatement):String = BusinessDocumentText.customerStatement(tenant,value)

    fun supplier(tenant:Tenant,value:SupplierAccountStatement):String {
        val profile=value.profile;val statement=value.statement
        require(profile.tenantId==tenant.id) {"Supplier statement belongs to another shop."}
        require(SupplierAccountStatementService.build(profile,value.links,value.receipts,value.payments,statement.from,statement.through,value.returns,value.credits)==value) {"Supplier statement has inconsistent history or totals."}
        val receipts=value.receipts.associateBy {it.id}
        return buildString {
            appendLine(tenant.name);appendLine("SUPPLIER STATEMENT")
            appendLine("Shop ID: ${tenant.id}");appendLine("Supplier account ID: ${profile.id}")
            appendLine("Current supplier name: ${profile.details.name}")
            appendLine("Current phone: ${profile.details.phone ?: "Not recorded"}")
            appendLine("Current contact person: ${profile.details.contactPerson ?: "Not recorded"}")
            appendLine("Current address: ${profile.details.address ?: "Not recorded"}")
            appendLine("Current payment terms: ${profile.details.paymentTerms ?: "Not recorded"}")
            appendLine("Contact details above are current. Each activity retains its receipt's historical supplier name.")
            appendLine("Only purchases explicitly linked to this supplier account are included.")
            appendLine("Period: ${statement.from} through ${statement.through} (inclusive WAT)")
            appendLine("Opening amount owed: ${money(statement.openingMinor)}");appendLine()
            if(statement.events.isEmpty()) appendLine("No linked purchases, payments or returns recorded in this period.")
            statement.events.forEach {event ->
                appendLine("${date(event.createdAt)} | ${event.activity}")
                appendLine("Source ID: ${event.id}");appendLine("Stock receipt ID: ${event.receiptId}")
                appendLine("Supplier name saved on receipt: ${receipts.getValue(event.receiptId).supplierName}")
                when {
                    event.isReturn -> {
                        appendLine("Purchase return credit: ${money(event.returnCreditMinor)}")
                        if (event.returnCashMinor > 0) appendLine("Cash received on return: ${money(event.returnCashMinor)}")
                    }
                    event.creditNoteMinor != 0L -> appendLine("Credit note adjustment: ${money(event.creditNoteMinor)}")
                    event.laterPaymentMinor > 0 -> appendLine("Later cash payment: ${money(event.laterPaymentMinor)}")
                    else -> {
                        appendLine("Purchase total: ${money(event.purchaseMinor)}")
                        appendLine("Cash paid at receipt: ${money(event.paidAtReceiptMinor)}")
                    }
                }
                appendLine("Amount owed after activity: ${money(event.balanceAfterMinor)}");appendLine()
            }
            appendLine("Purchases in period: ${money(statement.purchasesMinor)}")
            appendLine("Cash paid at receipt in period: ${money(statement.paidAtReceiptMinor)}")
            appendLine("Later payments in period: ${money(statement.laterPaymentsMinor)}")
            appendLine("Purchase return credits in period: ${money(statement.returnCreditsMinor)}")
            if (statement.returnCashMinor > 0) appendLine("Cash received on returns in period: ${money(statement.returnCashMinor)}")
            appendLine("Closing amount owed: ${money(statement.closingMinor)}")
            appendLine("Closing amount owed is through the selected WAT end date.")
            appendLine("Current outstanding, all saved dates: ${money(statement.currentOutstandingMinor)}")
            appendLine("Statement of saved local records. Exporting does not record a purchase or payment.")
        }
    }

    fun exportCustomer(tenant:Tenant,value:DatedCustomerStatement):File? =
        PdfDocumentService.export(customer(tenant,value),PdfDocumentKind.CUSTOMER_STATEMENT)
    fun exportSupplier(tenant:Tenant,value:SupplierAccountStatement):File? =
        PdfDocumentService.export(supplier(tenant,value),PdfDocumentKind.SUPPLIER_STATEMENT)
}
