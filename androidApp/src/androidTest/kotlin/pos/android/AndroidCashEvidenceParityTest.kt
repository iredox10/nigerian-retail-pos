package pos.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.documents.closeReviewedAndroidCash
import pos.android.documents.recordReviewedAndroidExpense
import pos.android.documents.readAndroidExpenseEvidence
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AndroidCashEvidenceParityTest {
    private fun fixture(block: (PosRepository, String) -> Unit) {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use { repo -> block(repo, repo.createTenant("Native cash parity").id) }
    }

    @Test fun ownerMovementsCorrectActualCashOnceRejectStaleDeniedAndRetainRestoreHistory() = fixture { r,t ->
        val shift = r.openCashShift(t,10000)
        val original = r.exportTenantSnapshot(t)
        val added = r.recordOwnerCash(t,"CONTRIBUTION",5000,"Owner","Opening support",shift.id,10000,"owner-add")
        assertEquals(added,r.recordOwnerCash(t,"CONTRIBUTION",5000,"Owner","Opening support",shift.id,10000,"owner-add"))
        assertEquals(15000L,r.expectedCash(t,shift.id))
        val before = r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) { r.recordOwnerCash(t,"DRAWING",1000,"Owner","Old balance",shift.id,10000,"stale") }
        assertThrows(IllegalArgumentException::class.java) { r.recordOwnerCash(t,"DRAWING",16000,"Owner","Too much",shift.id,15000,"short") }
        r.setPermissionCheck { _,p -> require(p!=StaffPermission.MANAGE_MONEY) }
        assertThrows(IllegalArgumentException::class.java) { r.reverseOwnerCash(t,added.id,"Denied correction",shift.id,15000,"denied") }
        r.setPermissionCheck(null);assertEquals(before,r.exportTenantSnapshot(t))
        val correction = r.reverseOwnerCash(t,added.id,"Cash actually removed",shift.id,15000,"reverse")
        assertEquals(correction,r.reverseOwnerCash(t,added.id,"Cash actually removed",shift.id,15000,"reverse"))
        assertEquals(10000L,r.expectedCash(t,shift.id));assertEquals(2,r.ownerCashRecords(t).size)
        assertTrue(r.sales(t).isEmpty());assertTrue(r.expenses(t).isEmpty())
        val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t),"Restored owner cash")
        assertEquals(2,r.ownerCashRecords(restored.id).size)
        assertEquals(10000L,r.expectedCash(restored.id,r.activeCashShift(restored.id)!!.id))
        assertNotEquals(original,r.exportTenantSnapshot(t))
    }

    @Test fun physicalCountSheetsKeepBlankDifferentFromZeroAndPersistExactShortageAcrossRestore() = fixture { r,t ->
        assertNull(cashCountFromInputs(mapOf(100000L to "")))
        assertEquals(0L,cashCountFromInputs(mapOf(100000L to "0"))!!.totalMinor)
        assertNull(cashCountFromInputs(mapOf(100000L to "1.5")))
        assertNull(cashCountFromInputs(mapOf(100000L to Long.MAX_VALUE.toString())))
        val opening = cashCountFromInputs(mapOf(100000L to "2",50000L to "1",50L to "3"))!!
        val shift = r.openCashShift(t,opening.totalMinor,opening)
        val closing = CashCount(mapOf(100000L to 2))
        val closed = r.closeCashShift(t,shift.id,closing.totalMinor,closing,true)
        assertEquals(closed,r.closeCashShift(t,shift.id,closing.totalMinor,closing,true))
        assertEquals(opening,closed.openingCount);assertEquals(closing,closed.closingCount);assertTrue(closed.blindClosing)
        assertEquals(-50150L,closed.countedMinor!!-closed.expectedMinor!!)
        assertThrows(IllegalArgumentException::class.java) { r.closeCashShift(t,shift.id,0,CashCount(emptyMap()),true) }
        val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t),"Restored counts")
        val saved = r.cashShifts(restored.id).single()
        assertEquals(opening,saved.openingCount);assertEquals(closing,saved.closingCount)
        assertEquals(closed.expectedMinor,saved.expectedMinor)
        val next = r.openCashShift(t,500)
        r.recordCashMovement(t,100,"Another actual cash movement","after-review")
        val before = r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) { r.closeReviewedAndroidCash(t,next.id,500,500,null,false) }
        assertEquals(before,r.exportTenantSnapshot(t))
        val checked = r.closeReviewedAndroidCash(t,next.id,600,500,null,false)
        assertEquals(checked,r.closeReviewedAndroidCash(t,next.id,600,500,null,false))
    }

    @Test fun reviewedExpenseRejectsDrawerTurnoverAndCommittedRetryNeverDebitsTheNewDrawer() = fixture { r,t ->
        val original = r.openCashShift(t,10000)
        r.closeCashShift(t,original.id,10000)
        val next = r.openCashShift(t,10000)
        val before = r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) { r.recordReviewedAndroidExpense(t,original.id,"Transport","Reviewed on old drawer",500,"stale-expense") }
        assertEquals(before,r.exportTenantSnapshot(t))
        val saved = r.recordReviewedAndroidExpense(t,next.id,"Transport","Actual delivery",500,"reviewed-expense")
        assertEquals(9500L,r.expectedCash(t,next.id))
        r.closeCashShift(t,next.id,9500)
        val newest = r.openCashShift(t,7000)
        val committed = r.exportTenantSnapshot(t)
        assertEquals(saved,r.recordReviewedAndroidExpense(t,next.id,"Transport","Actual delivery",500,"reviewed-expense"))
        assertEquals(committed,r.exportTenantSnapshot(t))
        assertEquals(7000L,r.expectedCash(t,newest.id))
        r.setPermissionCheck { _,p -> require(p!=StaffPermission.MANAGE_MONEY) }
        assertThrows(IllegalArgumentException::class.java) { r.recordReviewedAndroidExpense(t,next.id,"Transport","Actual delivery",500,"reviewed-expense") }
        r.setPermissionCheck(null)
        assertEquals(committed,r.exportTenantSnapshot(t))
    }

    @Test fun nativeExpenseDocumentsFreezeBytesRetainOriginalRevisionsAndNeverMoveCash() = fixture { r,t ->
        val context = ApplicationProvider.getApplicationContext<Context>()
        val folder = File(context.cacheDir,"receipts/expense-qa-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val source = File(folder,"receipt.png")
        fun image(color: Int) {
            val bitmap = Bitmap.createBitmap(24,12,Bitmap.Config.ARGB_8888)
            try { bitmap.eraseColor(color);source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
            finally { bitmap.recycle() }
        }
        try {
            val shift = r.openCashShift(t,10000);val expense = r.recordExpense(t,"Transport","Actual delivery",500,"expense")
            image(Color.BLUE)
            val uri = FileProvider.getUriForFile(context,"${context.packageName}.files",source)
            val upload = r.readAndroidExpenseEvidence(context,t,uri);val frozen = upload.bytes()
            image(Color.RED)
            val first = r.saveExpenseAttachment(t,expense.id,upload,0,"Original receipt","evidence")
            assertEquals(first,r.saveExpenseAttachment(t,expense.id,upload,0,"Original receipt","evidence"))
            assertArrayEquals(frozen,r.expenseAttachmentBytes(t,expense.id,1))
            val before = r.exportTenantSnapshot(t)
            assertThrows(IllegalArgumentException::class.java) { r.saveExpenseAttachment(t,expense.id,null,0,"Stale removal","stale") }
            r.setPermissionCheck { _,p -> require(p!=StaffPermission.MANAGE_MONEY) }
            assertThrows(IllegalArgumentException::class.java) { r.readAndroidExpenseEvidence(context,t,uri) }
            r.setPermissionCheck(null);assertEquals(before,r.exportTenantSnapshot(t))
            r.saveExpenseAttachment(t,expense.id,null,1,"Record removal","remove")
            assertThrows(IllegalArgumentException::class.java) { r.expenseAttachmentBytes(t,expense.id) }
            assertArrayEquals(frozen,r.expenseAttachmentBytes(t,expense.id,1))
            assertEquals(9500L,r.expectedCash(t,shift.id));assertEquals(1,r.expenses(t).size);assertTrue(r.sales(t).isEmpty())
            val restored = r.restoreTenantSnapshot(r.exportTenantSnapshot(t),"Restored expense evidence")
            assertArrayEquals(frozen,r.expenseAttachmentBytes(restored.id,expense.id,1))
            RandomAccessFile(source,"rw").use { it.setLength(1_048_577) }
            assertThrows(IllegalArgumentException::class.java) { r.readAndroidExpenseEvidence(context,t,uri) }
        } finally { folder.deleteRecursively() }
    }
}
