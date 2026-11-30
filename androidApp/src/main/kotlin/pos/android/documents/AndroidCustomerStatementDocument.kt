package pos.android.documents

import pos.data.*
import pos.domain.*
import pos.output.*

/** Frozen date window and reviewed local balances; a subsequent change requires another review. */
data class AndroidCustomerStatementDocument(val tenant: Tenant, val statement: DatedCustomerStatement, val text: String)

fun PosRepository.prepareAndroidCustomerStatementDocument(tenantId: String, reviewed: DatedCustomerStatement): AndroidCustomerStatementDocument =
    featureRead(tenantId, StaffPermission.MANAGE_CUSTOMERS) {
        requireCurrentCustomerStatement(tenantId, reviewed)
        val tenant = tenants().single { it.id == tenantId }
        AndroidCustomerStatementDocument(tenant, reviewed, BusinessDocumentText.customerStatement(tenant, reviewed))
    }

fun PosRepository.authorizeAndroidCustomerStatementDocument(tenantId: String, document: AndroidCustomerStatementDocument) =
    featureRead(tenantId, StaffPermission.MANAGE_CUSTOMERS) {
        require(document.tenant.id == tenantId && tenants().single { it.id == tenantId } == document.tenant) { "Shop identity changed. Review the statement again." }
        requireCurrentCustomerStatement(tenantId, document.statement)
        require(document.text == BusinessDocumentText.customerStatement(document.tenant, document.statement)) { "Review the statement text again." }
    }

private fun PosRepository.requireCurrentCustomerStatement(tenantId: String, reviewed: DatedCustomerStatement) {
    require(reviewed.complete.customer.tenantId == tenantId) { "The customer statement belongs to another shop." }
    val customer = requireNotNull(customers(tenantId).singleOrNull { it.id == reviewed.complete.customer.id }) { "Customer is unavailable in this shop." }
    val complete = CustomerStatementService.build(tenantId, customer, sales(tenantId), repayments(tenantId),
        creditReturnReductions(tenantId), debtAdjustments(tenantId), advanceFundedRepaymentIds(tenantId))
    require(DatedCustomerStatementService.build(complete, reviewed.range) == reviewed) { "Customer contacts, history or debt changed. Refresh and review the statement again." }
}
