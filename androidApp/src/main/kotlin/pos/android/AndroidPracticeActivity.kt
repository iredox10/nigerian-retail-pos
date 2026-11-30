package pos.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pos.android.platform.AndroidPrivateFiles
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.*
import pos.data.*
import pos.ui.theme.PosTheme
import java.io.File
import java.nio.file.Files

/** Only this exported=false activity belongs in :practice. It never constructs credentials or cloud. */
class AndroidPracticeActivity:ComponentActivity() {
    private var practice:AndroidPracticeSession?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        check(Application.getProcessName()=="$packageName:practice") {"Practice requires its isolated process."}
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        AndroidPrivateFiles.install()
        // No session survives process death. Remove only this process's old temporary practice directories.
        val parent=File(cacheDir,"practice").apply {mkdirs()}
        parent.listFiles()?.forEach {it.deleteRecursively()}
        val session=AndroidPracticeSession.create(parent)
        practice=session
        System.setProperty("pos.dataDir",session.directory.absolutePath)
        setContent {PosTheme {PracticeShop(session) {finishAndRemoveTask()}}}
    }
    override fun onDestroy() {
        practice?.close();practice=null
        super.onDestroy()
    }
}

fun openAndroidPractice(context:Context) {
    context.startActivity(Intent(context,AndroidPracticeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Generated data and an explicitly supplied private cache root make isolation testable without changing global paths. */
class AndroidPracticeSession private constructor(val directory:File,val repo:PosRepository,val tenantId:String):AutoCloseable {
    override fun close() {repo.close();directory.deleteRecursively()}
    companion object {
        fun create(cacheRoot:File):AndroidPracticeSession {
            cacheRoot.mkdirs()
            val directory=Files.createTempDirectory(cacheRoot.toPath(),"session-").toFile()
            var repository:PosRepository?=null
            try {
                val repo=PosRepository(":memory:");repository=repo
                val tenant=repo.createTenant("Practice shop · sample goods")
                repo.addProduct(tenant.id,"Practice rice","kg",240000,15.0,quantityPrecision=3)
                val soap=repo.addProduct(tenant.id,"Practice soap","piece",80000,24.0)
                repo.addSellingUnit(tenant.id,soap.id,"six pack",6,450000)
                repo.addCustomer(tenant.id,"Practice customer")
                repo.openCashShift(tenant.id,500000)
                return AndroidPracticeSession(directory,repo,tenant.id)
            } catch(failure:Throwable) {repository?.close();directory.deleteRecursively();throw failure}
        }
    }
}

@Composable
private fun PracticeShop(session:AndroidPracticeSession,exit:()->Unit) {
    var route by remember {mutableStateOf("Sell")}
    var revision by remember {mutableIntStateOf(0)}
    var receipt by remember {mutableStateOf<String?>(null)}
    BackHandler {exit()}
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Surface(color=MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Practice—not real shop records",style=MaterialTheme.typography.titleMedium)
                Text("Sample goods only · Discarded when you exit or restart",style=MaterialTheme.typography.bodySmall)
                TextButton(exit) {Text("Exit practice")}
            }
        }
        Box(Modifier.weight(1f).padding(16.dp)) {key(route) {
            when(route) {
                "Sell" -> AndroidSellScreen(session.repo,session.tenantId,{revision++},{receipt=it})
                "Sales" -> AndroidSalesScreen(session.repo,session.tenantId,{receipt=it},{revision++})
                "Stock" -> AndroidStockScreen(session.repo,session.tenantId) {revision++}
                "Customers" -> AndroidCustomersScreen(session.repo,session.tenantId) {revision++}
                "Money" -> AndroidMoneyScreen(session.repo,session.tenantId) {revision++}
            }
        }}
        listOf("Sell","Sales","Stock","Customers","Money").chunked(3).forEach {row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach {item ->
                    TextButton({route=item},Modifier.weight(1f).heightIn(min=48.dp)) {Text(item)}
                }
            }
        }
    }
    receipt?.let {AlertDialog(onDismissRequest={receipt=null},title={Text("Practice sale saved")},text={Text("This is a sample receipt. No real shop records or money changed.")},confirmButton={TextButton({receipt=null}) {Text("Continue practice")}})}
}
