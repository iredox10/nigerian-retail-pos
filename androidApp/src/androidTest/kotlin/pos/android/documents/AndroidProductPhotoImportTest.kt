package pos.android.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidProductPhotoImportTest {
    private fun fixture(block: (Context, File, PosRepository, String) -> Unit) {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val folder=File(context.cacheDir,"receipts/bulk-photo-qa-${UUID.randomUUID()}").apply {check(mkdirs())}
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        try {PosRepository(":memory:").use {r ->block(context,folder,r,r.createTenant("Native photo import").id)}}
        finally {folder.deleteRecursively()}
    }
    private fun image(file:File,color:Int):File {
        val bitmap=Bitmap.createBitmap(24,12,Bitmap.Config.ARGB_8888)
        try {bitmap.eraseColor(color);file.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}
        finally {bitmap.recycle()}
        return file
    }
    private fun uri(context:Context,file:File,name:String=file.name)=FileProvider.getUriForFile(context,"${context.packageName}.files",file,name)
    private fun staged(context:Context)=File(context.cacheDir,"product-photo-imports").list()?.toSet().orEmpty()

    @Test fun nativeDocumentsMatchFrozenCodesAndImportAtomicallyWithoutChangingStockCashOrGallery()=fixture {context,folder,r,t ->
        val a=r.addProduct(t,"Soap","piece",500,5.0)
        r.updateProductMetadata(t,a.id,ProductMetadata(sku="SOAP-200"),"Stable photo code")
        val b=r.addProduct(t,"Malt","bottle",600,4.0,"001234567890")
        val archived=r.addProduct(t,"Old item","piece",100,1.0,"009999")
        r.archiveProduct(t,archived.id,true)
        r.openCashShift(t,100);r.checkout(t,listOf(CartLine(a,1)),500,operationId="original-sale")
        val financial=r.sales(t)
        val first=image(File(folder,"soap-200.png"),Color.BLUE)
        val second=image(File(folder,"001234567890.png"),Color.CYAN)
        val old=image(File(folder,"009999.png"),Color.GRAY)
        val unknown=image(File(folder,"unknown.png"),Color.YELLOW)
        val stagingBefore=staged(context)
        val preview=r.reviewAndroidProductPhotos(context,t,listOf(uri(context,first),uri(context,second),uri(context,old),uri(context,unknown)))
        assertEquals(stagingBefore,staged(context))
        assertEquals(2,preview.rows.count {it.candidate!=null});assertEquals(2,preview.rows.count {it.skippedReason!=null})
        val names=setOf(first.name,second.name)
        val blue=preview.rows.single {it.filename==first.name}.candidate!!.image
        val cyan=preview.rows.single {it.filename==second.name}.candidate!!.image
        val competing=ImageUpload.fromFile(old.toPath())
        r.saveImage(t,"product",a.id,competing,0,"Concurrent main photo","competing")
        val before=r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) {r.importProductPhotos(t,preview,names,"Reviewed batch")}
        assertEquals(before,r.exportTenantSnapshot(t));assertNull(r.imageSelection(t,"product",b.id).assetId)
        assertThrows(IllegalStateException::class.java) {r.imageBytes(t,cyan.assetId)}
        val fresh=r.reviewAndroidProductPhotos(context,t,listOf(uri(context,first),uri(context,second)))
        image(first,Color.MAGENTA) // Provider content changing later must not change the reviewed bytes.
        assertEquals(2,r.importProductPhotos(t,fresh,names,"Reviewed batch"))
        assertEquals(blue.assetId,r.imageSelection(t,"product",a.id).assetId)
        assertEquals(cyan.assetId,r.imageSelection(t,"product",b.id).assetId)
        assertEquals(2,r.importProductPhotos(t,fresh,names,"Reviewed batch"))
        assertEquals(2,r.imageHistory(t,"product",a.id).size);assertEquals(1,r.imageHistory(t,"product",b.id).size)
        r.saveImage(t,"product",a.id,competing,2,"Later separate main photo","later")
        assertEquals(2,r.importProductPhotos(t,fresh,names,"Reviewed batch"))
        assertEquals(competing.assetId,r.imageSelection(t,"product",a.id).assetId)
        val duplicate=r.reviewAndroidProductPhotos(context,t,listOf(uri(context,first,"SOAP-200.png"),uri(context,second,"SOAP-200.jpg")))
        assertEquals(2,duplicate.rows.count {it.skippedReason?.contains("More than one file")==true})
        val other=r.createTenant("Foreign import shop").id
        assertThrows(IllegalArgumentException::class.java) {r.importProductPhotos(other,fresh,names,"Wrong shop")}
        assertTrue(r.productGalleryHistory(t,a.id).isEmpty())
        assertEquals(financial,r.sales(t));assertEquals(4L,r.products(t).single {it.id==a.id}.exactStockScaled)
        assertEquals(600L,r.expectedCash(t,r.activeCashShift(t)!!.id))
        val restored=r.restoreTenantSnapshot(r.exportTenantSnapshot(t),"Restored imported photos")
        assertArrayEquals(cyan.bytes,r.imageBytes(restored.id,cyan.assetId))
        assertEquals(competing.assetId,r.imageSelection(restored.id,"product",a.id).assetId)
    }

    @Test fun unsafeDuplicateOversizedAndDeniedDocumentsLeaveNoStagingOrBusinessChanges()=fixture {context,folder,r,t ->
        val source=image(File(folder,"SOAP.png"),Color.BLUE)
        val before=r.exportTenantSnapshot(t);val stagingBefore=staged(context)
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,listOf(uri(context,source,"../escape.png")))}
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,listOf(uri(context,source,"same.png"),uri(context,source,"SAME.PNG")))}
        val big=image(File(folder,"large.png"),Color.CYAN)
        RandomAccessFile(big,"rw").use {it.setLength(ANDROID_PHOTO_FILE_BYTES.toLong()+1)}
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,listOf(uri(context,big)))}
        val many=(0..64).map {uri(context,source,"item-$it.png")}
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,many)}
        RandomAccessFile(big,"rw").use {it.setLength(5L*1024*1024)}
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,(0..13).map {uri(context,big,"batch-$it.png")})}
        r.setPermissionCheck {_,p ->require(p!=StaffPermission.MANAGE_STOCK) {"Stock permission revoked"}}
        assertThrows(IllegalArgumentException::class.java) {r.reviewAndroidProductPhotos(context,t,listOf(uri(context,source)))}
        r.setPermissionCheck(null)
        assertEquals(before,r.exportTenantSnapshot(t));assertEquals(stagingBefore,staged(context))
    }
}
