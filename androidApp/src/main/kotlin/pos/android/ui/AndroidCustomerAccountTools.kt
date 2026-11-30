package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.data.*
import pos.domain.*
import pos.ui.components.*
import java.util.UUID

private data class AccountRecords(
    val customer: Customer, val payments: List<CustomerRepayment>, val sales: List<Sale>,
    val allocations: List<RepaymentAllocation>, val reversals: List<AllocationReversal>,
    val adjustments: List<DebtAdjustment>, val available: Map<String,Long>, val owing: Map<String,Long>,
    val canAdjust: Boolean,
)

/** Receipt coverage is separate from the already recorded cash and total customer debt. */
@Composable
internal fun AndroidCustomerAccountTools(repo: PosRepository, tenantId: String, customer: Customer, dismiss: () -> Unit, saved: () -> Unit) = key(tenantId,customer.id) {
    var revision by remember { mutableIntStateOf(0) }
    val loaded = operationsLoad(repo,tenantId,revision) {
        val payments=repo.repayments(tenantId,customer.id)
        val sales=repo.sales(tenantId).filter { it.customerId==customer.id && it.creditMinor>0 }
        AccountRecords(repo.customers(tenantId).single {it.id==customer.id},payments,sales,
            repo.repaymentAllocations(tenantId,customer.id,true),repo.allocationReversals(tenantId,customer.id),
            repo.debtAdjustments(tenantId,customer.id),payments.associate {it.id to repo.unallocatedRepayment(tenantId,it.id)},
            sales.associate {it.id to repo.unallocatedCredit(tenantId,it.id)},repo.canAdjustCustomerDebt(tenantId))
    }
    var paymentId by remember {mutableStateOf<String?>(null)}
    var saleId by remember {mutableStateOf<String?>(null)}
    var amount by rememberSaveable {mutableStateOf("")}
    var undo by remember {mutableStateOf<RepaymentAllocation?>(null)}
    var adjusting by remember {mutableStateOf<Pair<String,DebtAdjustment?>?>(null)}
    var reviewed by remember {mutableStateOf(false)}
    var reviewedRecords by remember {mutableStateOf<AccountRecords?>(null)}
    var notice by remember {mutableStateOf<String?>(null)}
    val operation=remember(paymentId,saleId,amount) {UUID.randomUUID().toString()}
    fun changed(message:String) { revision++; reviewed=false; paymentId=null; saleId=null; amount=""; notice=message; saved() }
    undo?.let { assignment ->
        var reason by rememberSaveable(assignment.id) {mutableStateOf("")}
        val undoOperation=rememberSaveable(assignment.id) {UUID.randomUUID().toString()}
        OperationsDialog("Undo payment assignment",{undo=null},"Undo assignment",action={
            withContext(Dispatchers.IO) {repo.reverseRepaymentAllocation(tenantId,assignment.id,reason,undoOperation)}
            undo=null; changed("Assignment undone. Customer debt and cash are unchanged.")
        }) {
            Text("Payment ${assignment.repaymentId.takeLast(8)} → Receipt ${assignment.saleId.takeLast(8)}")
            LabelValueRow("Amount available to assign again",money(assignment.amountMinor),emphasized=true)
            Text("This stops the payment covering this receipt. The original payment, assignment and correction remain in history. No cash moves and total debt stays the same.")
            PosTextField(reason,{reason=it},"Reason for correction")
        }
    }
    adjusting?.let {(receipt,original) -> AndroidDebtAdjustment(repo,tenantId,customer,receipt,original,{adjusting=null}) {
        adjusting=null; changed("Debt adjustment saved with its reason. No cash moved.")
    } }
    OperationsDialog("Payments & debt · ${customer.name}",dismiss,if(reviewed)"Save payment assignment" else "Review payment assignment",action={
        val records=requireNotNull(if(reviewed)reviewedRecords else loaded?.getOrThrow()) {"Wait for the account to load."}
        val payment=requireNotNull(paymentId) {"Choose a recorded payment."}
        val receipt=requireNotNull(saleId) {"Choose a credit receipt."}
        val value=requireNotNull(parseNaira(amount)) {"Enter an exact naira amount."}
        require(value>0 && value<=minOf(records.available.getValue(payment),records.owing.getValue(receipt))) {"Amount exceeds the payment or receipt balance."}
        if(!reviewed) {reviewedRecords=records;reviewed=true} else {
            withContext(Dispatchers.IO) { synchronized(repo) {
                if(repo.repaymentAllocations(tenantId,customer.id,true).none {it.id==operation}) {
                    require(repo.customers(tenantId).single {it.id==customer.id}.balanceMinor==records.customer.balanceMinor &&
                        repo.unallocatedRepayment(tenantId,payment)==records.available.getValue(payment) &&
                        repo.unallocatedCredit(tenantId,receipt)==records.owing.getValue(receipt)) {"Balances changed. Refresh and review again."}
                }
                repo.allocateRepayment(tenantId,payment,receipt,value,operation)
            } }
            changed("Payment assigned. Customer debt and cash are unchanged.")
        }
    }) {
        OperationsLoadState(loaded,"customer receipt history",{revision++;reviewed=false})
        notice?.let {InlineNotice(it,tone=NoticeTone.Success)}
        loaded?.getOrNull()?.let {records ->
            LabelValueRow("Customer owes you",money(records.customer.balanceMinor),emphasized=true)
            Text("Assign money already received to its receipt. This does not receive cash or reduce the customer's debt again.")
            if(records.payments.isEmpty())Text("No payments recorded yet. Record payment in customer history first.")
            records.payments.filter {records.available.getValue(it.id)>0}.forEach {payment ->
                FilterChip(paymentId==payment.id,{paymentId=payment.id;reviewed=false},label={Text("Payment ${payment.id.takeLast(8)} · ${money(records.available.getValue(payment.id))} available")})
            }
            records.sales.forEach {sale ->
                Text("Receipt ${sale.id.takeLast(8)} · ${sale.createdAt}",style=MaterialTheme.typography.titleSmall)
                LabelValueRow("Receipt balance before unassigned payments",money(records.owing.getValue(sale.id)))
                if(records.owing.getValue(sale.id)>0)FilterChip(saleId==sale.id,{saleId=sale.id;reviewed=false},label={Text("Use this receipt")})
                if(records.canAdjust && records.owing.getValue(sale.id)>0)TextButton({adjusting=sale.id to null}) {Text("Write off debt")}
            }
            PosTextField(amount,{amount=it;reviewed=false},"Amount to assign (₦)")
            if(reviewed) {
                Text("Payment ${paymentId?.takeLast(8)} → Receipt ${saleId?.takeLast(8)}")
                LabelValueRow("Assignment",money(requireNotNull(parseNaira(amount))),emphasized=true)
                LabelValueRow("Customer debt stays the same",money(requireNotNull(reviewedRecords).customer.balanceMinor))
            }
            HorizontalDivider()
            Text("Saved assignments & corrections",style=MaterialTheme.typography.titleMedium)
            if(records.allocations.isEmpty())Text("No saved assignments.")
            records.allocations.forEach {assignment ->
                val reversal=records.reversals.singleOrNull {it.allocationId==assignment.id}
                Text("Payment ${assignment.repaymentId.takeLast(8)} → Receipt ${assignment.saleId.takeLast(8)} · ${money(assignment.amountMinor)}")
                Text(assignment.createdAt,style=MaterialTheme.typography.bodySmall)
                if(reversal==null)TextButton({undo=assignment}) {Text("Undo assignment")}
                else Text("Assignment undone · ${reversal.createdAt} · ${reversal.reason}")
            }
            Text("Debt adjustment history",style=MaterialTheme.typography.titleMedium)
            if(records.adjustments.isEmpty())Text("No debt adjustments.")
            records.adjustments.forEach {adjustment ->
                Text("${adjustment.activity} · Receipt ${adjustment.review.saleId.takeLast(8)} · ${money(adjustment.review.amountMinor)}")
                Text("${adjustment.createdAt} · ${adjustment.reason}",style=MaterialTheme.typography.bodySmall)
                if(records.canAdjust && adjustment.review.writeOffId==null && records.adjustments.none {it.review.writeOffId==adjustment.id})
                    TextButton({adjusting=adjustment.review.saleId to adjustment}) {Text("Restore debt")}
            }
            if(!records.canAdjust)Text("Debt write-offs and reinstatements require staff management authority.",style=MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AndroidDebtAdjustment(repo:PosRepository,tenantId:String,customer:Customer,saleId:String,original:DebtAdjustment?,dismiss:()->Unit,saved:()->Unit) {
    var amount by rememberSaveable {mutableStateOf("")}
    var reason by rememberSaveable {mutableStateOf("")}
    var review by remember {mutableStateOf<DebtAdjustmentReview?>(null)}
    val operation=remember(review) {UUID.randomUUID().toString()}
    val action=if(original==null)"Write off debt" else "Restore debt"
    OperationsDialog(action,dismiss,if(review==null)"Review adjustment" else action,action={
        require(reason.trim().length in 3..250 && reason.trim().none {it.isISOControl()}) {"Enter a reason from 3 to 250 characters."}
        val reviewed=review
        if(reviewed==null)review=withContext(Dispatchers.IO) {repo.reviewDebtAdjustment(tenantId,saleId,original?.review?.amountMinor ?: requireNotNull(parseNaira(amount)) {"Enter an exact amount."},original?.id)}
        else {withContext(Dispatchers.IO) {repo.saveDebtAdjustment(tenantId,reviewed,reason,operation)};saved()}
    }) {
        Text("${customer.name} · Receipt ${saleId.takeLast(8)}")
        Text("This changes what the customer owes. No cash moves. The original receipt and reason remain in history.")
        if(original==null)PosTextField(amount,{amount=it;review=null},"Amount to write off (₦)") else LabelValueRow("Restore original write-off",money(original.review.amountMinor))
        PosTextField(reason,{reason=it;review=null},"Reason")
        review?.let {
            LabelValueRow("Receipt owed before",money(it.receiptBeforeMinor));LabelValueRow("Receipt owed after",money(it.receiptAfterMinor))
            LabelValueRow("Customer owed before",money(it.customerBeforeMinor));LabelValueRow("Customer owed after",money(it.customerAfterMinor),emphasized=true)
        }
    }
}
