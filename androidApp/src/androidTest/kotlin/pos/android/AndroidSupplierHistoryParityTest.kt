package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import pos.output.SupplierStatementService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidSupplierHistoryParityTest {
    private fun repository(): PosRepository {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        return PosRepository(":memory:")
    }

    @Test fun contactCorrectionsArchiveRestoreAndStaleDeniedWritesPreserveHistoricalIdentity() {
        repository().use { r ->
            val t = r.createTenant("Supplier profiles").id
            val details = SupplierDetails("Original supplier", "+2348031234567", "Amina", "Lagos", "Pay in 7 days", "Call before delivery")
            val supplier = r.addSupplierProfile(t, details, "supplier")
            val product = r.addProduct(t, "Soap", "piece", 300, 0.0)
            val receipt = r.receiveStockForSupplier(t, product.id, 3, 100, 0, supplier.id, "receipt")
            val edited = r.updateSupplierProfile(t, supplier.id, details.copy(name = "New supplier name", contactPerson = "Bisi", paymentTerms = "Cash on delivery"), false, 1, "Contact details corrected", "edit")
            val archived = r.updateSupplierProfile(t, supplier.id, edited.details, true, 2, "Supplier paused", "archive")
            assertThrows(IllegalArgumentException::class.java) { r.receiveStockForSupplier(t, product.id, 1, 100, 0, supplier.id, "archived-receipt") }
            assertThrows(IllegalArgumentException::class.java) { r.updateSupplierProfile(t, supplier.id, details, false, 1, "Stale contact edit", "stale") }
            val restored = r.updateSupplierProfile(t, supplier.id, archived.details, false, 3, "Supplier resumed", "restore")
            val before = r.exportTenantSnapshot(t)
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_SUPPLIERS) }
            assertThrows(IllegalArgumentException::class.java) { r.updateSupplierProfile(t, supplier.id, details, false, 4, "Denied contact edit", "denied") }
            r.setPermissionCheck(null)
            assertEquals(before, r.exportTenantSnapshot(t))
            assertEquals(4L, restored.version)
            assertEquals(listOf("Amina", "Bisi", "Bisi", "Bisi"), r.supplierProfileChanges(t, supplier.id).map { it.current.contactPerson })
            assertEquals(receipt, r.stockReceipts(t).single())
            assertEquals("Original supplier", receipt.supplierName)
            val recovered = r.restoreTenantSnapshot(before, "Recovered contacts")
            assertEquals(restored.copy(tenantId = recovered.id), r.supplierProfiles(recovered.id).single())
            assertEquals(4, r.supplierProfileChanges(recovered.id, supplier.id).size)
        }
    }

    @Test fun historicalNameLinksAreExplicitImmutableAndRetrySafe() {
        repository().use { r ->
            val t = r.createTenant("Historical links").id
            val supplier = r.addSupplierProfile(t, SupplierDetails("Same name"), "first")
            val other = r.addSupplierProfile(t, SupplierDetails("Same name"), "second")
            val item = r.addProduct(t, "Rice", "bag", 200, 0.0)
            val receipt = r.receiveStock(t, item.id, 2, 100, 0, "Same name")
            assertTrue(r.supplierReceiptLinks(t).isEmpty())
            val link = r.linkSupplierReceipt(t, receipt.id, supplier.id, "link")
            assertEquals(link, r.linkSupplierReceipt(t, receipt.id, supplier.id, "link"))
            assertThrows(IllegalArgumentException::class.java) { r.linkSupplierReceipt(t, receipt.id, other.id, "reassign") }
            assertEquals(receipt, r.stockReceipts(t).single())
            assertEquals(200L, r.supplierOutstanding(t, receipt.id))
            assertTrue(r.cashEntries(t).isEmpty())
            val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Recovered link")
            assertEquals(link.copy(tenantId = restored.id), r.supplierReceiptLinks(restored.id).single())
        }
    }

    @Test fun partialPackReturnsKeepOriginalConversionAndRetryConservesStockDebtAndCash() {
        repository().use { r ->
            val t = r.createTenant("Pack returns").id
            val item = r.addProduct(t, "Malt", "bottle", 300, 0.0)
            val pack = r.addPurchaseUnit(t, item.id, "carton", 12)
            val receipt = r.receiveStock(t, item.id, 3, 1000, 0, "Supplier", purchaseUnitId = pack.id)
            r.archivePurchaseUnit(t, pack.id, true)
            val review = r.reviewPurchaseReturn(t, receipt.id, 1)
            val first = r.savePurchaseReturn(t, review, "One original carton returned", "first-return")
            assertEquals(first, r.savePurchaseReturn(t, review, first.reason, first.id))
            assertThrows(IllegalArgumentException::class.java) { r.savePurchaseReturn(t, review, "Changed retry reason", first.id) }
            assertEquals(24L, r.products(t).single().exactStockScaled)
            assertEquals(2000L, r.supplierOutstanding(t, receipt.id))
            r.savePurchaseReturn(t, r.reviewPurchaseReturn(t, receipt.id, 2), "Remaining two cartons returned", "rest-return")
            assertEquals(0L, r.products(t).single().exactStockScaled)
            assertEquals(0L, r.supplierOutstanding(t, receipt.id))
            assertTrue(r.cashEntries(t).isEmpty())
            assertEquals(listOf(-24.0, -12.0).sorted(), r.inventoryMovements(t, item.id).filter { it.kind == "purchase_return" }.map { it.quantityDelta }.sorted())
            val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Recovered returns")
            assertEquals(0L, r.products(restored.id).single().exactStockScaled)
            assertEquals(0L, r.supplierOutstanding(restored.id, receipt.id))
            assertEquals(2, r.purchaseReturns(restored.id).size)
        }
    }

    @Test fun measuredCumulativeRoundingReversesExactlyOriginalReceiptAndRejectsExtraReturn() {
        repository().use { r ->
            val t = r.createTenant("Measured returns").id
            val item = r.addProduct(t, "Rice", "kg", 400, 0.0, quantityPrecision = 1)
            val receipt = r.receiveStock(t, item.id, 3, 105, 0, "Supplier")
            val returned = (1..3).map { r.savePurchaseReturn(t, r.reviewPurchaseReturn(t, receipt.id, 1), "Measured portion returned", "portion-$it") }
            assertEquals(listOf(11L, 10L, 11L), returned.map { it.creditMinor })
            assertEquals(receipt.totalCostMinor, returned.sumOf { it.returnedValueMinor })
            assertEquals(0L, r.products(t).single().exactStockScaled)
            assertThrows(IllegalArgumentException::class.java) { r.reviewPurchaseReturn(t, receipt.id, 1) }
            val recovered = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Recovered measured returns")
            assertEquals(0L, r.supplierOutstanding(recovered.id, receipt.id))
        }
    }

    @Test fun debtFirstCashReturnAndStatementChronologyReconcileAfterRecovery() {
        repository().use { r ->
            val t = r.createTenant("Supplier chronology").id
            r.openCashShift(t, 1000)
            val item = r.addProduct(t, "Soap", "piece", 300, 0.0)
            val receipt = r.receiveStock(t, item.id, 4, 100, 100, "Supplier")
            val payment = r.paySupplierReceipt(t, receipt.id, 150, "later-cash")
            assertThrows(IllegalArgumentException::class.java) { r.reviewPurchaseReturn(t, receipt.id, 2) }
            val review = r.reviewPurchaseReturn(t, receipt.id, 2, true)
            assertEquals(150L, review.creditMinor)
            assertEquals(50L, review.cashReceivedMinor)
            val beforeReturn = r.exportTenantSnapshot(t)
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_MONEY) }
            assertThrows(IllegalArgumentException::class.java) { r.savePurchaseReturn(t, review, "Money authority revoked", "denied-cash-return") }
            r.setPermissionCheck(null)
            assertEquals(beforeReturn, r.exportTenantSnapshot(t))
            val returned = r.savePurchaseReturn(t, review, "Supplier accepted goods and paid cash difference", "cash-return")
            assertEquals(returned, r.savePurchaseReturn(t, review, returned.reason, returned.id))
            assertEquals(800L, r.expectedCash(t, r.activeCashShift(t)!!.id))
            val date = Instant.parse(receipt.createdAt).atZone(ZoneId.of("Africa/Lagos")).toLocalDate()
            val statement = SupplierStatementService.build(t, "Supplier", r.stockReceipts(t), r.supplierPayments(t), date, date, r.purchaseReturns(t))
            assertEquals(listOf(receipt.id, payment.id, returned.id), statement.events.map { it.id })
            assertEquals(listOf(300L, 150L, 0L), statement.events.map { it.balanceAfterMinor })
            assertEquals(50L, statement.returnCashMinor)
            val after = SupplierStatementService.build(t, "Supplier", r.stockReceipts(t), r.supplierPayments(t), date.plusDays(1), date.plusDays(1), r.purchaseReturns(t))
            assertEquals(0L, after.openingMinor)
            assertTrue(after.events.isEmpty())
            assertEquals(1, after.receipts.size)
            val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Recovered chronology")
            assertEquals(800L, r.expectedCash(restored.id, r.activeCashShift(restored.id)!!.id))
            assertEquals(0L, r.supplierOutstanding(restored.id, receipt.id))
            assertEquals(2L, r.products(restored.id).single().exactStockScaled)
        }
    }

    @Test fun datedStatementUsesWatCutoffsAndKeepsLaterCashReimbursementOutsideEarlierPeriod() {
        repository().use { r ->
            val t = r.createTenant("Dated statement").id
            r.openCashShift(t, 1000)
            val item = r.addProduct(t, "Soap", "piece", 300, 0.0)
            val original = r.receiveStock(t, item.id, 4, 100, 100, "Supplier")
            val paid = r.paySupplierReceipt(t, original.id, 150, "payment")
            val returned = r.savePurchaseReturn(t, r.reviewPurchaseReturn(t, original.id, 2, true), "Cash difference received", "return")
            val receipt = original.copy(createdAt = "2026-11-01T22:00:00Z")
            val payment = paid.copy(createdAt = "2026-11-01T23:30:00Z")
            val refund = returned.copy(createdAt = "2026-11-02T23:30:00Z")
            val second = LocalDate.parse("2026-11-02")
            val earlier = SupplierStatementService.build(t, "Supplier", listOf(receipt), listOf(payment), second, second, listOf(refund))
            assertEquals(300L, earlier.openingMinor)
            assertEquals(150L, earlier.closingMinor)
            assertEquals(0L, earlier.currentOutstandingMinor)
            assertEquals(listOf(payment.id), earlier.events.map { it.id })
            assertEquals(0L, earlier.returnCashMinor)
            val later = SupplierStatementService.build(t, "Supplier", listOf(receipt), listOf(payment), second.plusDays(1), second.plusDays(1), listOf(refund))
            assertEquals(150L, later.openingMinor)
            assertEquals(0L, later.closingMinor)
            assertEquals(150L, later.returnCreditsMinor)
            assertEquals(50L, later.returnCashMinor)
            assertEquals(listOf(refund.id), later.events.map { it.id })
        }
    }

    @Test fun staleStockAndReservedGoodsAndDeniedReturnRollBackEveryPosting() {
        repository().use { r ->
            val t = r.createTenant("Return conflicts").id
            val item = r.addProduct(t, "Soap", "piece", 300, 0.0)
            val receipt = r.receiveStock(t, item.id, 4, 100, 0, "Supplier")
            val stale = r.reviewPurchaseReturn(t, receipt.id, 2)
            r.updateProduct(t, item.id, "Renamed soap", item.unit, item.priceMinor, null, "rename")
            val before = r.exportTenantSnapshot(t)
            assertThrows(IllegalArgumentException::class.java) { r.savePurchaseReturn(t, stale, "Stale item name review", "stale") }
            assertEquals(before, r.exportTenantSnapshot(t))
            val fresh = r.reviewPurchaseReturn(t, receipt.id, 2)
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) }
            assertThrows(IllegalArgumentException::class.java) { r.savePurchaseReturn(t, fresh, "No stock authority", "denied") }
            r.setPermissionCheck(null)
            r.setActorProvider { error("Actor no longer available") }
            assertThrows(IllegalStateException::class.java) { r.savePurchaseReturn(t, fresh, "Actor failure rolls back", "failed") }
            r.setActorProvider(null)
            assertEquals(before, r.exportTenantSnapshot(t))
            val customer = r.addCustomer(t, "Amina")
            val order = r.createCustomerOrder(t, customer.id, "In shop", null, "", listOf(QuotationLineInput(item.id, null, 3, 300)), "order")
            r.holdCustomerOrderStock(t, order.id, orderReservationDate(Instant.now()), 0, 0, "hold")
            val held = r.exportTenantSnapshot(t)
            assertThrows(IllegalArgumentException::class.java) { r.savePurchaseReturn(t, fresh, "Reserved stock blocks return", "reserved") }
            assertEquals(held, r.exportTenantSnapshot(t))
            assertTrue(r.purchaseReturns(t).isEmpty())
            assertEquals(400L, r.supplierOutstanding(t, receipt.id))
        }
    }
}
