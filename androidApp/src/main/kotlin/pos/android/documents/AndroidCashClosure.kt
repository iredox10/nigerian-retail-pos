package pos.android.documents

import pos.data.PosRepository
import pos.domain.CashCount
import pos.domain.CashShift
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
