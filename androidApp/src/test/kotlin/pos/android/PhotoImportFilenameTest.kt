package pos.android

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import pos.android.documents.androidPhotoImportFilename

class PhotoImportFilenameTest {
    @Test fun keepsCompleteSkuBarcodeAndUnicodeFilenamesWithoutRewritingCodes() {
        for (name in listOf("001234567890.jpg", "SOAP-200.PNG", "Àga-01.jpeg")) assertEquals(name, androidPhotoImportFilename(name))
    }
    @Test fun rejectsPathsControlsAndUnboundedNames() {
        for (name in listOf("", ".", "..", "../SOAP.png", "/SOAP.jpg", "C:\\soap.jpg", "SOAP\n.jpg", "\u0000bad.png", "x".repeat(181)+".png")) {
            assertFailsWith<IllegalArgumentException> { androidPhotoImportFilename(name) }
        }
    }
    @Test fun rejectsMissingOrUnsupportedExtensionsInsteadOfSilentlyDroppingChosenFiles() {
        for (name in listOf("SOAP", "SOAP.gif", "SOAP.svg", "SOAP.png.exe")) assertFailsWith<IllegalArgumentException> { androidPhotoImportFilename(name) }
    }
}
