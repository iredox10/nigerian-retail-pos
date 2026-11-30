package pos.android.documents

import android.content.Context
import pos.data.*
import pos.domain.*
import pos.output.*
import java.io.File

/** A reviewed copy of a specific saved revision, never a new financial event. */
data class AndroidBusinessDocument(
    val tenantId: String, val kind: BusinessDocumentKind, val reference: String,
    val text: String, val quotation: Quotation? = null, val historical: Boolean = false,
    val sale: Sale? = null, val returnIds: List<String> = emptyList(),
)

fun PosRepository.prepareAndroidQuotationDocument(tenantId: String, quote: Quotation, historical: Boolean = false): AndroidBusinessDocument =
    featureRead(tenantId, StaffPermission.VIEW_SALES) {
        require(quote.tenantId == tenantId) { "Quotation belongs to another shop." }
        val saved = if (historical) quotationEvents(tenantId, quote.id).singleOrNull { it.snapshot == quote }?.snapshot
            else quotations(tenantId).singleOrNull { it == quote }
        requireNotNull(saved) { "Quotation changed. Review its current terms or choose a saved historical revision." }
        AndroidBusinessDocument(tenantId, BusinessDocumentKind.QUOTATION, "${quote.id}-revision-${quote.version}",
            BusinessDocumentText.quotation(tenants().single { it.id == tenantId }, saved), saved, historical)
    }

fun PosRepository.prepareAndroidSaleDocument(tenantId: String, saleId: String, kind: BusinessDocumentKind, returnId: String? = null): AndroidBusinessDocument =
    featureRead(tenantId, StaffPermission.VIEW_SALES) {
        val sale = requireNotNull(sales(tenantId).singleOrNull { it.id == saleId }) { "Saved sale is unavailable in this shop." }
        val tenant = tenants().single { it.id == tenantId }
        val profile = receiptProfile(tenantId, saleId)
        val returns = saleReturns(tenantId, saleId)
        // Customer permission is separate; the immutable customer ID is sufficient for copies.
        val selected = if (kind == BusinessDocumentKind.CREDIT_NOTE) requireNotNull(returns.singleOrNull { it.id == returnId }) { "Choose a saved return from this sale." } else null
        val text = when (kind) {
            BusinessDocumentKind.SALES_INVOICE -> BusinessDocumentText.invoice(tenant, sale, profile)
            BusinessDocumentKind.DELIVERY_NOTE -> BusinessDocumentText.deliveryNote(tenant, sale, returns, profile)
            BusinessDocumentKind.CREDIT_NOTE -> BusinessDocumentText.creditNote(tenant, sale, requireNotNull(selected), profile)
            else -> error("Choose a sale document.")
        }
        AndroidBusinessDocument(tenantId, kind, selected?.id ?: saleId, text, sale = sale,
            returnIds = when(kind) { BusinessDocumentKind.DELIVERY_NOTE -> returns.map { it.id }.sorted(); BusinessDocumentKind.CREDIT_NOTE -> listOf(requireNotNull(selected).id); else -> emptyList() })
    }

fun PosRepository.authorizeAndroidBusinessDocument(tenantId: String, document: AndroidBusinessDocument) = featureRead(tenantId, StaffPermission.VIEW_SALES) {
    require(document.tenantId == tenantId) { "This document belongs to another shop." }
    document.quotation?.let { quote ->
        val saved = if (document.historical) quotationEvents(tenantId, quote.id).any { it.snapshot == quote }
            else quotations(tenantId).any { it == quote }
        require(saved) { "Quotation changed. Review the document again." }
    } ?: run {
        val sale = requireNotNull(document.sale) { "Review the saved document again." }
        require(sales(tenantId).any { it == sale }) { "Saved sale changed or is unavailable." }
        if (document.kind == BusinessDocumentKind.DELIVERY_NOTE)
            require(saleReturns(tenantId, sale.id).map { it.id }.sorted() == document.returnIds) { "Saved returns changed. Review the delivery note again." }
        if (document.kind == BusinessDocumentKind.CREDIT_NOTE)
            require(saleReturns(tenantId, sale.id).any { it.id == document.returnIds.single() }) { "Saved return is unavailable." }
    }
}

/** Uses the bounded native A4 report paginator; no desktop drawing or printing dependencies. */
fun writeAndroidBusinessDocumentPdf(context: Context, document: AndroidBusinessDocument): File =
    writeAndroidTextPdf(context, document.text, document.kind.heading, document.reference)
