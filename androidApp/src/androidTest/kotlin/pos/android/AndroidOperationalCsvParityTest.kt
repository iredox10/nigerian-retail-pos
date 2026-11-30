package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.documents.prepareAndroidOwnerCashCsv
import pos.android.documents.prepareAndroidPurchaseOrderCsv
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import pos.output.OwnerCashCsv
import pos.output.PurchaseOrderCsv
import pos.screens.ReportDateRange
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidOperationalCsvParityTest {
    private fun repository(): PosRepository {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        return PosRepository(":memory:")
    }

    @Test fun orderExportPreservesPackAndMeasuredDeliveryProvenanceAndCannotPostOrCrossShops() {
        repository().use { r ->
            val t = r.createTenant("Order export").id
            val supplier = r.addSupplierProfile(t, SupplierDetails("=Supplier"), "supplier")
            val rice = r.addProduct(t, "Rice", "kg", 500, 0.0, quantityPrecision = 1)
            val malt = r.addProduct(t, "Malt", "bottle", 300, 0.0)
            val carton = r.addPurchaseUnit(t, malt.id, "carton", 12)
            val draft = r.createPurchaseOrder(t, supplier.id, listOf(PurchaseOrderLineInput("rice-line", rice.id, 15, 105), PurchaseOrderLineInput("malt-line", malt.id, 2, 1200, carton.id)), "=Order notes", "order")
            val order = r.approvePurchaseOrder(t, draft.id, draft.version, "approve")
            r.openCashShift(t, 1000)
            val delivery = r.receivePurchaseOrder(t, order.id, listOf(PurchaseDeliveryInput("rice-line", 5, 0, 0), PurchaseDeliveryInput("malt-line", 1, 300, 0)), order.version, "delivery")
            val cancelled = r.cancelPurchaseOrder(t, order.id, "Supplier cannot supply remainder", order.version, "cancel")
            val before = r.exportTenantSnapshot(t)
            val csv = r.prepareAndroidPurchaseOrderCsv(t, order.id)
            assertEquals(PurchaseOrderCsv.order(cancelled, listOf(delivery), r.stockReceipts(t)), csv)
            assertTrue(csv.contains("CANCELLED"))
            assertTrue(csv.contains("'=Supplier"))
            assertTrue(csv.contains("'=Order notes"))
            assertTrue(csv.contains("Estimated order line cost NGN"))
            assertTrue(csv.contains("Actual received cost NGN"))
            assertTrue(csv.contains("\"1.5\",\"0.5\",\"1\""))
            delivery.lines.forEach { assertTrue(csv.contains(it.receiptId)) }
            assertEquals(before, r.exportTenantSnapshot(t))
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_SUPPLIERS) }
            assertThrows(IllegalArgumentException::class.java) { r.prepareAndroidPurchaseOrderCsv(t, order.id) }
            r.setPermissionCheck(null)
            val other = r.createTenant("Other").id
            assertThrows(IllegalArgumentException::class.java) { r.prepareAndroidPurchaseOrderCsv(other, order.id) }
            val restored = r.restoreTenantSnapshot(before, "Recovered order export")
            assertEquals(csv, r.prepareAndroidPurchaseOrderCsv(restored.id, order.id))
        }
    }

    @Test fun ownerExportRetainsOppositeCorrectionsLedgerIdsAndWatRangeWithoutChangingCash() {
        repository().use { r ->
            val t = r.createTenant("Owner export").id
            val shift = r.openCashShift(t, 1000)
            val added = r.recordOwnerCash(t, "CONTRIBUTION", 300, "=Owner", "=Cash supplied", shift.id, 1000, "owner-in")
            val correction = r.reverseOwnerCash(t, added.id, "Actual cash returned to owner", shift.id, 1300, "owner-correction")
            val drawing = r.recordOwnerCash(t, "DRAWING", 200, "Owner", "Actual owner drawing", shift.id, 1000, "owner-out")
            val before = r.exportTenantSnapshot(t)
            val today = LocalDate.now(ZoneId.of("Africa/Lagos"))
            val range = ReportDateRange(today, today)
            val csv = r.prepareAndroidOwnerCashCsv(t, range)
            assertEquals(OwnerCashCsv.create(t, listOf(added, correction, drawing), range), csv)
            assertTrue(csv.contains("'=Owner"))
            assertTrue(csv.contains("Owner cash correction"))
            assertTrue(csv.contains("\"-3.00\""))
            listOf(added, correction, drawing).forEach { assertTrue(csv.contains(it.cashEntryId)); assertTrue(csv.contains(it.id)) }
            val empty = r.prepareAndroidOwnerCashCsv(t, ReportDateRange(today.minusDays(1), today.minusDays(1)))
            assertFalse(empty.contains(added.id))
            assertFalse(empty.contains(drawing.id))
            assertTrue(r.prepareAndroidOwnerCashCsv(t).contains("All dates"))
            assertEquals(800L, r.expectedCash(t, shift.id))
            assertEquals(before, r.exportTenantSnapshot(t))
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_MONEY) }
            assertThrows(IllegalArgumentException::class.java) { r.prepareAndroidOwnerCashCsv(t) }
            r.setPermissionCheck(null)
            val restored = r.restoreTenantSnapshot(before, "Recovered owner export")
            assertEquals(csv, r.prepareAndroidOwnerCashCsv(restored.id, range))
            assertEquals(800L, r.expectedCash(restored.id, shift.id))
        }
    }
}
