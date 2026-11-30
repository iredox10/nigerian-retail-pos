package pos.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.diagnostics.*
import pos.android.help.AndroidHelpContent
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidHelpPracticeDiagnosticsTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Test fun bundledSearchFindsTasksAndDescribesCurrentDeviceSharingHonestly() {
        assertTrue(AndroidHelpContent.search("cash sale").any {it.id=="cash-sale"})
        assertTrue(AndroidHelpContent.search("  CREdit   receipt  ").any {it.id=="credit"})
        assertEquals(AndroidHelpContent.articles,AndroidHelpContent.search(" "))
        assertTrue(AndroidHelpContent.search("zzzz-no-such-task").isEmpty())
        val offline=AndroidHelpContent.articles.single {it.id=="offline"}.steps.joinToString(" ")
        assertTrue(offline.contains("Connected devices"));assertTrue(offline.contains("does not mean sharing has finished"))
        assertTrue(offline.contains("does not confirm that money arrived"))
        assertFalse(AndroidHelpContent.articles.toString().contains("synchronization are not connected"))
    }
    @Test fun practiceManifestRequiresPrivateSeparateProcessAndSeparateTask() {
        val info=context.packageManager.getActivityInfo(ComponentName(context,AndroidPracticeActivity::class.java),0)
        assertFalse(info.exported)
        assertEquals("${context.packageName}:practice",info.processName)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK,info.launchMode)
        assertEquals("${context.packageName}.practice",info.taskAffinity)
    }
    @Test fun practiceUsesGeneratedMemoryRecordsAndIsolatedDraftsThenCleansAndRestarts() {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        val root=File(context.cacheDir,"practice-isolation-test-${UUID.randomUUID()}").apply {mkdirs()}
        val normal=File(root,"normal").apply {mkdirs()}
        val priorProperty=System.getProperty("pos.dataDir")
        try {PosRepository(File(normal,"normal.db").path).use {real ->
            val realTenant=real.createTenant("Private normal shop").id
            val p=real.addProduct(realTenant,"Real goods","piece",123,7.0)
            real.openCashShift(realTenant,200)
            real.checkout(realTenant,listOf(CartLine(p,1)),123,operationId="real-sale")
            val realDraft=SaleDraft("${p.id}:1","real-draft")
            DraftStore(realTenant,normal.toPath()).save(realDraft)
            val before=real.exportTenantSnapshot(realTenant)
            val cache=File(root,"practice-only")
            val first=AndroidPracticeSession.create(cache)
            val directory=first.directory
            try {
                assertNotEquals(realTenant,first.tenantId)
                assertTrue(first.repo.sales(first.tenantId).isEmpty())
                assertTrue(first.repo.products(first.tenantId).all {it.name.startsWith("Practice")})
                assertThrows(IllegalArgumentException::class.java) {first.repo.products(realTenant)}
                val item=first.repo.products(first.tenantId).single {it.unit=="piece"}
                first.repo.checkout(first.tenantId,listOf(CartLine(item,1)),item.priceMinor,operationId="practice-sale")
                val draft=SaleDraft("${item.id}:1","practice-draft")
                val store=DraftStore(first.tenantId,directory.toPath());store.save(draft);store.hold("Practice basket",draft)
                assertEquals(1,store.heldSales().size)
                assertEquals(realDraft,DraftStore(realTenant,normal.toPath()).load())
                assertEquals(before,real.exportTenantSnapshot(realTenant))
                assertEquals(priorProperty,System.getProperty("pos.dataDir"))
            } finally {first.close()}
            assertFalse(directory.exists())
            AndroidPracticeSession.create(cache).use {fresh ->
                assertTrue(fresh.repo.sales(fresh.tenantId).isEmpty())
                assertNull(DraftStore(fresh.tenantId,fresh.directory.toPath()).load())
                assertTrue(DraftStore(fresh.tenantId,fresh.directory.toPath()).heldSales().isEmpty())
            }
            assertEquals(before,real.exportTenantSnapshot(realTenant))
        }} finally {root.deleteRecursively()}
    }
    @Test fun measuredChecksAreRedactedFinanciallyReadOnlyAndReauthorizeDocumentWrite() {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use {repo ->
            val tenant=repo.createTenant("SECRET_SHOP_NAME").id
            val item=repo.addProduct(tenant,"SECRET_PRODUCT_NAME","piece",12345,4.0)
            val customer=repo.addCustomer(tenant,"SECRET_CUSTOMER_NAME","08012345678")
            repo.openCashShift(tenant,20000)
            repo.checkout(tenant,listOf(CartLine(item,1)),5000,customer.id,"SECRET_RECEIPT_ID")
            val before=repo.exportTenantSnapshot(tenant)
            val filesBefore=context.filesDir.list()?.filter {it.startsWith(".retail-check-")}?.toSet().orEmpty()
            val report=repo.androidLocalDiagnostics(tenant,context)
            assertEquals(AndroidCheckState.PASSED,report.sqlite)
            assertEquals(AndroidCheckState.PASSED,report.storageWrite);assertEquals(AndroidCheckState.PASSED,report.storageCleanup)
            assertEquals(filesBefore,context.filesDir.list()?.filter {it.startsWith(".retail-check-")}?.toSet().orEmpty())
            val text=report.text()
            listOf("SECRET_",tenant,item.id,customer.id,"08012345678",context.filesDir.path,"password","token").forEach {assertFalse(text.contains(it))}
            assertEquals("NOT_CHECKED",report.fields().toMap().getValue("sync_completion"))
            assertEquals("UNAVAILABLE",report.fields().toMap().getValue("backup_health"))
            assertEquals("NOT_CHECKED",report.fields().toMap().getValue("printer_job_test"))
            assertEquals(before,repo.exportTenantSnapshot(tenant))
            val output=File(context.cacheDir,"receipts/diagnostic-test-${UUID.randomUUID()}.txt").apply {parentFile!!.mkdirs();writeText("unchanged")}
            try {
                val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",output)
                repo.setPermissionCheck {_,permission ->require(permission!=StaffPermission.BACKUP) {"Authority revoked SECRET_PERSON"}}
                assertThrows(IllegalArgumentException::class.java) {repo.androidLocalDiagnostics(tenant,context)}
                assertThrows(IllegalArgumentException::class.java) {repo.writeAndroidLocalDiagnostics(tenant,context,uri,report)}
                assertEquals("unchanged",output.readText())
                repo.setPermissionCheck(null)
                repo.writeAndroidLocalDiagnostics(tenant,context,uri,report)
                assertEquals(text,output.readText());assertEquals(before,repo.exportTenantSnapshot(tenant))
            } finally {output.delete()}
        }
    }
    @Test fun privateStorageProbeCleansItsFileAndReportsUnavailableDirectoryWithoutRawErrors() {
        val folder=File(context.cacheDir,"storage-check-${UUID.randomUUID()}").apply {mkdirs()}
        try {
            val result=checkAndroidPrivateStorage(folder)
            assertEquals(AndroidCheckState.PASSED,result.write);assertEquals(AndroidCheckState.PASSED,result.cleanup)
            assertTrue(folder.list().isNullOrEmpty())
            val failed=checkAndroidPrivateStorage(File(folder,"missing"))
            assertEquals(AndroidCheckState.FAILED,failed.write);assertEquals(AndroidCheckState.NOT_CHECKED,failed.cleanup)
            assertFalse(failed.toString().contains(folder.path))
        } finally {folder.deleteRecursively()}
    }
}
