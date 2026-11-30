package pos.android.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pos.data.ImageUpload
import pos.ui.components.*

@Composable
internal fun AndroidPhotoPreview(upload: ImageUpload?, description: String, height: Int = 180) {
    val bytes = remember(upload) { upload?.bytes }
    val bitmap = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
    bitmap?.let { Image(it.asImageBitmap(), description, Modifier.fillMaxWidth().height(height.dp), contentScale = ContentScale.Fit) }
}

private data class AdjustedPhoto(val stamp: List<Any>, val upload: ImageUpload)

/** Edges are percentages of the rotated image, matching the established desktop editor. */
@Composable
internal fun AndroidPhotoAdjustDialog(source: ImageUpload, dismiss: () -> Unit, adjusted: (ImageUpload) -> Unit) {
    var turns by remember(source) { mutableIntStateOf(0) }
    var left by remember(source) { mutableStateOf("0") }
    var top by remember(source) { mutableStateOf("0") }
    var right by remember(source) { mutableStateOf("0") }
    var bottom by remember(source) { mutableStateOf("0") }
    fun resetCrop() { left = "0"; top = "0"; right = "0"; bottom = "0" }
    val requestedTurns = turns
    val requestedEdges = listOf(left, top, right, bottom)
    val stamp = listOf(source, requestedTurns) + requestedEdges
    val preview by produceState<Result<AdjustedPhoto>?>(null, stamp) {
        value = null; delay(120)
        value = withContext(Dispatchers.Default) {
            runCatching {
                AdjustedPhoto(stamp, source.adjust(requestedTurns, parseAndroidPhotoCrop(requestedEdges)))
            }
        }
    }
    val ready = preview?.getOrNull()?.takeIf { it.stamp == stamp }?.upload
    AlertDialog(onDismissRequest = dismiss, title = { Text("Adjust image") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AndroidPhotoPreview(ready ?: source, "Crop and rotation preview")
            if (preview == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ turns = (turns + 3) % 4; resetCrop() }, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) { Text("Rotate left") }
                OutlinedButton({ turns = (turns + 1) % 4; resetCrop() }, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) { Text("Rotate right") }
            }
            Text("Enter how much to remove from each edge. Rotating resets these crop amounts.", style = MaterialTheme.typography.bodySmall)
            @Composable fun edge(value: String, change: (String) -> Unit, label: String, modifier: Modifier) {
                OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                edge(left, { left = it }, "Left (%)", Modifier.weight(1f))
                edge(right, { right = it }, "Right (%)", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                edge(top, { top = it }, "Top (%)", Modifier.weight(1f))
                edge(bottom, { bottom = it }, "Bottom (%)", Modifier.weight(1f))
            }
            TextButton({ turns = 0; resetCrop() }) { Text("Reset adjustments") }
            preview?.exceptionOrNull()?.let { InlineNotice("Check crop amounts", it.message.orEmpty(), NoticeTone.Danger) }
            Text("Use the adjusted image to return to the photo review. Nothing is saved until you confirm that change.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {
        Button({
            val currentStamp = listOf(source, turns, left, top, right, bottom)
            val current = preview?.getOrNull()?.takeIf { it.stamp == currentStamp }?.upload
            current?.takeIf { it.assetId != source.assetId }?.let(adjusted)
        }, enabled = ready != null && ready.assetId != source.assetId, modifier = Modifier.heightIn(min = 48.dp)) { Text("Use adjusted image") }
    }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}
