package pos.android.documents

import pos.data.PosRepository
import pos.data.ownerCashRecords
import pos.data.purchaseOrders
import pos.data.purchaseOrderDeliveries
import pos.domain.StaffPermission
import pos.output.OwnerCashCsv
import pos.output.PurchaseOrderCsv
import pos.screens.ReportDateRange

/** Read complete saved sources together; estimated orders never become actual purchases in this export. */
internal fun PosRepository.prepareAndroidPurchaseOrderCsv(tenantId: String, orderId: String): String =
    featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) {
        val order = requireNotNull(purchaseOrders(tenantId).singleOrNull { it.id == orderId }) { "Choose an order saved in this shop." }
        PurchaseOrderCsv.order(order, purchaseOrderDeliveries(tenantId, orderId), stockReceipts(tenantId))
    }

/** Validate full correction history before applying the optional recorded-date range. */
internal fun PosRepository.prepareAndroidOwnerCashCsv(tenantId: String, range: ReportDateRange? = null): String =
    featureRead(tenantId, StaffPermission.MANAGE_MONEY) { OwnerCashCsv.create(tenantId, ownerCashRecords(tenantId), range) }
