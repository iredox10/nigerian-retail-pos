package pos.android.documents

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import androidx.core.content.FileProvider
import pos.data.*
import pos.domain.*
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId

/** An immutable saved sale, not a draft or a payment confirmation. */
data class AndroidReceiptSource(val sale:Sale,val details:ShopDetails?,val logo:ByteArray?,val artwork:ByteArray?,val designPreview:Boolean=false)
fun loadAndroidReceipt(repo:PosRepository,tenantId:String,saleId:String):AndroidReceiptSource {
    return repo.featureRead(tenantId,StaffPermission.VIEW_SALES) {
    val sale=requireNotNull(repo.sales(tenantId).singleOrNull {it.id==saleId}) {"Saved receipt is unavailable in this shop."}
    val details=repo.receiptProfile(tenantId,saleId)?.details
    AndroidReceiptSource(sale,details,repo.receiptImageBytes(tenantId,saleId),details?.appearance?.artworkAssetId?.let {repo.imageBytes(tenantId,it)})
    }
}
fun androidReceiptText(source:AndroidReceiptSource):String=buildString {
    val sale=source.sale
    if(source.designPreview)appendLine("DESIGN PREVIEW · Sample items · Not a sale")
    appendLine(source.details?.displayName ?: "Saved sale")
    source.details?.let {it.phone?.let(::appendLine);it.address?.let(::appendLine);it.appearance.tagline?.let(::appendLine)}
    appendLine("Receipt ${sale.id}");appendLine(Instant.parse(sale.createdAt).atZone(ZoneId.of("Africa/Lagos")).toString())
    source.sale.lines.forEach {line ->appendLine("${line.product.name}\n${quantityLabel(line.quantity.toLong(),line.quantityPrecision)} ${line.sellingUnit} × ${money(line.netUnitPriceMinor)}   ${money(line.totalMinor)}")}
    appendLine("Original sale total ${money(sale.totalMinor)}")
    appendLine("Cash applied at sale ${money(sale.cashMinor)}")
    sale.cashGivenMinor?.let {appendLine("Cash given ${money(it)}");appendLine("Change at sale ${money(requireNotNull(sale.changeMinor))}")}
    sale.orderPayment?.let {appendLine("Order deposit applied ${money(it.depositMinor)}")}
    sale.exchange?.let {appendLine("Exchange return value applied ${money(it.amountMinor)}")}
    sale.externalPayments.forEach {appendLine("${it.label}: ${money(it.amountMinor)}\nReference: ${it.reference}\nReceiving account/terminal: ${it.receivingAccount}")}
    if(sale.externalPayments.isNotEmpty())appendLine("This app has not confirmed that the money arrived.")
    if(sale.creditMinor>0){appendLine("Customer owed at sale ${money(sale.creditMinor)}");appendLine("This is not the customer’s current debt.");sale.dueDate?.let {appendLine("Agreed due date $it · WAT")}}
    sale.note?.let {appendLine("Note: $it")}
    source.details?.let {it.appearance.policy?.let(::appendLine);it.footer?.let(::appendLine)}
    if(source.details==null)appendLine("Historical receipt identity was not captured.")
    appendLine(if(source.designPreview)"DESIGN PREVIEW · Not a recorded sale" else "Saved sale record. Copies do not create another payment or sale.")
}

/** Real pagination, wrapping and immutable captured branding using native Android PDF. */
fun writeAndroidReceiptPdf(context:Context,source:AndroidReceiptSource):File = renderAndroidReceiptPdf(context,source)

