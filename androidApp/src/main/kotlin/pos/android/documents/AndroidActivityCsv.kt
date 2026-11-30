package pos.android.documents

import pos.data.PosRepository
import pos.domain.*
import pos.output.CsvData
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Optional inclusive WAT dates. Actor identities and corrections remain exactly as saved. */
data class AndroidActivityFilter(val query:String="",val kind:String?=null,val from:String="",val through:String="") {
    private fun date(text:String):LocalDate?=text.trim().takeIf {it.isNotEmpty()}?.let {value ->
        val date=LocalDate.parse(value)
        require(date.toString()==value) {"Use YYYY-MM-DD for activity dates."}
        date
    }
    fun select(events:List<AuditEvent>):List<AuditEvent> {
        val first=date(from);val last=date(through)
        require(first==null || last==null || !last.isBefore(first)) {"End date must be on or after the start date."}
        val zone=ZoneId.of("Africa/Lagos")
        val start=first?.atStartOfDay(zone)?.toInstant()
        val end=last?.plusDays(1)?.atStartOfDay(zone)?.toInstant()
        val term=query.trim()
        return events.filter {event ->
            val instant=Instant.parse(event.createdAt)
            (start==null || !instant.isBefore(start)) && (end==null || instant.isBefore(end)) &&
                (kind==null || event.kind==kind) && (term.isEmpty() || listOfNotNull(event.actor?.name,event.actor?.role?.name,event.kind,androidActivityLabel(event.kind),event.entityId,event.id,event.description).any {it.contains(term,true)})
        }
    }
}

data class AndroidActivityCsv(val tenantId:String,val filter:AndroidActivityFilter,val generatedAt:String,val events:List<AuditEvent>,val csv:String,val previewCsv:String)

fun PosRepository.prepareAndroidActivityCsv(tenantId:String,filter:AndroidActivityFilter):AndroidActivityCsv=featureRead(tenantId,StaffPermission.VIEW_REPORTS) {
    val selected=filter.select(auditEvents(tenantId))
    AndroidActivityCsv(tenantId,filter,Instant.now().toString(),selected,CsvData.auditEvents(tenantId,selected),CsvData.auditEvents(tenantId,selected.take(20)))
}

fun PosRepository.authorizeAndroidActivityCsv(tenantId:String,review:AndroidActivityCsv)=featureRead(tenantId,StaffPermission.VIEW_REPORTS) {
    require(review.tenantId==tenantId) {"Choose an activity preview from this shop."}
    require(review.filter.select(review.events)==review.events && CsvData.auditEvents(tenantId,review.events)==review.csv && CsvData.auditEvents(tenantId,review.events.take(20))==review.previewCsv) {"The activity preview changed. Generate and review it again."}
    val saved=auditEvents(tenantId).associateBy {it.id}
    require(review.events.all {saved[it.id]==it}) {"An activity source is unavailable. Generate a new preview."}
}

/** Permission and original-event checks happen before the destination is opened or truncated. */
fun PosRepository.saveAndroidActivityCsv(tenantId:String,review:AndroidActivityCsv,open:()->OutputStream)=featureRead(tenantId,StaffPermission.VIEW_REPORTS) {
    authorizeAndroidActivityCsv(tenantId,review)
    open().use {output ->output.write(review.csv.toByteArray(Charsets.UTF_8));output.flush()}
}

