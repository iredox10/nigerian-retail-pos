package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import pos.data.ImageUpload
import pos.ui.components.*
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Shared main/gallery review: importing and adjusting do not write a saved image. */
@Composable
internal fun AndroidPhotoForm(title: String, original: ImageUpload?, dismiss: () -> Unit, authorize: () -> Unit,
                              save: suspend (ImageUpload?, String, String) -> Unit, saved: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ImageUpload?>(null) }
    var adjusting by remember { mutableStateOf<ImageUpload?>(null) }
    var reason by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val operation = remember(pending?.assetId, reason, removing) { UUID.randomUUID().toString() }
    val validReason = reason.trim().let { it.length in 3..250 && it.none(Char::isISOControl) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) busy = false
        else scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    authorize()
                    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "This image cannot be read." }.use { input ->
                        val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(count > 0 && output.size() + count <= 8_388_608) { "Choose a PNG or JPEG up to 8 MB." }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    ImageUpload.fromBytes(bytes)
                }
                error = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "The image could not be read." }
            finally { busy = false }
        }
    }
    adjusting?.let { source ->
        AndroidPhotoAdjustDialog(source, { adjusting = null }, { pending = it; adjusting = null; error = null })
    }
    if (adjusting == null) AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(if (removing) "Remove this saved image?" else title) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AndroidPhotoPreview(if (removing) original else pending ?: original, if (removing) "Saved photo to remove" else "Selected image preview")
            if (removing) Text("Earlier images remain in history. Removing this image does not change stock, prices or completed receipts.")
            else {
                Text("Choose a PNG or JPEG up to 8 MB. Review the image and enter why it is changing before saving.")
                OutlinedButton({
                    busy = true; error = null
                    try { authorize(); choose.launch(arrayOf("image/png", "image/jpeg")) }
                    catch (e: Exception) { busy = false; error = e.message ?: "The image picker could not be opened." }
                }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (pending == null) "Choose image" else "Choose another image") }
                (pending ?: original)?.let { selected ->
                    OutlinedButton({ adjusting = selected }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Crop or rotate") }
                }
                if (original != null) TextButton({ removing = true; error = null }, enabled = !busy) { Text("Remove saved image") }
            }
            PosTextField(reason, { reason = it; error = null }, "Why is this image changing?", enabled = !busy, hint = "Use 3–250 printable characters")
            error?.let { InlineNotice("Image needs checking", it, NoticeTone.Danger) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = {
        Button({
            busy = true; error = null
            val deleting = removing; val upload = if (deleting) null else pending
            val why = reason.trim(); val requestId = operation
            scope.launch {
                var completed = false
                try { withContext(Dispatchers.IO) { authorize(); save(upload, why, requestId) }; completed = true }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "The image change could not be saved. Review it and retry." }
                finally { busy = false }
                if (completed) saved(deleting)
            }
        }, enabled = !busy && validReason && if (removing) original != null else pending != null && pending?.assetId != original?.assetId,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(if (busy) "Saving…" else if (removing) "Save image removal" else "Save image") }
    }, dismissButton = { TextButton({ if (removing) removing = false else dismiss() }, enabled = !busy) { Text(if (removing) "Cancel removal" else "Cancel") } })
}