private fun renderAndroidReceiptPdf(context:Context,source:AndroidReceiptSource,thermalHeight:Int?=null):File {
    require(source.details?.appearance?.artworkAssetId==null || source.artwork!=null) {"The saved receipt artwork is unavailable. Restore its image before exporting."}
    val directory=File(context.cacheDir,"receipts").apply {mkdirs()}
    val destination=File(directory,"receipt-${java.util.UUID.randomUUID()}.pdf")
    val paper=source.details?.receiptPaper ?: "A4"
    val width=when(paper){"58mm"->164;"80mm"->227;else->595}
    val height=if(width<300)thermalHeight ?: 567 else 842;val margin=if(width<300) {if(source.details?.appearance?.frame in listOf("line","double"))13f else 9f} else 36f;val bodySize=if(width<300) {if(source.details?.appearance?.style=="compact")8f else 8.5f} else {if(source.details?.appearance?.style=="compact")9.5f else 10.5f}
    val pdf=PdfDocument();var page:PdfDocument.Page?=null;var pageNumber=0;var y=0f
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(24,34,48);textSize=bodySize;typeface=androidDocumentFont(context)}
    val accent=if(width<300)Color.BLACK else Color.parseColor(source.details?.appearance?.accentHex ?: "#087F73")
    val usable=width-2*margin
    val centered=source.details?.appearance?.headerAlignment=="center"
    fun start(){require(pageNumber<500) {"Receipt exceeds the supported PDF page count."};pageNumber++;page=pdf.startPage(PdfDocument.PageInfo.Builder(width,height,pageNumber).create());y=margin+bodySize
        if(source.designPreview){val mark=Paint(paint).apply {textSize=7f;color=Color.DKGRAY;typeface=Typeface.DEFAULT_BOLD};page!!.canvas.drawText("DESIGN PREVIEW · Not a sale",margin,y,mark);y+=bodySize*2}
        if(pageNumber==1 && source.details?.appearance?.style=="modern"){val band=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=accent};page!!.canvas.drawRect(margin,margin,width-margin,margin+4,band)}
        if(pageNumber>1){val heading=Paint(paint).apply {textSize=bodySize;color=Color.GRAY};page!!.canvas.drawText("Receipt ${source.sale.id.take(12)} · continued",margin,y,heading);y+=bodySize*2}
    }
    fun finish(){page?.let {val canvas=it.canvas;
        if(source.details?.appearance?.frame in listOf("line","double")){val border=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=.7f;color=accent};canvas.drawRect(margin/2,margin/2,width-margin/2,height-margin/2,border);if(source.details?.appearance?.frame=="double")canvas.drawRect(margin/2+3f,margin/2+3f,width-margin/2-3f,height-margin/2-3f,border)}
        val footer=Paint(paint).apply {textSize=8f;color=Color.GRAY};canvas.drawText(if(source.designPreview)"DESIGN PREVIEW · Page $pageNumber" else "Receipt ${source.sale.id.take(12)} · Page $pageNumber",margin,height-margin,footer);pdf.finishPage(it)};page=null}
    fun ensure(lines:Int=1){if(page==null)start();if(y+lines*paint.textSize*1.5f>height-margin-20){finish();start()}}
    fun wrapped(value:String,bold:Boolean=false,size:Float=bodySize,color:Int=if(width<300)Color.BLACK else Color.rgb(24,34,48),center:Boolean=false) {
        paint.textSize=size;paint.color=color;paint.typeface=androidDocumentFont(context,bold)
        for(paragraph in value.split('\n')){
            if(paragraph.isEmpty()){ensure();y+=size*.7f;continue}
            var remaining=paragraph
            while(remaining.isNotEmpty()){
                val fit=paint.breakText(remaining,true,usable,null).coerceAtLeast(1)
                val end=if(fit<remaining.length) remaining.lastIndexOf(' ',fit).takeIf {it>0} ?: fit else fit
                ensure();val line=remaining.substring(0,end);val x=if(center)margin+(usable-paint.measureText(line))/2 else margin;page!!.canvas.drawText(line,x,y,paint);y+=size*1.5f;remaining=remaining.substring(end).trimStart()
            }
        }
    }
    fun pair(label:String,amount:Long,strong:Boolean=false){
        val modern=strong && source.details?.appearance?.style=="modern"
        paint.textSize=if(strong && source.details?.appearance?.style=="modern") {if(width<300)14f else 26f} else if(strong)bodySize+3 else bodySize
        paint.typeface=androidDocumentFont(context,strong)
        val value=money(amount)
        // Exact Long-range money always fits the printable width; no truncation or negative x.
        while(paint.measureText(value)>usable-12 && paint.textSize>5f)paint.textSize-=.5f
        val amountSize=paint.textSize
        val separate=width<300 || paint.measureText(label)+paint.measureText(value)+20>usable
        ensure(if(separate)4 else 2)
        if(modern){val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=accent;alpha=16};page!!.canvas.drawRoundRect(margin-4,y-amountSize-4,width-margin+4,y+amountSize*(if(separate)2.5f else 1f),6f,6f,fill)}
        paint.color=if(strong)accent else if(width<300)Color.BLACK else Color.rgb(24,34,48)
        if(separate){wrapped(label,strong,bodySize,paint.color);paint.textSize=amountSize;paint.typeface=androidDocumentFont(context,strong);paint.color=if(strong)accent else if(width<300)Color.BLACK else Color.rgb(24,34,48)}
        else page!!.canvas.drawText(label,margin,y,paint)
        page!!.canvas.drawText(value,width-margin-paint.measureText(value),y,paint)
        y+=amountSize*1.8f
    }
    fun image(bytes:ByteArray?,maxHeight:Float,center:Boolean=false,maxWidth:Float=usable){if(bytes==null)return;val bitmap=requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size)) {"Saved receipt image is corrupt. Restore it before exporting."};val scale=minOf(maxWidth/bitmap.width,maxHeight/bitmap.height,1f);val w=bitmap.width*scale;val h=bitmap.height*scale;paint.textSize=bodySize;ensure(kotlin.math.ceil(h/(bodySize*1.5f)).toInt()+1);page!!.canvas.drawBitmap(bitmap,null,RectF(if(center)(width-w)/2 else margin,y,if(center)(width+w)/2 else margin+w,y+h),null);y+=h+bodySize;bitmap.recycle()}
    try {
        start()
        if(source.details?.appearance?.showLogo!=false)image(source.logo,if(width<300)44f else 72f,centered,if(width<300)100f else 144f)
        wrapped(source.details?.displayName ?: "Saved sale",true,if(source.details?.appearance?.style=="modern") {if(width<300)15f else 26f} else {if(width<300)12f else 16f},accent,centered)
        source.details?.let {it.appearance.tagline?.let {v->wrapped(v,center=centered)};it.phone?.let {v->wrapped(v,center=centered)};it.address?.let {v->wrapped(v,center=centered)}}
        wrapped("Receipt ${source.sale.id}");wrapped(Instant.parse(source.sale.createdAt).atZone(ZoneId.of("Africa/Lagos")).toString())
        val sale=source.sale
        sale.lines.forEach {line->wrapped(line.product.name,true);wrapped("${quantityLabel(line.quantity.toLong(),line.quantityPrecision)} ${line.sellingUnit} × ${money(line.netUnitPriceMinor)}");pair("Line total",line.totalMinor);if(line.discountPerUnitMinor>0 || line.basketDiscountMinor>0)wrapped("Discount included",size=bodySize-1)}
        pair("Original sale total",sale.totalMinor,true);pair("Cash applied at sale",sale.cashMinor)
        sale.cashGivenMinor?.let {pair("Cash given",it);pair("Change at sale",requireNotNull(sale.changeMinor))}
        sale.orderPayment?.let {pair("Order deposit applied",it.depositMinor)};sale.exchange?.let {pair("Exchange return value applied",it.amountMinor)}
        sale.externalPayments.forEach {pair(it.label,it.amountMinor);wrapped("Reference: ${it.reference}");wrapped("Account/terminal: ${it.receivingAccount}")}
        if(sale.externalPayments.isNotEmpty())wrapped("This app has not confirmed that the money arrived.",true)
        if(sale.creditMinor>0){pair("Customer owed at sale",sale.creditMinor,true);wrapped("This is not the customer’s current debt.");sale.dueDate?.let {wrapped("Agreed due date $it · WAT")}}
        sale.note?.let {wrapped("Note: $it")}
        source.details?.let {it.appearance.policy?.let {v->wrapped(v)};it.footer?.let {v->wrapped(v)}}
        if(source.details==null)wrapped("Historical receipt identity was not captured.")
        wrapped(if(source.designPreview)"DESIGN PREVIEW · Not a recorded sale" else "Saved sale record. Copies do not create another payment or sale.");image(source.artwork,if(width<300)44f else 80f,true)
        val usedHeight=y;finish()
        if(width<300 && source.details?.appearance?.style=="modern" && pageNumber==1 && thermalHeight==null) {
            destination.delete();return renderAndroidReceiptPdf(context,source,maxOf(227,kotlin.math.ceil(usedHeight+margin+20f).toInt()))
        }
        FileOutputStream(destination).use {pdf.writeTo(it);it.fd.sync()}
        return destination
    } catch(t:Throwable){destination.delete();throw t} finally {page?.let {runCatching {pdf.finishPage(it)}};pdf.close()}
}
fun shareAndroidReceipt(context:Context,file:File,mime:String="application/pdf") {
    val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {type=mime;putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)},"Share saved receipt"))
}
internal fun androidReceiptPrintAttributes(file:File,paper:String):PrintAttributes {
    require(paper in setOf("A4","58mm","80mm")) {"Choose the saved receipt paper size."}
    val media=if(paper=="A4")PrintAttributes.MediaSize.ISO_A4 else {
        val height=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer -> renderer.openPage(0).use { it.height } }
        }
        PrintAttributes.MediaSize("retail-pos-$paper","Receipt $paper",
            kotlin.math.round((if(paper=="58mm")58.0 else 80.0)/25.4*1000).toInt(),
            kotlin.math.ceil(height/72.0*1000).toInt())
    }
    return PrintAttributes.Builder().setMediaSize(media).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
}