internal fun androidActivityLabel(kind: String): String = when (kind) {
    "stock.disposed" -> "Stock removed"
    "purchase_order.created" -> "Purchase order drafted"
    "purchase_order.edited" -> "Purchase order draft changed"
    "purchase_order.approved" -> "Purchase order approved"
    "purchase_order.cancelled" -> "Purchase order cancelled"
    "purchase_order.received" -> "Purchase order delivery received"
    "supplier.created" -> "Supplier added"
    "supplier.updated" -> "Supplier details changed"
    "supplier.receipt_linked" -> "Purchase linked to supplier"
    "stock_count.started" -> "Stock count started"
    "stock_count.draft_saved" -> "Unfinished stock count saved"
    "stock_count.posted" -> "Stock counts posted"
    "stock_count.cancelled" -> "Stock count cancelled"
    "product.variant_changed" -> "Product variant changed"
    "supplier.purchase_returned" -> "Stock returned to supplier"
    "sale.exchanged" -> "Items exchanged"
    "order.created" -> "Customer order created"
    "order.deposit" -> "Cash deposit received for order"
    "order.collected" -> "Order goods collected"
    "order.cancelled" -> "Remaining order cancelled"
    "promotion.changed" -> "Promotion changed"
    "order_reservation.held" -> "Order stock reserved"
    "order_reservation.released" -> "Order stock released"
    "purchase.landed_cost_allocated" -> "Landed cost allocated"
    "purchase.landed_cost_revised" -> "Landed cost revised"
    "purchase.landed_cost_removed" -> "Landed cost allocation removed"
    "purchase_discrepancy.recorded" -> "Purchase delivery discrepancy recorded"
    "purchase_discrepancy.resolved" -> "Purchase delivery discrepancy resolved"
    "customer.debt_written_off" -> "Customer debt written off"
    "customer.debt_reinstated" -> "Customer debt reinstated"
    "product.photo_gallery_changed" -> "Product gallery photo changed"
    "customer.followup_open" -> "Repayment follow-up scheduled"
    "customer.followup_completed" -> "Repayment follow-up completed"
    "customer.followup_cancelled" -> "Repayment follow-up cancelled"
    "sale.note_captured" -> "Sale note saved"
    "sale.cash_tender_captured" -> "Cash given and change recorded"
    "owner_cash.recorded" -> "Owner money recorded"
    "stock.repacked" -> "Goods repacked"
    "stock.repacking_recipe_saved" -> "Repacking recipe saved"
    "expense.attachment_changed" -> "Expense receipt changed"
    "minimum_price.override_used" -> "Approved sale prices used"
    "approval.sale_prices_granted" -> "Sale prices approved by manager"
    "approval.sale_prices_used" -> "Sale price approval authenticated"
    "cash.handover_completed" -> "Counted cash handed over"
    "cash.handover_accepted" -> "Recipient accepted cash handover"
    "cash.handover_consent_used" -> "Cash handover consent authenticated"
    "owner.recovery_enrolled" -> "Owner recovery code enrolled"
    "owner.password_recovered" -> "Owner password recovered"
    "bundle.changed" -> "Bundle details changed"
    "bundle.sold" -> "Bundle sale saved"
    "stock.opening_cost_declared" -> "Opening stock cost declared"
    "minimum_price.changed" -> "Minimum selling price changed"
    "customer.dispute_opened" -> "Customer dispute opened"
    "customer.dispute_resolved" -> "Customer dispute resolved"
    "customer.advance_received" -> "Customer advance received"
    "customer.advance_refunded" -> "Customer advance refunded"
    "customer.advance_applied" -> "Customer advance applied"
    "supplier.credit_recorded" -> "Supplier credit note recorded"
    "supplier.credit_applied" -> "Supplier credit note applied"
    "supplier.credit_application_reversed" -> "Supplier credit application reversed"
    "supplier.credit_voided" -> "Unused supplier credit note voided"
    "catalogue.variant_matrix_created" -> "Variant matrix created"
    "order.from_quotation" -> "Order created from quotation"
    "order_dispatch.dispatched" -> "Order goods dispatched"
    "order_dispatch.delivered" -> "Order delivery recorded"
    "order_dispatch.failed" -> "Order delivery failed"
    "order_dispatch.returned" -> "Dispatched goods returned"
    "receipt.artwork_imported" -> "Receipt artwork imported"
    "image.changed" -> "Shop or product image changed"
    "shop.receipt_settings_changed" -> "Receipt details changed"
    "staff.pin_configured" -> "Staff PIN configured"
    "staff.pin_removed" -> "Staff PIN removed"
    "product.created" -> "Item added"
    "product.updated" -> "Item details changed"
    "product.metadata_changed" -> "Item catalogue details changed"
    "product.archived" -> "Item archived"
    "product.restored" -> "Item restored"
    "stock.reminder_changed" -> "Low-stock reminder changed"
    "stock.adjusted" -> "Stock count saved"
    "stock.buying_rule_changed" -> "Buying rules changed"
    "stock.received" -> "Stock received"
    "customer.created" -> "Customer added"
    "customer.updated" -> "Customer details changed"
    "customer.repayment" -> "Customer payment recorded"
    "repayment.allocated" -> "Payment assigned to receipt"
    "repayment.allocation_reversed" -> "Payment assignment undone"
    "sale.completed" -> "Sale saved"
    "sale.returned" -> "Sale return saved"
    "selling_unit.created" -> "Selling unit added"
    "selling_unit.archived" -> "Selling unit archived"
    "selling_unit.restored" -> "Selling unit restored"
    "purchase_unit.created" -> "Buying unit added"
    "purchase_unit.archived" -> "Buying unit archived"
    "purchase_unit.restored" -> "Buying unit restored"
    "expense.recorded" -> "Expense recorded"
    "cash.shift_opened" -> "Cash drawer opened"
    "cash.shift_closed" -> "Cash drawer closed"
    "cash.movement" -> "Cash added or taken out"
    "supplier.payment" -> "Supplier payment recorded"
    "staff.created" -> "Staff account added"
    "staff.updated" -> "Staff account changed"
    "staff.password_reset" -> "Staff password reset"
    else -> "Saved activity ($kind)"
}
