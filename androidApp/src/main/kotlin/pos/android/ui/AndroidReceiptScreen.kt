package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.android.documents.*
import pos.output.BusinessDocumentKind
import pos.data.PosRepository
import pos.data.featureRead
import pos.domain.StaffPermission
import kotlinx.coroutines.CancellationException
import pos.ui.components.*
import java.io.File

@Composable
fun AndroidReceiptScreen(repo:PosRepository,tenantId:String,saleId:String,onBack:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    val loaded=remember(repo,tenantId,saleId){runCatching {loadAndroidReceipt(repo,tenantId,saleId)}}
    var busy by remember {mutableStateOf(false)};var notice by remember {mutableStateOf<String?>(null)}
    fun prepare(action:(File)->Unit){busy=true;notice=null;scope.launch {try {val file=withContext(Dispatchers.IO){writeAndroidReceiptPdf(context,loadAndroidReceipt(repo,tenantId,saleId))};repo.featureRead(tenantId,StaffPermission.VIEW_SALES) { Unit };action(file)}catch(e:CancellationException){throw e}catch(e:Exception){notice=e.message ?: "Receipt unavailable. The sale stays saved."}finally {busy=false}}}
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){SectionHeader("Saved receipt","Sale saved on this device",Modifier.weight(1f));TextButton(onBack){Text("Back")}}
        loaded.exceptionOrNull()?.let {InlineNotice("Receipt unavailable",it.message.orEmpty(),NoticeTone.Danger)}
        notice?.let {InlineNotice("Receipt action",it,NoticeTone.Warning)}
        loaded.getOrNull()?.let {source->
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button({prepare {printAndroidReceipt(context,it,source.details?.receiptPaper ?: "A4")}},enabled=!busy){Text(if(busy)"Preparing…" else "Print receipt")}
                OutlinedButton({prepare {shareAndroidReceipt(context,it)}},enabled=!busy){Text("Share PDF")}
            }
            AndroidSaleDocumentActions(repo,tenantId,saleId)
            Text("Printing and sharing use your Android system apps. Opening them does not confirm paper delivery.",style=MaterialTheme.typography.bodySmall)
            Surface(shape=MaterialTheme.shapes.medium,modifier=Modifier.weight(1f)){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)){Text(androidReceiptText(source))}}
        }
    }
}

@Composable
private fun AndroidSaleDocumentActions(repo: PosRepository, tenantId: String, saleId: String) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({open=true},Modifier.fillMaxWidth()) { Text("Invoice, delivery note & credit notes") }
    if (!open) return
    val returns = operationsLoad(repo,tenantId,saleId) { repo.saleReturns(tenantId,saleId) }
    AlertDialog(onDismissRequest={open=false},title={Text("Saved sale documents")},confirmButton={TextButton({open=false}) { Text("Close") }},text={
    Column(Modifier.heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
    AndroidDocumentSave(repo,tenantId,"Export sales invoice") { repo.prepareAndroidSaleDocument(tenantId,saleId,BusinessDocumentKind.SALES_INVOICE) }
    AndroidDocumentSave(repo,tenantId,"Export delivery note") { repo.prepareAndroidSaleDocument(tenantId,saleId,BusinessDocumentKind.DELIVERY_NOTE) }
    returns?.getOrNull().orEmpty().forEach { returned ->
        AndroidDocumentSave(repo,tenantId,"Export credit note · ${returned.id.takeLast(8)}") { repo.prepareAndroidSaleDocument(tenantId,saleId,BusinessDocumentKind.CREDIT_NOTE,returned.id) }
    }
    }
    })
}
