package pos.android.ui

import pos.data.ImageCrop

/** Left, top, right, bottom percentages; blank inputs keep that edge. */
internal fun parseAndroidPhotoCrop(edges: List<String>): ImageCrop {
    require(edges.size == 4) { "Review all four crop edges." }
    val values = edges.map { text -> requireNotNull(text.ifBlank { "0" }.toIntOrNull()) { "Enter whole percentages from 0 to 99." } }
    require(values.all { it in 0..99 } && values[0] + values[2] < 100 && values[1] + values[3] < 100) { "Leave at least 1% of the photo in each direction." }
    return ImageCrop(values[0], values[1], values[2], values[3])
}
