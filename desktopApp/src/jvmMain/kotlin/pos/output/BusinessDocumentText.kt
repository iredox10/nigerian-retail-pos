package pos.output

import pos.domain.*
import pos.data.quotationExpired
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Portable saved-record wording shared by installed clients; no transaction is posted. */
enum class BusinessDocumentKind(val heading: String, val referencePrefix: String) {
    QUOTATION("QUOTATION", "Quotation: "),
    SALES_INVOICE("SALES INVOICE", "Invoice: "),
    DELIVERY_NOTE("DELIVERY NOTE", "Delivery note: "),
    CREDIT_NOTE("CREDIT NOTE", "Credit note: ")
}
private fun businessDocumentDate(iso: String): String = runCatching {
    DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm 'WAT'", java.util.Locale.UK)
        .withZone(ZoneId.of("Africa/Lagos")).format(Instant.parse(iso))
}.getOrDefault(iso)

object BusinessDocumentText {
    private val wat=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss 'WAT'").withZone(ZoneId.of("Africa/Lagos"))
    fun quotation(tenant:Tenant,quote:Quotation,now:Instant=Instant.now()):String {
        require(tenant.id==quote.tenantId) {"Quotation belongs to another shop."}
        return buildString {
            appendLine(tenant.name);appendLine("QUOTATION")
            appendLine("Quotation: ${quote.id} | revision ${quote.version}")
            appendLine("Shop ID: ${tenant.id}")
            appendLine("Status saved on this revision: ${quote.status.name.lowercase().replaceFirstChar {it.uppercase()}}")
            appendLine("First issued: ${wat.format(Instant.parse(quote.createdAt))}")
            appendLine("Revision recorded: ${wat.format(Instant.parse(quote.updatedAt))}")
            appendLine("Valid through: ${quote.expiresOn} (whole day, WAT)")
            if(quotationExpired(quote.expiresOn,now)) appendLine("This quotation's expiry date has passed.")
            appendLine("Terms and contact details below are frozen for this revision. The shop name above is current.")
            quote.customer?.let {customer ->
                appendLine("Quoted customer/contact: ${customer.name}")
                customer.customerId?.let {appendLine("Customer ID: $it")}
                customer.phone?.let {appendLine("Quoted phone: $it")}
                customer.address?.let {appendLine("Quoted address: $it")}
            } ?: appendLine("Customer/contact: Not recorded")
            appendLine()
            quote.lines.forEachIndexed {index,line ->
                appendLine("${index+1}. ${line.productName}")
                appendLine("Goods ID: ${line.productId}")
                appendLine("${line.quantityLabel} ${line.sellingUnit} x ${money(line.agreedUnitPriceMinor)} = ${money(line.totalMinor)}")
                if(line.sellingUnitId!=null) appendLine("Agreed pack: 1 ${line.sellingUnit} = ${line.baseUnitsPerUnit} ${line.baseUnit}")
            }
            appendLine();appendLine("Agreed quotation total: ${money(quote.totalMinor)}")
            if(quote.notes.isNotEmpty()) {appendLine();appendLine("Agreed notes: ${quote.notes}")}
            quote.saleId?.let {appendLine("Separate completed sale ID: $it")}
            appendLine();appendLine("Issuing or accepting this quotation does not reserve stock, take payment or create debt.")
            appendLine("Keep the quotation ID and revision when discussing these terms. Later revisions are separate saved records.")
        }
    }

    fun invoice(tenant: Tenant, sale: Sale, profile: ReceiptProfileSnapshot?, customer: Customer? = null): String =
        buildString {
            appendHeader(tenant, sale, profile, customer, BusinessDocumentKind.SALES_INVOICE, "INV-${sale.id}")
            sale.lines.forEach { line ->
                appendLine(line.product.name)
                appendLine("  ${line.quantityLabel} ${line.sellingUnit} × ${money(line.unitPriceMinor)}")
                if (line.baseUnitsPerUnit > 1) appendLine("  1 ${line.sellingUnit} = ${line.baseUnitsPerUnit} ${line.product.unit}")
                if (line.discountTotalMinor > 0) appendLine("  Discount: ${money(line.discountTotalMinor)}")
                appendLine("  Line total: ${money(line.totalMinor)}")
            }
            appendLine()
            val discount = cartDiscountTotal(sale.lines)
            if (discount > 0) {
                appendLine("Before discounts: ${money(cartSubtotal(sale.lines))}")
                appendLine("Total discounts: ${money(discount)}")
            }
            appendLine("Invoice total: ${money(sale.totalMinor)}")
            appendLine("Cash applied at sale: ${money(sale.cashMinor)}")
            sale.exchange?.let { exchange ->
                appendLine("Value from the exchange: ${money(exchange.amountMinor)}")
                appendLine("Original receipt: ${exchange.linkedReceiptId}")
            }
            sale.orderPayment?.let { payment ->
                appendLine("Customer order: ${payment.orderId}")
                appendLine("Order deposit applied: ${money(payment.depositMinor)}")
            }
            sale.externalPayments.forEach { payment ->
                appendLine("${payment.label}: ${money(payment.amountMinor)}")
                appendLine("  Payment reference: ${payment.reference}")
            }
            if (sale.creditMinor > 0) {
                appendLine("Customer owed at sale: ${money(sale.creditMinor)}")
                sale.dueDate?.let { appendLine("Repayment due date agreed at sale: $it (WAT)") }
            }
            sale.note?.let { appendLine("Sale note: $it") }
            appendLine()
            appendLine("Original sale amounts. See the saved receipt or customer statement for later activity.")
        }

