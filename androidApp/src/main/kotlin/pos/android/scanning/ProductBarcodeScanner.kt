package pos.android.scanning

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.*

/** Product codes remain text, including leading zeros. No URL, pairing or payment action is executed. */
internal fun decodeProductBarcode(width:Int,height:Int,pixels:IntArray):String {
    require(width in 1..2048 && height in 1..2048 && pixels.size==width*height) {"The barcode photo is too large or invalid. Try a smaller, clearer photo."}
    val formats=listOf(BarcodeFormat.EAN_13,BarcodeFormat.EAN_8,BarcodeFormat.UPC_A,BarcodeFormat.UPC_E,BarcodeFormat.CODE_128,BarcodeFormat.CODE_39,BarcodeFormat.ITF,BarcodeFormat.QR_CODE)
    val hints=mapOf(DecodeHintType.POSSIBLE_FORMATS to formats,DecodeHintType.TRY_HARDER to true)
    var current=pixels
    var w=width;var h=height
    repeat(4) {
        val source=RGBLuminanceSource(w,h,current)
        for(image in listOf(source,source.invert())) {
            val decoded=try {MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(image)),hints).text} catch(_:ReaderException) {null}
            if(decoded!=null) return decoded.also {code ->require(code.isNotBlank() && code.length<=128 && code.none {it.isISOControl()}) {"This barcode is not a supported product code. Type the item's code instead."}}
        }
        val rotated=IntArray(current.size)
        for(y in 0 until h)for(x in 0 until w)rotated[x*h+(h-1-y)]=current[y*w+x]
        current=rotated;val oldWidth=w;w=h;h=oldWidth
    }
    throw IllegalArgumentException("Could not read a product barcode. Try a closer, clearer photo with the whole code visible, or type its code.")
}

/** Same external-camera contract as pairing; Retail POS requests no camera permission or stored photo. */
@Composable
internal fun rememberProductBarcodeScanner(decoded:(String)->Unit,notice:(String)->Unit,error:(String)->Unit):Pair<Boolean,()->Unit> {
    val scope=rememberCoroutineScope()
    val onDecoded by rememberUpdatedState(decoded)
    val onNotice by rememberUpdatedState(notice)
    val onError by rememberUpdatedState(error)
    var busy by remember {mutableStateOf(false)}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) {bitmap ->
        if(bitmap==null) {busy=false;onNotice("No barcode photo returned. The scan was cancelled or camera access was unavailable. This sale is unchanged.")}
        else scope.launch {
            try {
                val code=withContext(Dispatchers.Default) {
                    require(bitmap.width in 1..2048 && bitmap.height in 1..2048) {"The camera photo is too large. Type the barcode instead."}
                    val pixels=IntArray(bitmap.width*bitmap.height)
                    bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                    decodeProductBarcode(bitmap.width,bitmap.height,pixels)
                }
                onDecoded(code)
            } catch(cancelled:CancellationException) {throw cancelled}
            catch(failure:Exception) {onError(failure.message ?: "The barcode could not be read. Type its code instead.")}
            finally {bitmap.recycle();busy=false}
        }
    }
    return busy to {
        if(!busy) {
            busy=true
            try {camera.launch(null)}
            catch(_:SecurityException) {busy=false;onError("Camera access was denied by the camera app. Type the barcode or search for the item.")}
            catch(_:Exception) {busy=false;onError("No camera app is available. Type the barcode or search for the item.")}
        }
    }
}
