package pos.android.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import pos.android.documents.prepareAndroidOwnerCashCsv
import pos.android.documents.prepareAndroidPurchaseOrderCsv
import pos.data.PosRepository
import pos.domain.StaffPermission
import pos.domain.isValidCreditDueDate
import pos.screens.ReportDateRange
import pos.ui.components.PosTextField
import java.time.LocalDate
import java.time.ZoneId

/** Place inside the selected order's details or history. The existing picker rechecks authority before writing. */
@Composable
internal fun AndroidPurchaseOrderCsvExport(repo: PosRepository, tenantId: String, orderId: String) = key(tenantId, orderId) {
    Text("Export the saved order and its linked delivery receipts. Estimated order costs, actual received costs, cash paid and unreceived quantities stay separate. Approval is not payment.")
    AndroidReviewedCsvSave(repo, tenantId, StaffPermission.MANAGE_SUPPLIERS, "Preview order and delivery CSV", "purchase-order-$orderId.csv") {
        repo.prepareAndroidPurchaseOrderCsv(tenantId, orderId)
    }
}

/** Place in Owner money; analysis and export never post a cash movement. */
@Composable
internal fun AndroidOwnerCashCsvExport(repo: PosRepository, tenantId: String) = key(tenantId) {
    var dated by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now(ZoneId.of("Africa/Lagos"))
    var from by rememberSaveable { mutableStateOf(today.withDayOfMonth(1).toString()) }
    var through by rememberSaveable { mutableStateOf(today.toString()) }
    OperationsCheck(dated, { dated = it }, "Export owner money for a WAT date range")
    if (dated) {
        PosTextField(from, { from = it }, "Owner money from (YYYY-MM-DD)")
        PosTextField(through, { through = it }, "Owner money through (YYYY-MM-DD)")
    }
    Text("Owner cash additions, drawings and equal-opposite corrections are separate from sales, expenses and profit. ${if (dated) "Inclusive WAT dates." else "All saved dates."} Original records and correction references remain in the export.")
    key(dated, from, through) {
        AndroidReviewedCsvSave(repo, tenantId, StaffPermission.MANAGE_MONEY, "Preview owner money CSV", "owner-money.csv") {
            val range = if (!dated) null else {
                require(isValidCreditDueDate(from) && isValidCreditDueDate(through)) { "Enter valid dates as YYYY-MM-DD." }
                ReportDateRange(LocalDate.parse(from), LocalDate.parse(through))
            }
            repo.prepareAndroidOwnerCashCsv(tenantId, range)
        }
    }
}
