package pos.android.documents

import pos.data.PosRepository
import pos.domain.StaffPermission

internal fun PosRepository.authorizeAndroidStockCostsExport(tenantId: String) =
    featureRead(tenantId, StaffPermission.VIEW_REPORTS) { featureRead(tenantId, StaffPermission.MANAGE_STOCK) { Unit } }

internal fun PosRepository.authorizeAndroidPurchasePricesExport(tenantId: String) =
    featureRead(tenantId, StaffPermission.MANAGE_STOCK) { featureRead(tenantId, StaffPermission.MANAGE_SUPPLIERS) { Unit } }

internal fun PosRepository.authorizeAndroidCustomerAgeingExport(tenantId: String) =
    featureRead(tenantId, StaffPermission.MANAGE_CUSTOMERS) { featureRead(tenantId, StaffPermission.VIEW_SALES) { Unit } }
