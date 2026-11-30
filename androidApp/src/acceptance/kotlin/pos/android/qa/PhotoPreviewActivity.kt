package pos.android.qa

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.AndroidProductImageEditor
import pos.android.ui.AndroidProductPicture
import pos.data.*
import pos.ui.theme.PosTheme
import java.io.ByteArrayOutputStream

/** Compiled and exported only in Retail POS QA, in its own process with an in-memory shop. */
class PhotoPreviewActivity : ComponentActivity() {
    private var repository: PosRepository? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        val repo = PosRepository(":memory:"); repository = repo
        val tenant = repo.createTenant("QA photo sample only").id
        val item = repo.addProduct(tenant, "QA sample product", "piece", 500, 5.0)
        fun image(color: Int): ImageUpload {
            val bitmap = Bitmap.createBitmap(160, 80, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(color)
                for (x in 0..25) for (y in 0..25) bitmap.setPixel(x, y, Color.WHITE)
                return ImageUpload.fromBytes(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
            } finally { bitmap.recycle() }
        }
        repo.saveImage(tenant, "product", item.id, image(Color.rgb(8, 127, 115)), 0, "QA initial main image", "qa-main")
        repo.saveGalleryPhoto(tenant, item.id, null, image(Color.BLUE), 0, "QA initial additional image", "qa-extra-one")
        Thread.sleep(5)
        repo.saveGalleryPhoto(tenant, item.id, null, image(Color.rgb(154, 52, 18)), 0, "QA second additional image", "qa-extra-two")
        setContent {
            PosTheme {
                var revision by remember { mutableIntStateOf(0) }
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("QA sample photos · Not a real shop", style = MaterialTheme.typography.titleLarge)
                    Text("These generated test images and changes exist only in memory. Normal shop records and connected devices are not opened.")
                    AndroidProductPicture(repo, tenant, item.id, revision)
                    AndroidProductImageEditor(repo, tenant, item.id) { revision++ }
                    TextButton({ finish() }) { Text("Close photo sample") }
                }
            }
        }
    }
    override fun onDestroy() {
        repository?.close(); repository = null
        super.onDestroy()
    }
}
