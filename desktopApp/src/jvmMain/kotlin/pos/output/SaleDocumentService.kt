package pos.output

import pos.domain.*

/** Local copies of saved sales and returns. Formatting never posts another transaction. */
object SaleDocumentService {
    fun invoice(tenant: Tenant, sale: Sale, profile: ReceiptProfileSnapshot?, customer: Customer? = null): String =
        BusinessDocumentText.invoice(tenant, sale, profile, customer)
    fun deliveryNote(tenant: Tenant, sale: Sale, returns: List<SaleReturn>, profile: ReceiptProfileSnapshot?, customer: Customer? = null): String =
        BusinessDocumentText.deliveryNote(tenant, sale, returns, profile, customer)
    fun creditNote(tenant: Tenant, sale: Sale, returned: SaleReturn, profile: ReceiptProfileSnapshot?, customer: Customer? = null): String =
        BusinessDocumentText.creditNote(tenant, sale, returned, profile, customer)
}
