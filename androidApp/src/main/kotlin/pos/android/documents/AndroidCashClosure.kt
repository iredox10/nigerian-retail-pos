package pos.android.documents

import pos.data.PosRepository
import pos.domain.CashCount
import pos.domain.CashShift
import pos.domain.Expense
import pos.domain.StaffPermission

/** Keep a reviewed close atomic even if foreground cloud activity changes the drawer. */
internal fun PosRepository.closeReviewedAndroidCash(tenantId: String, shiftId: String, expectedMinor: Long, countedMinor: Long, count: CashCount?, blind: Boolean): CashShift =
    featureWrite(tenantId, StaffPermission.MANAGE_MONEY) {
        val current = cashShifts(tenantId).single { it.id == shiftId }
        if (current.closedAt == null) require(activeCashShift(tenantId)?.id == shiftId && expectedCash(tenantId, shiftId) == expectedMinor) {
            "Cash changed after review. Reopen the count and review it again."
        }
        closeCashShift(tenantId, shiftId, countedMinor, count, blind)
    }

/** A reviewed payout belongs to its original drawer; committed retries retain that history. */
internal fun PosRepository.recordReviewedAndroidExpense(tenantId: String, shiftId: String, category: String, description: String, amountMinor: Long, operationId: String): Expense =
    featureWrite(tenantId, StaffPermission.MANAGE_MONEY) {
        if (expenses(tenantId).none { it.id == operationId }) require(activeCashShift(tenantId)?.id == shiftId) {
            "The cash drawer changed after review. Reopen Money and review the expense again."
        }
        recordExpense(tenantId, category, description, amountMinor, operationId)
    }
