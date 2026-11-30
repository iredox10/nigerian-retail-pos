package pos.android.documents

import android.content.Context
import android.graphics.BitmapFactory
import android.print.PrintAttributes
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.platform.AndroidPrivateFiles
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.StaffPermission
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.CRC32

@RunWith(AndroidJUnit4::class)
class AndroidBarcodeLabelParityTest {
    @Test fun nativeLabelPreservesStoredCodePackMeaningResolutionAndGuardsReviewedOutput() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.cacheDir, "receipts/label-parity-${UUID.randomUUID()}").apply { mkdirs() }
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open); AndroidPrivateFiles.install()
        try { PosRepository(File(directory, "pos.db").path).use { repo ->
            val shop = repo.createTenant("Native labels").id
            val item = repo.addProduct(shop, "Laundry soap", "piece", 45000, 24.0, "0012345678905")
            val pack = repo.addSellingUnit(shop, item.id, "six pack", 6, 250000, "PACK-0001")
            val labels = repo.androidBarcodeLabels(shop)
            assertEquals(2, labels.size)
            val base = labels.single { it.unitId == null }; val grouped = labels.single { it.unitId == pack.id }
            assertEquals("1 six pack = 6 piece", grouped.contents)
            assertEquals(250000L, grouped.priceMinor)
            val before = repo.exportTenantSnapshot(shop)
            val png = androidBarcodeLabelPng(context, base)
            assertEquals("pHYs", String(png, 37, 4, Charsets.US_ASCII))
            assertEquals(11811, ByteBuffer.wrap(png, 41, 4).int)
            assertEquals(11811, ByteBuffer.wrap(png, 45, 4).int)
            assertEquals(1, png[49].toInt())
            assertEquals(CRC32().apply { update(png, 37, 13) }.value.toInt(), ByteBuffer.wrap(png, 50, 4).int)
            val bitmap = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size))
            try {
                assertEquals(LABEL_WIDTH, bitmap.width); assertEquals(LABEL_HEIGHT, bitmap.height)
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))),
                    mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.CODE_128), DecodeHintType.TRY_HARDER to true))
                assertEquals("0012345678905", decoded.text)
            } finally { bitmap.recycle() }
            val output = File(directory, "label.png")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", output)
            repo.saveAndroidBarcodeLabel(shop, context, grouped, uri)
            assertTrue(output.length() > 0)
            assertEquals(before, repo.exportTenantSnapshot(shop))
            assertThrows(IllegalArgumentException::class.java) { androidBarcodeLabelPng(context, base.copy(barcode = "A".repeat(128))) }
            assertThrows(IllegalArgumentException::class.java) { androidBarcodeLabelPng(context, base.copy(barcode = "INVALID\nCODE")) }
            val labelPaper = PrintAttributes.MediaSize("test-label", "Label", 3150, 1969)
            requireAndroidBarcodeLabelMedia(PrintAttributes.Builder().setMediaSize(labelPaper).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build())
            assertThrows(IllegalArgumentException::class.java) {
                requireAndroidBarcodeLabelMedia(PrintAttributes.Builder().setMediaSize(labelPaper).setMinMargins(PrintAttributes.Margins(1, 0, 0, 0)).build())
            }
            output.writeText("untouched")
            repo.updateProduct(shop, item.id, item.name, item.unit, 50000, item.barcode, "price")
            assertThrows(IllegalArgumentException::class.java) { repo.saveAndroidBarcodeLabel(shop, context, base, uri) }
            assertEquals("untouched", output.readText())
            repo.archiveSellingUnit(shop, pack.id, true)
            assertThrows(IllegalArgumentException::class.java) { repo.saveAndroidBarcodeLabel(shop, context, grouped, uri) }
            val current = repo.androidBarcodeLabels(shop).single()
            repo.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) { "Permission removed" } }
            assertThrows(IllegalArgumentException::class.java) { repo.saveAndroidBarcodeLabel(shop, context, current, uri) }
            repo.setPermissionCheck(null)
            assertEquals("untouched", output.readText())
            val foreign = repo.createTenant("Other shop").id
            assertThrows(IllegalArgumentException::class.java) { repo.authorizeAndroidBarcodeLabel(foreign, current) }
            assertTrue(repo.sales(shop).isEmpty()); assertTrue(repo.cashEntries(shop).isEmpty())
        } } finally { directory.deleteRecursively() }
    }
}