fun printAndroidReceipt(context:Context,file:File,paper:String="A4") {
    val manager=context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val attributes=androidReceiptPrintAttributes(file,paper)
    try {manager.print("Saved receipt",object:PrintDocumentAdapter(){
        override fun onFinish(){file.delete();super.onFinish()}
        override fun onLayout(oldAttributes:PrintAttributes?,newAttributes:PrintAttributes?,cancellationSignal:CancellationSignal?,callback:LayoutResultCallback,extras:android.os.Bundle?){
            if(cancellationSignal?.isCanceled==true)callback.onLayoutCancelled() else callback.onLayoutFinished(PrintDocumentInfo.Builder(file.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(),true)
        }
        override fun onWrite(pages:Array<out PageRange>?,destination:ParcelFileDescriptor,cancellationSignal:CancellationSignal?,callback:WriteResultCallback){
            try {if(cancellationSignal?.isCanceled==true){callback.onWriteCancelled();return};file.inputStream().use {input->FileOutputStream(destination.fileDescriptor).use {output->
                    val buffer=ByteArray(8192)
                    while(true) {
                        if(cancellationSignal?.isCanceled==true){callback.onWriteCancelled();return}
                        val count=input.read(buffer);if(count<0)break;output.write(buffer,0,count)
                    }
                    output.flush()
                }};if(cancellationSignal?.isCanceled==true){callback.onWriteCancelled();return};callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))}catch(_:Exception){callback.onWriteFailed("Saved receipt could not be sent to the print service. The sale stays saved.")}
        }
    },attributes)} catch(failure:Throwable){file.delete();throw failure}
}
