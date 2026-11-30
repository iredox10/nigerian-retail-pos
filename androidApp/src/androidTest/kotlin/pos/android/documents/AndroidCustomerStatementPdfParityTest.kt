package pos.android.documents

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import pos.output.*
import pos.screens.ReportDateRange
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidCustomerStatementPdfParityTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun statement(repo:PosRepository,shop:String,customerId:String,range:ReportDateRange):DatedCustomerStatement {
        val complete=CustomerStatementService.build(shop,repo.customers(shop).single {it.id==customerId},repo.sales(shop),repo.repayments(shop),repo.creditReturnReductions(shop),repo.debtAdjustments(shop),repo.advanceFundedRepaymentIds(shop))
        return DatedCustomerStatementService.build(complete,range)
    }

    @Test fun frozenDatesAndCurrentDebtStayDistinctAndStaleDeniedOrForeignCopiesFailWithoutFinancialWrites() {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use {repo ->
            val shop=repo.createTenant("Statement shop").id
            val customer=repo.addCustomer(shop,"Ada")
            val product=repo.addProduct(shop,"Soap","piece",100,10.0)
            repo.openCashShift(shop,0)
            repo.checkout(shop,listOf(CartLine(product,10)),500,customer.id,"statement-sale")
            val yesterday=LocalDate.now(ZoneId.of("Africa/Lagos")).minusDays(1)
            val range=ReportDateRange(yesterday,yesterday)
            val before=repo.exportTenantSnapshot(shop)
            val document=repo.prepareAndroidCustomerStatementDocument(shop,statement(repo,shop,customer.id,range))
            assertTrue(document.text.contains("Closing debt: ₦0.00"))
            assertTrue(document.text.contains("Current debt, all saved dates: ₦5.00"))
            assertTrue(document.text.contains("current, not historical snapshots"))
            repo.authorizeAndroidCustomerStatementDocument(shop,document)
            val file=writeAndroidTextPdf(context,document.text,"CUSTOMER STATEMENT",customer.id)
            try {ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use {fd ->PdfRenderer(fd).use {assertTrue(it.pageCount>=1)}}}
            finally {file.delete()}
            assertEquals(before,repo.exportTenantSnapshot(shop))
            val foreign=repo.createTenant("Foreign").id
            assertThrows(IllegalArgumentException::class.java){repo.authorizeAndroidCustomerStatementDocument(foreign,document)}
            repo.setPermissionCheck {_,permission ->require(permission!=StaffPermission.MANAGE_CUSTOMERS){"Customer access revoked"}}
            assertThrows(IllegalArgumentException::class.java){repo.authorizeAndroidCustomerStatementDocument(shop,document)}
            repo.setPermissionCheck(null)
            repo.recordRepayment(shop,customer.id,100,"later-payment")
            assertThrows(IllegalArgumentException::class.java){repo.authorizeAndroidCustomerStatementDocument(shop,document)}
            val refreshed=repo.prepareAndroidCustomerStatementDocument(shop,statement(repo,shop,customer.id,range))
            repo.updateCustomer(shop,customer.id,"Renamed Ada",null,null,null,"rename-customer")
            assertThrows(IllegalArgumentException::class.java){repo.authorizeAndroidCustomerStatementDocument(shop,refreshed)}
        }
    }

    @Test fun exactWatBoundaryRowsAndAllActivitiesProduceRealMultipagePdf() {
        val shop=Tenant("shop","Statement merchant")
        val product=Product("rice",shop.id,"Rice","bag",12345,100.0)
        val sale=Sale("original-sale",shop.id,listOf(CartLine(product,1)),12345,2345,10000,"customer","2026-11-01T12:00:00Z")
        val repayment=CustomerRepayment("debt-payment",shop.id,"customer",3210,"2026-11-02T23:00:00Z")
        val customer=Customer("customer",shop.id,"Ada",6790)
        val complete=CustomerStatementService.build(shop.id,customer,listOf(sale),listOf(repayment))
        val nov2=LocalDate.parse("2026-11-02")
        val earlier=DatedCustomerStatementService.build(complete,ReportDateRange(nov2,nov2))
        val earlierText=BusinessDocumentText.customerStatement(shop,earlier)
        assertTrue(earlierText.contains("Closing debt: ₦100.00"));assertTrue(earlierText.contains("Current debt, all saved dates: ₦67.90"))
        val nov3=nov2.plusDays(1)
        val later=DatedCustomerStatementService.build(complete,ReportDateRange(nov3,nov3))
        assertTrue(BusinessDocumentText.customerStatement(shop,later).contains("2026-11-03 00:00:00 WAT | Cash debt repayment"))
        val sales=(0 until 70).map {sale.copy(id="sale-$it",createdAt="2026-11-02T09:00:00Z")}
        val all=CustomerStatementService.build(shop.id,customer.copy(balanceMinor=700000),sales,emptyList())
        val text=BusinessDocumentText.customerStatement(shop,DatedCustomerStatementService.build(all,ReportDateRange(nov2,nov3)))
        assertTrue(text.contains("Source ID: sale-69"));assertTrue(text.contains("Closing debt: ₦7,000.00"))
        val file=writeAndroidTextPdf(context,text,"CUSTOMER STATEMENT","customer · $nov2 through $nov3 WAT")
        try {ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use {fd ->PdfRenderer(fd).use {assertTrue(it.pageCount>2)}}}
        finally {file.delete()}
    }

    @Test fun printAttributesRequestActualSelectedA4AndThermalMediaWithoutClaimingDelivery() {
        for(paper in listOf("A4","58mm","80mm")) {
            val source=androidReceiptDesignSource(ShopDetails("Print media",receiptPaper=paper,appearance=ReceiptAppearance(style="modern")),null,null)
            val file=writeAndroidReceiptPdf(context,source)
            try {
                val attributes=androidReceiptPrintAttributes(file,paper)
                val media=requireNotNull(attributes.mediaSize)
                if(paper=="A4")assertEquals(PrintAttributes.MediaSize.ISO_A4,media)
                else {
                    assertEquals(if(paper=="58mm")2283 else 3150,media.widthMils)
                    val pageHeight=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use {fd ->PdfRenderer(fd).use {pdf ->pdf.openPage(0).use {it.height}}}
                    assertEquals(kotlin.math.ceil(pageHeight/72.0*1000).toInt(),media.heightMils)
                }
                assertEquals(PrintAttributes.Margins.NO_MARGINS,attributes.minMargins)
            } finally {file.delete()}
        }
    }
}
