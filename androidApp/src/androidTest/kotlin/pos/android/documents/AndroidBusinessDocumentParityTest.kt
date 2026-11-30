package pos.android.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import pos.output.BusinessDocumentKind
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AndroidBusinessDocumentParityTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun database(block: (PosRepository, String) -> Unit) {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use { repo -> block(repo, repo.createTenant("Document shop").id) }
    }

    @Test fun currentTermsRejectStaleWhileHistoricalRevisionKeepsFrozenContactAndMoney() = database { repo, shop ->
        val product = repo.addProduct(shop,"Rice","kg",12345,20.0,quantityPrecision=3)
        val date = LocalDate.now(ZoneId.of("Africa/Lagos")).plusDays(5).toString()
        val quote = repo.issueQuotation(shop,listOf(QuotationLineInput(product.id,null,1375,12345)),date,
            QuotationCustomer(null,"Frozen customer",address="Frozen address"),"Original terms","quote-doc")
        val first = repo.prepareAndroidQuotationDocument(shop,quote)
        assertTrue(first.text.contains("1.375 kg x ₦123.45 = ₦169.74"))
        assertTrue(first.text.contains("Frozen address")); assertTrue(first.text.contains("does not reserve stock"))
        repo.reviseQuotation(shop,quote.id,listOf(QuotationLineInput(product.id,null,2000,12345)),date,null,"New terms","Customer changed quantity",quote.version,"quote-revised")
        assertThrows(IllegalArgumentException::class.java) { repo.authorizeAndroidBusinessDocument(shop,first) }
        val before = repo.exportTenantSnapshot(shop)
        val historical = repo.prepareAndroidQuotationDocument(shop,quote,true)
        repo.authorizeAndroidBusinessDocument(shop,historical)
        assertEquals(first.text,historical.text)
        val file = writeAndroidBusinessDocumentPdf(context,historical)
        try { assertEquals("%PDF-",file.inputStream().use { ByteArray(5).also { bytes -> java.io.DataInputStream(it).readFully(bytes) }.toString(Charsets.US_ASCII) }) }
        finally { file.delete() }
        assertEquals(before,repo.exportTenantSnapshot(shop))
    }

    @Test fun invoiceDeliveryAndCreditCopiesConserveFinancialStateAndRejectChangedReturns() = database { repo, shop ->
        val product = repo.addProduct(shop,"Soap","piece",100,12.0)
        val customer = repo.addCustomer(shop,"Ada")
        repo.openCashShift(shop,0)
        val sale = repo.checkout(shop,listOf(CartLine(product,10)),500,customer.id,"document-sale")
        val delivery = repo.prepareAndroidSaleDocument(shop,sale.id,BusinessDocumentKind.DELIVERY_NOTE)
        val returned = repo.returnItems(shop,sale.id,mapOf(product.id to 6),true,"Wrong variety","document-return")
        assertThrows(IllegalArgumentException::class.java) { repo.authorizeAndroidBusinessDocument(shop,delivery) }
        val before = repo.exportTenantSnapshot(shop)
        val invoice = repo.prepareAndroidSaleDocument(shop,sale.id,BusinessDocumentKind.SALES_INVOICE)
        val credit = repo.prepareAndroidSaleDocument(shop,sale.id,BusinessDocumentKind.CREDIT_NOTE,returned.id)
        val remaining = repo.prepareAndroidSaleDocument(shop,sale.id,BusinessDocumentKind.DELIVERY_NOTE)
        assertTrue(invoice.text.contains("Invoice total: ₦10.00")); assertTrue(invoice.text.contains("Customer owed at sale: ₦5.00"))
        assertTrue(credit.text.contains("Customer debt reduced: ₦5.00")); assertTrue(credit.text.contains("Cash refunded: ₦1.00"))
        assertTrue(remaining.text.contains("4 piece · Soap")); assertFalse(remaining.text.contains("₦"))
        for (document in listOf(invoice,credit,remaining)) {
            repo.authorizeAndroidBusinessDocument(shop,document)
            val file = writeAndroidBusinessDocumentPdf(context,document)
            try { ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { assertTrue(it.pageCount>=1) } } }
            finally { file.delete() }
        }
        assertEquals(before,repo.exportTenantSnapshot(shop))
        val other = repo.createTenant("Other shop").id
        assertThrows(IllegalArgumentException::class.java) { repo.authorizeAndroidBusinessDocument(other,invoice) }
        repo.setPermissionCheck { _, permission -> require(permission != StaffPermission.VIEW_SALES) { "Sales permission revoked" } }
        assertThrows(IllegalArgumentException::class.java) { repo.authorizeAndroidBusinessDocument(shop,invoice) }
        assertThrows(IllegalArgumentException::class.java) { repo.prepareAndroidSaleDocument(shop,sale.id,BusinessDocumentKind.CREDIT_NOTE,returned.id) }
    }

    @Test fun nativeDocumentPaginationHasBoundedInkAndRejectsOversizedOutputWithoutCacheRemains() {
        val text = "W".repeat(4000)+"\n"+(1..160).joinToString("\n") { "Exact amount ${money(Long.MAX_VALUE)}" }
        val file = writeAndroidTextPdf(context,text,"QUOTATION","quotation-id · revision 1")
        try { ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { pdf ->
            assertTrue(pdf.pageCount>1)
            for(index in 0 until pdf.pageCount) pdf.openPage(index).use { page ->
                val bitmap=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                try { bitmap.eraseColor(Color.WHITE);page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    for(y in 0 until page.height) { assertEquals(Color.WHITE,bitmap.getPixel(10,y));assertEquals(Color.WHITE,bitmap.getPixel(585,y)) }
                } finally { bitmap.recycle() }
            }
        } } } finally { file.delete() }
        val folder = File(context.cacheDir,"documents"); val before=folder.list()?.toSet().orEmpty()
        assertThrows(IllegalArgumentException::class.java) { writeAndroidTextPdf(context,"Too many lines\n".repeat(12000),"QUOTATION","revision 1") }
        assertEquals(before,folder.list()?.toSet().orEmpty())
    }

    @Test fun corruptDeclaredArtworkFailsAndModernThermalDecorationIsMonochrome() {
        val details=ShopDetails("Thermal merchant",receiptPaper="58mm",appearance=ReceiptAppearance(style="modern",accentHex="#0000FF"))
        val sample=androidReceiptDesignSource(details,null,null)
        val folder=File(context.cacheDir,"receipts");val before=folder.list()?.toSet().orEmpty()
        assertThrows(IllegalArgumentException::class.java) { writeAndroidReceiptPdf(context,sample.copy(artwork=byteArrayOf(1,2,3))) }
        assertThrows(IllegalArgumentException::class.java) { writeAndroidReceiptPdf(context,sample.copy(details=details.copy(appearance=details.appearance.copy(artworkAssetId="missing")))) }
        assertEquals(before,folder.list()?.toSet().orEmpty())
        val file=writeAndroidReceiptPdf(context,sample)
        try { ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { pdf ->
            assertEquals(1,pdf.pageCount)
            pdf.openPage(0).use { page ->
                assertTrue(page.height>=227);assertTrue(page.height<567)
                val bitmap=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                try { bitmap.eraseColor(Color.WHITE);page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    for(y in 0 until page.height)for(x in 0 until page.width) { val c=bitmap.getPixel(x,y);assertEquals(Color.red(c),Color.green(c));assertEquals(Color.green(c),Color.blue(c)) }
                } finally { bitmap.recycle() }
            }
        } } } finally { file.delete() }
    }
}
