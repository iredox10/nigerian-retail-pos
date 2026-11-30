package pos.android

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import pos.android.ui.parseAndroidPhotoCrop
import pos.data.ImageCrop

class PhotoCropInputTest {
    @Test fun emptyEdgesKeepTheImageAndPercentagesPreserveTheirEdgeOrder() {
        assertEquals(ImageCrop(), parseAndroidPhotoCrop(listOf("", " ", "0", "0")))
        assertEquals(ImageCrop(left=25, top=10, right=5, bottom=20), parseAndroidPhotoCrop(listOf("25", "10", "5", "20")))
    }
    @Test fun invalidOrTotalRemovalIsRejectedWithoutClamping() {
        for (edges in listOf(listOf("100", "0", "0", "0"), listOf("50", "0", "50", "0"), listOf("0", "99", "0", "1"), listOf("-1", "0", "0", "0"), listOf("1.5", "0", "0", "0"), listOf("NaN", "0", "0", "0"), listOf("999999999999", "0", "0", "0"), listOf("1"))) {
            assertFailsWith<IllegalArgumentException> { parseAndroidPhotoCrop(edges) }
        }
    }
}