    fun deliveryNote(
        tenant: Tenant,
        sale: Sale,
        returns: List<SaleReturn>,
        profile: ReceiptProfileSnapshot?,
        customer: Customer? = null,
    ): String {
        val returned = returnedQuantities(sale, returns)
        require(sale.lines.any { it.quantity > returned.getOrDefault(it.key, 0) }) {
            "All items from this sale have been returned."
        }
        return buildString {
            appendHeader(tenant, sale, profile, customer, BusinessDocumentKind.DELIVERY_NOTE, "DN-${sale.id}")
            appendLine("Goods to hand over, based on the sale and saved returns.")
            sale.lines.forEach { line ->
                val quantity = line.quantity - returned.getOrDefault(line.key, 0)
                if (quantity > 0) {
                    appendLine("${quantityLabel(quantity.toLong(), line.quantityPrecision)} ${line.sellingUnit} · ${line.product.name}")
                    if (line.baseUnitsPerUnit > 1) appendLine("  1 ${line.sellingUnit} = ${line.baseUnitsPerUnit} ${line.product.unit}")
                }
            }
            if (returns.isNotEmpty()) {
                appendLine()
                appendLine("Saved returns included in this copy:")
                returns.map { it.id }.sorted().forEach { appendLine("  $it") }
            }
            appendLine()
            appendLine("Complete at handover:")
            appendLine("Received by: _______________________________________")
            appendLine("Date and time: _______________________________________")
            appendLine("Signature: __________________________________________")
            appendLine("Goods received / differences: ________________________")
        }
    }

    fun creditNote(
        tenant: Tenant,
        sale: Sale,
        returned: SaleReturn,
        profile: ReceiptProfileSnapshot?,
        customer: Customer? = null,
    ): String {
        returnedQuantities(sale, listOf(returned))
        return buildString {
            appendHeader(tenant, sale, profile, customer, BusinessDocumentKind.CREDIT_NOTE, "CN-${returned.id}")
            appendLine("Original invoice: INV-${sale.id}")
            appendLine("Return recorded: ${businessDocumentDate(returned.createdAt)}")
            appendLine("Reason: ${returned.reason}")
            appendLine()
            returned.lines.forEach { line ->
                appendLine("${line.quantityLabel} ${line.unit} · ${line.name}")
                appendLine("  Credit for these goods: ${money(line.totalMinor)}")
            }
            appendLine()
            appendLine("Returned goods value: ${money(returned.returnedValueMinor)}")
            appendLine("Customer debt reduced: ${money(returned.creditReductionMinor)}")
            appendLine("Cash refunded: ${money(returned.refundMinor)}")
            returned.exchange?.let { exchange ->
                appendLine("Value applied to replacement: ${money(exchange.amountMinor)}")
                appendLine("Replacement receipt: ${exchange.linkedReceiptId}")
            }
            appendLine()
            appendLine("Copy of saved return ${returned.id}.")
        }
    }

    private fun StringBuilder.appendHeader(
        tenant: Tenant,
        sale: Sale,
        profile: ReceiptProfileSnapshot?,
        customer: Customer?,
        kind: BusinessDocumentKind,
        reference: String,
    ) {
        require(tenant.id == sale.tenantId) { "This sale belongs to another shop." }
        require(profile == null || (profile.tenantId == tenant.id && profile.saleId == sale.id)) {
            "Contact details belong to another sale."
        }
        require(customer == null || (customer.tenantId == tenant.id && customer.id == sale.customerId)) {
            "This customer does not match the sale."
        }
        appendLine(profile?.details?.displayName ?: tenant.name)
        appendLine(kind.heading)
        appendLine("${kind.referencePrefix}$reference")
        appendLine("Sale receipt: ${sale.id}")
        appendLine("Sale recorded: ${businessDocumentDate(sale.createdAt)}")
        profile?.details?.let { details ->
            details.address?.let { appendLine("Shop address: $it") }
            details.phone?.let { appendLine("Shop phone: $it") }
        }
        if (profile == null) appendLine("Current shop name shown. Saved contact details were unavailable.")
        customer?.let { appendLine("Current customer name: ${it.name}") }
        sale.customerId?.let { appendLine("Customer ID: $it") }
        appendLine()
    }

