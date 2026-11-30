package pos.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.documents.*
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import java.util.UUID
import java.io.ByteArrayOutputStream
import pos.output.CsvData

@RunWith(AndroidJUnit4::class)
class AndroidCsvExportTest {
    @Test fun nativeExportsAreScopedAuthorizedConsistentAndLeaveFinancialRecordsUnchanged() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val directory=java.io.File(context.cacheDir,"csv-export-${UUID.randomUUID()}").apply {mkdirs()}
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        try {PosRepository(directory.resolve("pos.db").path).use {repo ->
            val shop=repo.createTenant("Export shop").id
            val other=repo.createTenant("Another shop").id
            val item=repo.addProduct(shop,"=Unsafe name","piece",12345,5.0)
            repo.addProduct(other,"Must stay private","piece",999,1.0)
            val customer=repo.addCustomer(shop,"Ada")
            repo.openCashShift(shop,100000)
            repo.checkout(shop,listOf(CartLine(item,2)),24690,operationId="sale",cashGivenMinor=30000)
            repo.recordExpense(shop,"Transport","Fare, paid",12345,"expense")
            val credit=repo.checkout(shop,listOf(CartLine(item,1)),0,customer.id,"credit-sale")
            repo.recordRepayment(shop,customer.id,1000,"payment")
            val payment=repo.repayments(shop,customer.id).single()
            val assignments=(0 until 21).map {index ->repo.allocateRepayment(shop,payment.id,credit.id,10,"assignment-$index")}
            val correction=repo.reverseRepaymentAllocation(shop,assignments.first().id,"=Wrong receipt chosen","correction")
            repo.setReorderLevel(shop,item.id,4,"reminder")
            val archived=repo.addProduct(shop,"Archived low stock","piece",100,1.0)
            repo.setReorderLevel(shop,archived.id,4,"archived-reminder")
            repo.archiveProduct(shop,archived.id,true)
            val rice=repo.addProduct(shop,"=Loose rice","kg",2000,1.0,quantityPrecision=3)
            val receipt=repo.receiveStock(shop,rice.id,1375,1000,1000,"Supplier, original","measured-stock")
            repo.updateProduct(shop,rice.id,"Current rice",rice.unit,2200,null,"renamed-rice")
            val before=repo.exportTenantSnapshot(shop)
            val beforeOther=repo.exportTenantSnapshot(other)
            val all=AndroidCsvKind.entries.associateWith {repo.prepareAndroidCsv(shop,it)}
            assertEquals(2,all.getValue(AndroidCsvKind.SALES).rowCount)
            assertTrue(all.getValue(AndroidCsvKind.SALES).csv.contains("\"300.00\",\"53.10\""))
            assertTrue(all.getValue(AndroidCsvKind.CASH).csv.contains("\"-123.45\""))
            assertTrue(all.getValue(AndroidCsvKind.STOCK).csv.contains("\"'=Unsafe name\""))
            val receipts=all.getValue(AndroidCsvKind.STOCK_RECEIPTS)
            assertEquals(1,receipts.rowCount)
            assertEquals(CsvData.stockReceipts(shop,repo.stockReceipts(shop)),receipts.csv)
            assertTrue(receipts.csv.contains(receipt.id));assertTrue(receipts.csv.contains("\"1.375\""))
            assertTrue(receipts.csv.contains("\"'=Loose rice\""));assertFalse(receipts.csv.contains("Current rice"))
            val goods=repo.products(shop,true)
            val movements=goods.flatMap {repo.inventoryMovements(shop,it.id)}
            assertEquals(CsvData.inventoryMovements(shop,goods,movements),all.getValue(AndroidCsvKind.STOCK_MOVEMENTS).csv)
            assertTrue(all.getValue(AndroidCsvKind.STOCK_MOVEMENTS).csv.contains("purchase:${receipt.id}"))
            assertTrue(all.getValue(AndroidCsvKind.STOCK_MOVEMENTS).csv.contains("Current rice"))
            val low=all.getValue(AndroidCsvKind.LOW_STOCK)
            assertEquals(1,low.rowCount);assertTrue(low.csv.contains(item.id));assertFalse(low.csv.contains(archived.id))
            assertEquals(CsvData.products(shop,repo.lowStockProducts(shop)),low.csv)
            val assigned=all.getValue(AndroidCsvKind.PAYMENT_ASSIGNMENTS)
            assertEquals(21,assigned.rowCount);assertNotEquals(assigned.csv,assigned.previewCsv)
            assertTrue(assigned.csv.contains(assignments.first().id));assertTrue(assigned.csv.contains(payment.id));assertTrue(assigned.csv.contains(credit.id))
            assertTrue(assigned.csv.contains("\"Undone\""));assertTrue(assigned.csv.contains("\"Active\""));assertTrue(assigned.csv.contains("\"'=Wrong receipt chosen\""))
            val corrections=all.getValue(AndroidCsvKind.ASSIGNMENT_CORRECTIONS)
            assertEquals(1,corrections.rowCount);assertTrue(corrections.csv.contains(correction.id));assertTrue(corrections.csv.contains(assignments.first().id))

            all.values.forEach {export ->
                assertEquals(shop,export.tenantId)
                if(export.rowCount<=20)assertEquals(export.csv,export.previewCsv) else assertTrue(export.csv.startsWith(export.previewCsv))
                val output=ByteArrayOutputStream()
                repo.saveAndroidCsv(shop,export) {output}
                assertEquals(export.csv,output.toString("UTF-8"))
                assertFalse(export.csv.contains("Must stay private"))
                repo.authorizeAndroidCsvSave(shop,export)
            }
            denied {repo.authorizeAndroidCsvSave(other,all.getValue(AndroidCsvKind.SALES))}
            repo.setPermissionCheck {_,permission ->require(permission==StaffPermission.VIEW_REPORTS)}
            AndroidCsvKind.entries.forEach {denied {repo.prepareAndroidCsv(shop,it)}}
            denied {repo.authorizeAndroidCsvSave(shop,all.getValue(AndroidCsvKind.CASH))}
            var opened=false
            AndroidCsvKind.entries.forEach {kind ->denied {repo.saveAndroidCsv(shop,all.getValue(kind)) {opened=true;ByteArrayOutputStream()}}}
            assertFalse(opened)
            repo.setPermissionCheck {_,_ ->throw IllegalArgumentException("Session locked")}
            denied {repo.authorizeAndroidCsvSave(shop,all.getValue(AndroidCsvKind.SALES))}
            repo.setPermissionCheck(null)
            assertEquals(before,repo.exportTenantSnapshot(shop))
            assertEquals(beforeOther,repo.exportTenantSnapshot(other))
        }}finally {directory.deleteRecursively()}
    }
    private fun denied(action:()->Unit) {try {action();fail("Unauthorized export accepted")}catch(_:IllegalArgumentException){}}
}
