package pos.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class AndroidProductPhotoTest {
    private fun image(color: Int): ImageUpload {
        val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color); bitmap.setPixel(0, 0, Color.WHITE)
            return ImageUpload.fromBytes(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
        } finally { bitmap.recycle() }
    }
    private fun tick() { Thread.sleep(3) }

    @Test fun galleryEditsRetainMainAndFinancialHistoryRejectStaleDeniedAndOverLimitWritesAndRestore() {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use { r ->
            val t = r.createTenant("Native photo gallery").id
            val item = r.addProduct(t, "Soap", "piece", 500, 5.0)
            r.openCashShift(t, 100)
            r.checkout(t, listOf(CartLine(item, 1)), 500, operationId = "photo-original-sale")
            val financialBefore = r.sales(t)
            val main = image(Color.LTGRAY)
            val selection = r.saveImage(t, "product", item.id, main, 0, "Initial main photo", "main")
            val blue = image(Color.BLUE); val cyan = image(Color.CYAN)
            val first = r.saveGalleryPhoto(t, item.id, null, blue, 0, "First extra view", "first")
            assertEquals(first, r.saveGalleryPhoto(t, item.id, null, blue, 0, "First extra view", "first"))
            tick()
            val second = r.saveGalleryPhoto(t, item.id, null, cyan, 0, "Second extra view", "second")
            val adjusted = blue.adjust(1, ImageCrop(left = 25))
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(adjusted.bytes, 0, adjusted.bytes.size)
            try { assertEquals(15, bitmap.width); assertEquals(40, bitmap.height) } finally { bitmap.recycle() }
            tick()
            val replacement = r.saveGalleryPhoto(t, item.id, first.photoId, adjusted, first.version, "Rotate and crop view", "adjust")
            assertEquals(2L, replacement.version)
            assertEquals(replacement, r.saveGalleryPhoto(t, item.id, first.photoId, adjusted, first.version, "Rotate and crop view", "adjust"))
            var before = r.exportTenantSnapshot(t)
            assertThrows(IllegalArgumentException::class.java) { r.saveGalleryPhoto(t, item.id, null, cyan, 0, "Duplicate image rejected", "duplicate") }
            val rejected = image(Color.MAGENTA)
            tick()
            assertThrows(IllegalArgumentException::class.java) { r.saveGalleryPhoto(t, item.id, first.photoId, rejected, first.version, "Stale edit rejected", "stale") }
            assertEquals(before, r.exportTenantSnapshot(t))
            assertThrows(IllegalStateException::class.java) { r.imageBytes(t, rejected.assetId) }
            tick()
            val removed = r.saveGalleryPhoto(t, item.id, second.photoId, null, second.version, "Remove unused extra view", "remove")
            assertNull(removed.assetId)
            assertArrayEquals(cyan.bytes, r.imageBytes(t, cyan.assetId))
            for ((index, color) in listOf(Color.GREEN, Color.RED, Color.YELLOW, Color.MAGENTA, Color.DKGRAY).withIndex()) {
                tick(); r.saveGalleryPhoto(t, item.id, null, image(color), 0, "Another item view", "fill-$index")
            }
            assertEquals(PRODUCT_GALLERY_LIMIT, r.productGalleryHistory(t, item.id).associateBy { it.photoId }.values.count { it.assetId != null })
            before = r.exportTenantSnapshot(t)
            val excess = image(0xffff8800.toInt())
            tick()
            assertThrows(IllegalArgumentException::class.java) { r.saveGalleryPhoto(t, item.id, null, excess, 0, "Over limit rejected", "excess") }
            assertEquals(before, r.exportTenantSnapshot(t))
            assertThrows(IllegalStateException::class.java) { r.imageBytes(t, excess.assetId) }
            r.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) { "Stock permission revoked" } }
            assertThrows(IllegalArgumentException::class.java) { r.productGalleryHistory(t, item.id) }
            assertThrows(IllegalArgumentException::class.java) { r.saveGalleryPhoto(t, item.id, first.photoId, null, replacement.version, "Denied removal", "denied") }
            r.setPermissionCheck(null)
            assertEquals(before, r.exportTenantSnapshot(t))
            val foreign = r.createTenant("Other photo shop").id
            assertThrows(IllegalStateException::class.java) { r.saveGalleryPhoto(foreign, item.id, null, excess, 0, "Wrong shop rejected", "foreign") }
            assertEquals(selection, r.imageSelection(t, "product", item.id))
            assertArrayEquals(main.bytes, r.imageBytes(t, main.assetId))
            assertEquals(financialBefore, r.sales(t)); assertEquals(4L, r.products(t).single().exactStockScaled)
            assertEquals(600L, r.expectedCash(t, r.activeCashShift(t)!!.id))
            val history = r.productGalleryHistory(t, item.id)
            val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t), "Restored photo shop")
            assertEquals(history, r.productGalleryHistory(restored.id, item.id))
            assertArrayEquals(adjusted.bytes, r.imageBytes(restored.id, adjusted.assetId))
            assertArrayEquals(cyan.bytes, r.imageBytes(restored.id, cyan.assetId))
            assertEquals(main.assetId, r.imageSelection(restored.id, "product", item.id).assetId)
            assertEquals(600L, r.expectedCash(restored.id, r.activeCashShift(restored.id)!!.id))
        }
    }
}
