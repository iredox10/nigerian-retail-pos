package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.documents.*
import pos.android.scanning.decodeProductBarcode
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.*
import pos.data.*
import pos.domain.*
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class AndroidScanAndActivityParityTest {
    private fun fixture(run:(PosRepository,String)->Unit) {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use {repo ->run(repo,repo.createTenant("Scanner and history").id)}
    }
    private fun sample(text:String,format:BarcodeFormat,width:Int=640,height:Int=240):Triple<Int,Int,IntArray> {
        val matrix=MultiFormatWriter().encode(text,format,width,height)
        return Triple(matrix.width,matrix.height,IntArray(matrix.width*matrix.height) {index ->if(matrix[index%matrix.width,index/matrix.width])0xff000000.toInt() else 0xffffffff.toInt()})
    }

    @Test fun generatedBarcodesDecodeExactLeadingZerosAndRotatedSamplesWithoutInventingUnreadableCodes() {
        for((text,format) in listOf("00012345" to BarcodeFormat.CODE_128,"5901234123457" to BarcodeFormat.EAN_13,"ITEM:0001" to BarcodeFormat.QR_CODE)) {
            val (width,height,pixels)=sample(text,format)
            assertEquals(text,decodeProductBarcode(width,height,pixels))
            val rotated=IntArray(pixels.size)
            for(y in 0 until height)for(x in 0 until width)rotated[x*height+height-1-y]=pixels[y*width+x]
            assertEquals(text,decodeProductBarcode(height,width,rotated))
        }
        assertThrows(IllegalArgumentException::class.java) {decodeProductBarcode(100,100,IntArray(10000) {0xffffffff.toInt()})}
        assertThrows(IllegalArgumentException::class.java) {decodeProductBarcode(100,100,IntArray(1))}
    }

    @Test fun cameraCodeUsesExactMeasuredOrPackChoiceAndNeverRecordsPaymentOrSilentlyChoosesAmbiguousCodes()=fixture {repo,shop ->
        val rice=repo.addProduct(shop,"Rice","kg",1000,10.0,"00012345",quantityPrecision=3)
        val drink=repo.addProduct(shop,"Drink","bottle",100,48.0)
        val pack=repo.addSellingUnit(shop,drink.id,"carton",12,1100,"5901234123457")
        val snapshot=repo.exportTenantSnapshot(shop)
        val (width,height,pixels)=sample("00012345",BarcodeFormat.CODE_128)
        val measured=resolveSellBarcode(listOf(rice,drink),listOf(pack),decodeProductBarcode(width,height,pixels))
        assertEquals(1000,measured.quantity)
        assertEquals(1000L,measured.baseQuantity)
        val option=resolveSellBarcode(listOf(rice,drink),listOf(pack),"5901234123457")
        assertEquals(pack.id,option.sellingUnitId)
        assertEquals(12L,option.baseQuantity)
        val agreed=option.copy(discountPerUnitMinor=100,discountReason="Agreed carton price")
        val changed=addSellBarcode(listOf(measured,agreed),option)
        assertEquals(2,changed.last().quantity)
        assertEquals(24L,changed.last().baseQuantity)
        assertEquals(100L,changed.last().discountPerUnitMinor)
        assertEquals("Agreed carton price",changed.last().discountReason)
        assertEquals(3000L,cartTotal(changed))
        assertThrows(IllegalArgumentException::class.java) {resolveSellBarcode(listOf(rice,drink),listOf(pack),"unknown")}
        assertThrows(IllegalArgumentException::class.java) {resolveSellBarcode(listOf(rice,drink.copy(barcode=rice.barcode)),listOf(pack),rice.barcode!!)}
        assertThrows(IllegalArgumentException::class.java) {resolveSellBarcode(listOf(rice,drink),listOf(pack.copy(archived=true)),"5901234123457")}
        assertThrows(IllegalArgumentException::class.java) {addSellBarcode(listOf(agreed),option.copy(baseUnitsPerUnit=24))}
        assertEquals(snapshot,repo.exportTenantSnapshot(shop))
        assertTrue(repo.sales(shop).isEmpty())
    }

    @Test fun catalogueFiltersUseSavedMetadataAndReceiptFrequencyWithoutChangingPricesOrSales()=fixture {repo,shop ->
        val rice=repo.addProduct(shop,"Rice","kg",1000,10.0,quantityPrecision=3)
        val oil=repo.addProduct(shop,"Oil","bottle",200,10.0)
        repo.updateProductMetadata(shop,rice.id,ProductMetadata(category="Staples",favourite=true),"rice-metadata")
        val current=repo.products(shop)
        val riceNow=current.single {it.id==rice.id}
        repo.checkout(shop,listOf(CartLine(riceNow,1250)),1250,operationId="first")
        val frequent=repo.frequentItemIds(shop)
        val before=repo.exportTenantSnapshot(shop)
        assertEquals(listOf(rice.id),frequent)
        assertEquals(listOf(rice.id),filterSellCatalogue(current,emptyList(),"","favourites","Staples",frequent).map {it.id})
        assertEquals(listOf(rice.id),filterSellCatalogue(current,emptyList(),"","frequent",null,frequent).map {it.id})
        assertTrue(filterSellCatalogue(current,emptyList(),"Oil","favourites",null,frequent).isEmpty())
        assertEquals(listOf(oil.id),filterSellCatalogue(current,emptyList(),"oil","all",null,frequent).map {it.id})
        assertEquals(before,repo.exportTenantSnapshot(shop))
        repo.setPermissionCheck {_,permission ->require(permission!=StaffPermission.SELL) {"Selling access denied"}}
        assertThrows(IllegalArgumentException::class.java) {repo.frequentItemIds(shop)}
    }

    @Test fun activityPreviewKeepsOriginalIdentityFiltersWatDatesAndDeniesExportBeforeOpeningDestination()=fixture {repo,shop ->
        repo.setActorProvider {AuditActor(shop,"staff","=Recorded staff",StaffRole.CASHIER)}
        val product=repo.addProduct(shop,"Soap","piece",100,10.0)
        repo.setActorProvider(null)
        val events=repo.auditEvents(shop)
        val created=events.single {it.kind=="product.created"}
        val filter=AndroidActivityFilter(query="Recorded staff",kind="product.created")
        val reviewed=repo.prepareAndroidActivityCsv(shop,filter)
        assertEquals(listOf(created),reviewed.events)
        assertTrue(reviewed.csv.contains("'=Recorded staff"))
        val fake=created.copy(createdAt="2026-11-29T23:30:00Z")
        assertEquals(listOf(fake),AndroidActivityFilter(from="2026-11-30",through="2026-11-30").select(listOf(fake)))
        assertTrue(AndroidActivityFilter(from="2026-11-29",through="2026-11-29").select(listOf(fake)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) {AndroidActivityFilter(from="2026-11-30",through="2026-11-29").select(events)}
        val before=repo.exportTenantSnapshot(shop)
        val output=ByteArrayOutputStream()
        repo.saveAndroidActivityCsv(shop,reviewed) {output}
        assertEquals(reviewed.csv,output.toString("UTF-8"))
        assertEquals(before,repo.exportTenantSnapshot(shop))
        var opened=false
        assertThrows(IllegalArgumentException::class.java) {repo.saveAndroidActivityCsv(shop,reviewed.copy(csv="forged")) {opened=true;ByteArrayOutputStream()}}
        assertFalse(opened)
        repo.setPermissionCheck {_,permission ->require(permission!=StaffPermission.VIEW_REPORTS) {"History access revoked"}}
        assertThrows(IllegalArgumentException::class.java) {repo.saveAndroidActivityCsv(shop,reviewed) {opened=true;ByteArrayOutputStream()}}
        assertFalse(opened)
        repo.setPermissionCheck(null)
        val other=repo.createTenant("Other shop").id
        assertThrows(IllegalArgumentException::class.java) {repo.saveAndroidActivityCsv(other,reviewed) {opened=true;ByteArrayOutputStream()}}
        assertFalse(opened)
        assertEquals(10L,repo.products(shop).single {it.id==product.id}.exactStockScaled)
        assertTrue(repo.sales(shop).isEmpty())
    }
}