    private fun returnedQuantities(sale: Sale, returns: List<SaleReturn>): Map<String, Int> {
        require(returns.map { it.id }.distinct().size == returns.size) { "A saved return was included twice." }
        val originalLines = sale.lines.associateBy { it.key }
        val quantities = mutableMapOf<String, Int>()
        val values = mutableMapOf<String, Long>()
        returns.forEach { returned ->
            require(returned.saleId == sale.id && returned.tenantId == sale.tenantId) { "Return belongs to another sale." }
            returned.lines.forEach { line ->
                val original = requireNotNull(originalLines[line.key]) { "Return includes an item that was not sold." }
                require(
                    original.product.name == line.name && original.sellingUnit == line.unit &&
                        original.product.unit == line.baseUnit && original.baseUnitsPerUnit == line.baseUnitsPerUnit &&
                        original.product.quantityPrecision == line.basePrecision && original.quantityPrecision == line.quantityPrecision &&
                        original.netUnitPriceMinor == line.unitPriceMinor
                ) { "Return details do not match the saved item and unit." }
                val quantity = Math.addExact(quantities.getOrDefault(line.key, 0), line.quantity)
                val value = Math.addExact(values.getOrDefault(line.key, 0), line.totalMinor)
                require(quantity <= original.quantity && value <= original.totalMinor) { "Return exceeds the original sale line." }
                quantities[line.key] = quantity
                values[line.key] = value
            }
        }
        return quantities
    }
    fun customerStatement(tenant:Tenant,value:DatedCustomerStatement):String {
        val customer=value.complete.customer
        require(customer.tenantId==tenant.id) {"Customer statement belongs to another shop."}
        require(DatedCustomerStatementService.build(value.complete,value.range)==value) {"Customer statement has inconsistent history or totals."}
        return buildString {
            appendLine(tenant.name);appendLine("CUSTOMER STATEMENT")
            appendLine("Shop ID: ${tenant.id}");appendLine("Customer ID: ${customer.id}")
            appendLine("Current customer name: ${customer.name}")
            appendLine("Current phone: ${customer.phone ?: "Not recorded"}")
            appendLine("Current address: ${customer.address ?: "Not recorded"}")
            appendLine("Customer name and contact details above are current, not historical snapshots.")
            appendLine("Period: ${value.range.from} through ${value.range.through} (inclusive WAT)")
            appendLine("Opening debt: ${money(value.openingMinor)}");appendLine()
            if(value.events.isEmpty()) appendLine("No sales or debt repayments recorded in this period.")
            value.events.forEach { (event,balance) ->
                appendLine("${wat.format(Instant.parse(event.createdAt))} | ${event.activity}")
                appendLine("Source ID: ${event.id}")
                event.sale?.let {sale ->
                    appendLine("Original sale total: ${money(sale.totalMinor)}")
                    appendLine("Cash applied at sale: ${money(sale.cashMinor)}")
                    appendLine("Credit added at sale: ${money(sale.creditMinor)}")
                }
                event.repayment?.let {appendLine("${if (event.advanceFunded) "Customer advance applied" else "Cash received against debt"}: ${money(it.amountMinor)}")}
                event.creditReturn?.let {returned ->
                    appendLine("Original sale: ${returned.saleId}")
                    appendLine("Debt reduced for returned goods: ${money(returned.amountMinor)}")
                    appendLine("Cash refunded: ${money(returned.cashRefundMinor)}")
                    appendLine("This return is not a customer repayment.")
                }
                event.debtAdjustment?.let { adjustment ->
                    appendLine("Original sale: ${adjustment.review.saleId}")
                    appendLine("Adjustment: ${money(adjustment.review.deltaMinor)}")
                    appendLine("Reason: ${adjustment.reason}")
                    adjustment.review.writeOffId?.let { appendLine("Original write-off: $it") }
                }
                appendLine("Debt after activity: ${money(balance)}");appendLine()
            }
            appendLine("Closing debt: ${money(value.closingMinor)}")
            appendLine("Closing debt is through the selected WAT end date.")
            appendLine("Current debt, all saved dates: ${money(customer.balanceMinor)}")
            appendLine("Original sales, later repayments and credit-sale returns remain separate. Cash-only sale returns are under Sales.")
            appendLine("Statement of saved local records. Exporting does not record a sale or payment.")
        }
    }

}
