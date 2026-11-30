package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.android.documents.*
import pos.data.*
import pos.domain.*
import pos.output.*
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidCostAgeingParityTest {
    private fun repository(): PosRepository {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        return PosRepository(":memory:")
    }

    @Test fun openingCostRetainsOwnerCorrectionsRejectsStaleDeniedRetryAndRecoversExactHistory() {
        repository().use { r ->
            val t = r.createTenant("Opening costs").id
            val item = r.addProduct(t, "Rice", "kg", 300, 2.5, quantityPrecision = 1)
            assertNull(r.inventoryCosting(t).stockValueMinor)
            val original = r.saveOpeningInventoryCost(t, item.id, 1001, 0, "Original invoice total for 2.5 kg", "opening")
            assertEquals(25L, original.quantityScaled)
            assertEquals(original, r.saveOpeningInventoryCost(t, item.id, 1001, 0, original.reason, "opening"))
            assertThrows(IllegalArgumentException::class.java) { r.saveOpeningInventoryCost(t, item.id, 1002, 0, "Changed retry", "opening") }
            val correction = r.saveOpeningInventoryCost(t, item.id, 1003, 1, "Corrected original invoice", "correction")
            val before = r.exportTenantSnapshot(t)
            assertThrows(IllegalArgumentException::class.java) { r.saveOpeningInventoryCost(t, item.id, 1005, 1, "Stale declaration review", "stale") }
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STAFF) }
            assertFalse(r.canSetOpeningInventoryCost(t))
            assertThrows(IllegalArgumentException::class.java) { r.saveOpeningInventoryCost(t, item.id, 1005, 2, "Missing owner authority", "denied") }
            r.setPermissionCheck(null)
            assertEquals(before, r.exportTenantSnapshot(t))
            assertEquals(1003L, r.inventoryCosting(t).stockValueMinor)
            assertEquals(25L, r.products(t).single().exactStockScaled)
            assertTrue(r.cashEntries(t).isEmpty())
            val recovered = r.restoreTenantSnapshot(before, "Recovered opening costs")
            assertEquals(listOf(original, correction), r.openingInventoryCostHistory(recovered.id, item.id))
            assertEquals(1003L, r.inventoryCosting(recovered.id).stockValueMinor)
            val shops = r.tenants()
            assertThrows(IllegalArgumentException::class.java) { r.restoreTenantSnapshot(before.copy(tables = before.tables - "opening_inventory_costs"), "Missing declaration history") }
            assertEquals(shops, r.tenants())
        }
    }

    @Test fun fifoAnalysisAndSourceExportConserveKnownCostsAndKeepCountAdditionsUnknown() {
        repository().use { r ->
            val t = r.createTenant("FIFO analysis").id
            val item = r.addProduct(t, "Soap", "piece", 500, 2.0)
            r.saveOpeningInventoryCost(t, item.id, 201, 0, "Original opening stock invoice", "opening")
            r.receiveStock(t, item.id, 3, 200, 0, "Wholesaler", "purchase")
            r.openCashShift(t, 0)
            val sale = r.checkout(t, listOf(CartLine(item, 3)), 1500, operationId = "sale")
            val before = r.exportTenantSnapshot(t)
            val report = r.inventoryCosting(t)
            assertEquals(400L, report.stockValueMinor)
            assertEquals(401L, report.originalSalesCogsMinor)
            assertEquals(401L, report.items.single().ledger.single { it.kind == "sale" && it.sourceId == sale.id }.costMinor)
            val csv = InventoryCostingCsv.review(report)
            assertTrue(csv.contains("source movement"))
            assertTrue(csv.contains("4.01"))
            assertEquals(before, r.exportTenantSnapshot(t))
            r.adjustStock(t, item.id, 3, "Uncosted count addition", "count", expectedStock = 2.0)
            val counted = r.inventoryCosting(t)
            assertNull(counted.stockValueMinor)
            assertTrue(counted.items.single().gaps.isNotEmpty())
            assertTrue(InventoryCostingCsv.review(counted).contains("Unavailable"))
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) }
            assertThrows(IllegalArgumentException::class.java) { r.inventoryCosting(t) }
            r.setPermissionCheck(null)
        }
    }

    @Test fun customLateDayBandsReconcileToDebtAndUnassignedPaymentsKeepExactAgeingUnknown() {
        repository().use { r ->
            val t = r.createTenant("Debt ageing").id
            val day = LocalDate.now(ZoneId.of("Africa/Lagos")).plusDays(46)
            val customer = r.addCustomer(t, "=Amina")
            val item = r.addProduct(t, "Soap", "piece", 100, 10.0)
            listOf(0L, 1L, 15L, 16L, 45L, 46L).forEachIndexed { index, late ->
                r.checkout(t, listOf(CartLine(item, 1)), 0, customer.id, operationId = "sale-$index", dueDate = day.minusDays(late).toString())
            }
            val before = r.exportTenantSnapshot(t)
            val schedule = AgeingSchedule.parse(" 15, 45 ")
            val row = DebtAgeingService.build(t, r.customers(t), r.sales(t), r.repayments(t), day).single()
            assertEquals(listOf(100L, 200L, 200L, 100L, 0L), ConfigurableAgeingService.amounts(row, day, schedule))
            val csv = ConfigurableAgeingService.csv(t, listOf(row), day, schedule, false)
            assertTrue(csv.contains("'=Amina"))
            assertTrue(csv.contains("Current saved balances; not a historical balance"))
            assertEquals(before, r.exportTenantSnapshot(t))
            r.openCashShift(t, 0)
            r.recordRepayment(t, customer.id, 50, "unassigned")
            val unassigned = DebtAgeingService.build(t, r.customers(t), r.sales(t), r.repayments(t), day).single()
            assertEquals(550L, unassigned.currentDebtMinor)
            assertNull(ConfigurableAgeingService.amounts(unassigned, day, schedule))
            assertTrue(ConfigurableAgeingService.csv(t, listOf(unassigned), day, schedule, false).contains("\"false\",\"\",\"\",\"\",\"\",\"\""))
            val recovered = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Recovered customer ageing")
            val recoveredRow = DebtAgeingService.build(recovered.id, r.customers(recovered.id), r.sales(recovered.id), r.repayments(recovered.id), day).single()
            assertEquals(550L, recoveredRow.currentDebtMinor)
            assertNull(ConfigurableAgeingService.amounts(recoveredRow, day, schedule))
        }
    }

    @Test fun historicalWatCutoffRetainsSettledCustomersAndExcludesLaterRepaymentAndAssignment() {
        val item = Product("item", "shop", "Rice", "bag", 1000, 10.0)
        val sale = Sale("sale", "shop", listOf(CartLine(item, 1)), 1000, 0, 1000, "customer", "2026-11-01T22:59:59Z", "2026-11-02")
        val payment = CustomerRepayment("payment", "shop", "customer", 1000, "2026-11-01T23:00:00Z")
        val assignment = RepaymentAllocation("assignment", "shop", "customer", payment.id, sale.id, 1000, "2026-11-03T00:00:00Z")
        val customers = listOf(Customer("customer", "shop", "Amina", 0))
        val day = LocalDate.parse("2026-11-01")
        val historical = HistoricalCreditService.build("shop", customers, listOf(sale), listOf(payment), listOf(assignment), emptyList(), day)
        val row = historical.rows.single()
        assertEquals(1000L, row.currentDebtMinor)
        assertEquals(listOf(1000L, 0L, 0L, 0L, 0L), ConfigurableAgeingService.amounts(row, day, AgeingSchedule.parse("15,45")))
        assertTrue(ConfigurableAgeingService.csv("shop", historical.rows, day, AgeingSchedule.parse("15,45"), true).contains("Recorded history through 2026-11-01 WAT"))
        assertTrue(HistoricalCreditService.build("shop", customers, listOf(sale), listOf(payment), listOf(assignment), emptyList(), day.plusDays(1)).rows.isEmpty())
        assertTrue(HistoricalCreditService.build("shop", customers, listOf(sale.copy(createdAt = "2026-11-01T23:00:00Z")), listOf(payment), listOf(assignment), emptyList(), day).rows.isEmpty())
    }

    @Test fun secondaryExportPermissionRevocationIsRecheckedWithoutFinancialMutation() {
        repository().use { r ->
            val t = r.createTenant("Export authority").id
            r.addProduct(t, "Soap", "piece", 100, 0.0)
            val before = r.exportTenantSnapshot(t)
            r.authorizeAndroidStockCostsExport(t)
            r.authorizeAndroidPurchasePricesExport(t)
            r.authorizeAndroidCustomerAgeingExport(t)
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) }
            assertThrows(IllegalArgumentException::class.java) { r.authorizeAndroidStockCostsExport(t) }
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_SUPPLIERS) }
            assertThrows(IllegalArgumentException::class.java) { r.authorizeAndroidPurchasePricesExport(t) }
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.VIEW_SALES) }
            assertThrows(IllegalArgumentException::class.java) { r.authorizeAndroidCustomerAgeingExport(t) }
            r.setPermissionCheck(null)
            assertEquals(before, r.exportTenantSnapshot(t))
        }
    }

    @Test fun invalidBandsForeignRowsAndNonReconcilingDebtRejectRatherThanInferBalances() {
        listOf("", "0", "30,7", "7,7", "7.5,30", "-1,7", "36501", "1,2,3,4,5,6,7,8,9").forEach { text ->
            assertThrows(IllegalArgumentException::class.java) { AgeingSchedule.parse(text) }
        }
        val item = Product("item", "shop", "Rice", "bag", 100, 1.0)
        val sale = Sale("sale", "shop", listOf(CartLine(item, 1)), 100, 0, 100, "customer", "2026-11-01T00:00:00Z")
        val date = LocalDate.parse("2026-11-02")
        val row = DebtAgeingService.build("shop", listOf(Customer("customer", "shop", "Amina", 100)), listOf(sale), emptyList(), date).single()
        assertThrows(IllegalArgumentException::class.java) { ConfigurableAgeingService.csv("foreign", listOf(row), date, AgeingSchedule.DEFAULT, false) }
        assertThrows(IllegalArgumentException::class.java) { ConfigurableAgeingService.csv("shop", listOf(row, row), date, AgeingSchedule.DEFAULT, false) }
        assertThrows(IllegalArgumentException::class.java) { ConfigurableAgeingService.amounts(row.copy(customer = row.customer.copy(balanceMinor = 101)), date, AgeingSchedule.DEFAULT) }
    }
}
