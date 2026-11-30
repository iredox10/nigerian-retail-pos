package pos.android.diagnostics

import android.content.Context
import android.net.Uri
import android.os.Build
import pos.data.PosRepository
import pos.domain.StaffPermission
import java.io.File
import java.time.Instant

/** Only typed technical fields can enter the review or export. Raw errors, paths and SQL rows never do. */
enum class AndroidCheckState { PASSED, FAILED, UNAVAILABLE, NOT_CHECKED }
@ConsistentCopyVisibility
data class AndroidLocalDiagnosticReport internal constructor(
    val generatedAt:Instant,val sdk:Int,val appVersion:String?,
    val sqlite:AndroidCheckState,val storageWrite:AndroidCheckState,val storageCleanup:AndroidCheckState,
    val usableBytes:Long?,
) {
    init {
        require(sdk in 1..1000)
        require(appVersion==null || appVersion.matches(Regex("[0-9]{1,4}(\\.[0-9]{1,4}){0,3}")))
        require(usableBytes==null || usableBytes>=0)
    }
    fun fields():List<Pair<String,String>> = listOf(
        "format" to "1", "application" to "Retail POS", "platform" to "ANDROID", "generated_utc" to generatedAt.toString(),
        "android_sdk" to sdk.toString(), "application_version" to (appVersion ?: "UNAVAILABLE"),
        "sqlite_quick_check" to sqlite.name, "private_storage_write_read_probe" to storageWrite.name,
        "private_storage_cleanup" to storageCleanup.name,"private_storage_usable_bytes" to (usableBytes?.toString() ?: "UNAVAILABLE"),
        "printer_job_test" to "NOT_CHECKED", "network" to "NOT_CHECKED", "sync_completion" to "NOT_CHECKED",
        "backup_health" to "UNAVAILABLE", "update_status" to "NOT_CHECKED",
    )
    fun text():String=fields().joinToString("\n",postfix="\n") {"${it.first}: ${it.second}"}
}

internal data class AndroidStorageCheck(val write:AndroidCheckState,val cleanup:AndroidCheckState,val usableBytes:Long?)
internal fun checkAndroidPrivateStorage(directory:File):AndroidStorageCheck {
    var probe:File?=null
    var write=AndroidCheckState.FAILED
    var cleanup=AndroidCheckState.NOT_CHECKED
    val space=runCatching {directory.usableSpace.takeIf {it>=0}}.getOrNull()
    try {
        probe=File.createTempFile(".retail-check-",".tmp",directory)
        val bytes=byteArrayOf(0x52,0x50)
        java.io.FileOutputStream(probe).use {it.write(bytes);it.fd.sync()}
        write=if(probe.readBytes().contentEquals(bytes))AndroidCheckState.PASSED else AndroidCheckState.FAILED
    } catch(_:Exception) {write=AndroidCheckState.FAILED}
    finally {
        probe?.let {cleanup=if(runCatching {it.delete() && !it.exists()}.getOrDefault(false))AndroidCheckState.PASSED else AndroidCheckState.FAILED}
    }
    return AndroidStorageCheck(write,cleanup,space)
}

fun PosRepository.androidLocalDiagnostics(tenantId:String,context:Context):AndroidLocalDiagnosticReport = featureRead(tenantId,StaffPermission.BACKUP) {
    val database=runCatching {if(featureQuery("PRAGMA quick_check(1)") {it.getString(1)}==listOf("ok"))AndroidCheckState.PASSED else AndroidCheckState.FAILED}.getOrDefault(AndroidCheckState.UNAVAILABLE)
    val storage=checkAndroidPrivateStorage(context.filesDir)
    val version=runCatching {context.packageManager.getPackageInfo(context.packageName,0).versionName?.substringBefore('-')}
        .getOrNull()?.takeIf {it.matches(Regex("[0-9]{1,4}(\\.[0-9]{1,4}){0,3}"))}
    AndroidLocalDiagnosticReport(Instant.now(),Build.VERSION.SDK_INT,version,database,storage.write,storage.cleanup,storage.usableBytes)
}

/** Recheck BACKUP at the write boundary, even if authority changed while the document picker was open. */
fun PosRepository.writeAndroidLocalDiagnostics(tenantId:String,context:Context,uri:Uri,reviewed:AndroidLocalDiagnosticReport) = featureRead(tenantId,StaffPermission.BACKUP) {
    require(uri.scheme=="content") {"Choose a document location."}
    val bytes=reviewed.text().toByteArray(Charsets.UTF_8)
    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")) {"The chosen document cannot be opened."}.use {it.write(bytes);it.flush()}
}
