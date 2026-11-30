package pos.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pos.android.documents.*
import pos.data.PosRepository
import pos.ui.components.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Business activity only. Owner-only staff access history keeps its separate security destination. */
@Composable
fun AndroidActivityHistoryScreen(repo:PosRepository,tenantId:String)=key(tenantId) {
    var revision by remember {mutableIntStateOf(0)}
    var query by remember {mutableStateOf("")}
    var from by remember {mutableStateOf("")}
    var through by remember {mutableStateOf("")}
    var kind by remember {mutableStateOf<String?>(null)}
    var kindMenu by remember {mutableStateOf(false)}
    var preview by remember {mutableStateOf<AndroidActivityCsv?>(null)}
    var pending by remember {mutableStateOf<AndroidActivityCsv?>(null)}
    var confirmed by remember {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var notice by remember {mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val resolver=LocalContext.current.contentResolver
    val loaded=operationsLoad(repo,tenantId,revision) {repo.auditEvents(tenantId)}
    val filter=AndroidActivityFilter(query,kind,from,through)
    val selected=remember(loaded,filter) {runCatching {filter.select(loaded?.getOrNull().orEmpty())}}
    fun edited() {preview=null;confirmed=false;error=null;notice=null}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {uri ->
        val reviewed=pending;pending=null
        if(uri==null) {busy=false;notice="Activity export cancelled. No records changed."}
        else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.saveAndroidActivityCsv(tenantId,requireNotNull(reviewed) {"Generate and review activity again."}) {
                        requireNotNull(resolver.openOutputStream(uri,"wt")) {"The selected destination cannot be written."}
                    }
                }
                preview=null;notice="Reviewed activity CSV saved to the selected document."
            } catch(failure:Exception) {error=failure.message ?: "CSV could not be saved. The selected document may be incomplete."}
            finally {busy=false}
        }
    }
    preview?.let {review ->
        AlertDialog(onDismissRequest={if(!busy)preview=null},title={Text("Review activity CSV")},text={
            Column(Modifier.heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text("${review.events.size} saved events · Generated ${review.generatedAt}")
                Text("This exact snapshot includes the selected search, action and WAT dates. CSV times remain UTC; recorded names and roles remain unchanged. First ${minOf(20,review.events.size)} rows shown; all selected rows will be saved.")
                Box(Modifier.fillMaxWidth().heightIn(max=280.dp).horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())) {
                    SelectionContainer {Text(review.previewCsv,style=MaterialTheme.typography.bodySmall.copy(fontFamily=FontFamily.Monospace),softWrap=false)}
                }
                OperationsCheck(confirmed,{if(!busy)confirmed=it},"I reviewed this activity snapshot")
                error?.let {InlineNotice("Export unavailable",it,NoticeTone.Danger)}
                notice?.let {InlineNotice(it,tone=NoticeTone.Info)}
            }
        },confirmButton={TextButton({
            if(!busy && confirmed) {
                busy=true;error=null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {repo.authorizeAndroidActivityCsv(tenantId,review)}
                        pending=review;save.launch("retail-pos-activity-${review.generatedAt.take(10)}.csv")
                    } catch(failure:Exception) {pending=null;busy=false;error=failure.message ?: "Document picker unavailable. Try again."}
                }
            }
        },enabled=confirmed && !busy) {Text(if(busy) "Working…" else "Choose document & save CSV")}},dismissButton={TextButton({preview=null},enabled=!busy) {Text("Cancel")}})
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {SectionHeader("Activity history","Saved on this device · This shop only · WAT")}
        item {Text("Names and roles show who was recorded when the action was saved. Earlier records may have no actor recorded. Corrections add history; they do not rewrite earlier activity.")}
        item {PosTextField(query,{query=it;edited()},"Find activity",hint="Person, action or source ID",enabled=!busy)}
        item {
            PosTextField(from,{from=it;edited()},"From date (optional)",hint="YYYY-MM-DD · WAT",enabled=!busy)
            PosTextField(through,{through=it;edited()},"Through date (optional)",hint="YYYY-MM-DD · WAT",enabled=!busy)
        }
        item {
            Box {
                NeutralButton(kind?.let(::androidActivityLabel) ?: "All actions",{kindMenu=true},enabled=!busy,modifier=Modifier.heightIn(min=48.dp))
                DropdownMenu(kindMenu,{kindMenu=false},Modifier.heightIn(max=280.dp)) {
                    DropdownMenuItem({Text("All actions")},{kind=null;kindMenu=false;edited()})
                    loaded?.getOrNull().orEmpty().map {it.kind}.distinct().sorted().forEach {value ->DropdownMenuItem({Text(androidActivityLabel(value))},{kind=value;kindMenu=false;edited()})}
                }
            }
            TextButton({query="";kind=null;from="";through="";edited()},enabled=!busy) {Text("Clear filters")}
            NeutralButton("Refresh activity",{revision++;edited()},Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy)
        }
        item {OperationsLoadState(loaded,"activity history",{revision++})}
        selected.exceptionOrNull()?.let {failure ->item {InlineNotice("Review activity dates",failure.message ?: "Use YYYY-MM-DD dates.",NoticeTone.Warning)}}
        error?.let {item {InlineNotice("Export unavailable",it,NoticeTone.Danger)}}
        notice?.let {item {InlineNotice(it,tone=NoticeTone.Info)}}
        if(loaded?.isSuccess==true && selected.isSuccess) {
            item {Text("${selected.getOrThrow().size} of ${loaded.getOrThrow().size} events · Newest first")}
            item {PosButton(if(busy) "Working…" else "Review filtered CSV export",{
                busy=true;error=null;notice=null
                val requested=filter
                scope.launch {
                    try {preview=withContext(Dispatchers.IO) {repo.prepareAndroidActivityCsv(tenantId,requested)};confirmed=false}
                    catch(failure:Exception) {error=failure.message ?: "Activity export unavailable. Check your access and try again."}
                    finally {busy=false}
                }
            },Modifier.fillMaxWidth(),enabled=!busy)}
            if(selected.getOrThrow().isEmpty())item {EmptyState("No matching activity","Try another person, action or date. Earlier records are not assigned to today's user.")}
            items(selected.getOrThrow(),key={it.id}) {event ->OperationsCard {
                Text(androidActivityLabel(event.kind),style=MaterialTheme.typography.titleMedium)
                Text(event.actor?.let {"${it.name} · ${it.role.name.lowercase().replaceFirstChar {it.uppercaseChar()}}"} ?: "Actor not recorded")
                Text(Instant.parse(event.createdAt).atZone(ZoneId.of("Africa/Lagos")).format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss 'WAT'")),style=MaterialTheme.typography.bodySmall)
                Text("Source ID: ${event.entityId}",style=MaterialTheme.typography.bodySmall)
                event.description?.takeIf {it.isNotBlank()}?.let {Text(it)}
                Text("Activity ID: ${event.id}",style=MaterialTheme.typography.bodySmall)
            }}
        }
    }
}
