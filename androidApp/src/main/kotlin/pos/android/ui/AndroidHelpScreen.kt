package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import pos.android.help.AndroidHelpContent
import pos.android.openAndroidPractice
import pos.ui.components.*

/** Reading help needs no financial or staff-management permission. */
@Composable
fun AndroidHelpScreen() {
    val context=LocalContext.current
    var search by rememberSaveable {mutableStateOf("")}
    var selected by rememberSaveable {mutableStateOf<String?>(null)}
    var error by remember {mutableStateOf<String?>(null)}
    val articles=AndroidHelpContent.search(search)
    LazyColumn(Modifier.fillMaxSize().imePadding(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {SectionHeader("Help","Local guidance · Available without internet")}
        item {PosTextField(search,{search=it},"Search help",hint="Try cash, credit, stock, backup or offline")}
        item {OperationsCard {
            Text("Try a practice shop",style=MaterialTheme.typography.titleMedium)
            Text("Generated sample goods in a separate process. Your real shop records are not opened. Practice work is discarded when you exit or restart.")
            OutlinedButton({runCatching {openAndroidPractice(context)}.onFailure {error="Practice could not open. Your shop records have not changed."}},Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text("Open practice shop")}
            error?.let {InlineNotice("Practice unavailable",it,NoticeTone.Danger)}
        }}
        if(articles.isEmpty())item {EmptyState("No matching help","Try fewer words, such as cash, stock or backup.")}
        items(articles,key={it.id}) {article ->OperationsCard {
            Text(article.title,style=MaterialTheme.typography.titleMedium)
            Text(article.summary)
            TextButton({selected=article.id},Modifier.heightIn(min=48.dp)) {Text("Read steps")}
        }}
    }
    AndroidHelpContent.articles.singleOrNull {it.id==selected}?.let {article ->
        OperationsDialog(article.title,{selected=null},"Done",action={selected=null}) {
            article.steps.forEachIndexed {index,step ->Text("${index+1}. $step")}
        }
    }
}
