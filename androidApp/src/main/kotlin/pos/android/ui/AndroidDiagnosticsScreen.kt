package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pos.android.diagnostics.*
import pos.data.PosRepository
import pos.ui.components.*

@Composable
fun AndroidDiagnosticsScreen(repo:PosRepository,tenantId:String) = key(repo,tenantId) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var revision by remember {mutableIntStateOf(0)}
    var reviewing by remember {mutableStateOf<AndroidLocalDiagnosticReport?>(null)}
    var pending by remember {mutableStateOf<AndroidLocalDiagnosticReport?>(null)}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    var failure by remember {mutableStateOf(false)}
    val loaded=operationsLoad(repo,tenantId,revision) {repo.androidLocalDiagnostics(tenantId,context)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {uri ->
        val report=pending;pending=null
        if(uri==null) {busy=false;failure=false;message="No diagnostic document saved."}
        else if(report!=null)scope.launch {
            try {withContext(Dispatchers.IO) {repo.writeAndroidLocalDiagnostics(tenantId,context,uri,report)};failure=false;message="Reviewed diagnostic report saved to the chosen document."}
            catch(_:Exception) {failure=true;message="Report could not be saved. Your authority or document access may have changed. Review and choose a document again."}
            finally {busy=false}
        }
    }
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {SectionHeader("Local app checks","Technical checks only · Nothing is sent")}
        item {Text("Measures this device's SQLite quick check and a private-storage write/read/cleanup probe. It does not establish printer readiness, online sharing completion or backup health.")}
        item {OperationsLoadState(loaded,"local checks",{revision++})}
        message?.let {item {InlineNotice(if(failure)"Report not saved" else "Diagnostic report",it,if(failure)NoticeTone.Danger else NoticeTone.Neutral)}}
        loaded?.getOrNull()?.let {report ->
            item {OperationsCard {report.fields().forEach {(name,value) ->LabelValueRow(name.replace('_',' '),value)}}}
            item {OutlinedButton({reviewing=report},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy) {Text("Review report for export")}}
        }
        item {TextButton({revision++},enabled=!busy,modifier=Modifier.heightIn(min=48.dp)) {Text("Run checks again")}}
    }
    reviewing?.let {report ->OperationsDialog("Review technical report",{reviewing=null},"Choose document and save",action={
        // The picker exports the exact reviewed snapshot; it does not rerun checks silently.
        pending=report;busy=true;reviewing=null
        try {launcher.launch("retail-pos-local-checks.txt")} catch(_:Exception) {pending=null;busy=false;failure=true;message="Document picker unavailable. No report was saved."}
    }) {
        Text("This exact report contains technical status, Android version and storage capacity. It contains no names, money, shop identifiers, paths or credentials. Choose a document to save; nothing is sent.")
        report.fields().forEach {(name,value) ->LabelValueRow(name.replace('_',' '),value)}
    }}
}
