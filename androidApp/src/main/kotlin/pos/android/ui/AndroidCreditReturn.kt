package pos.android.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.data.*
import pos.domain.*
import pos.ui.components.*
import java.util.UUID

@Composable
internal fun AndroidCreditReturn(repo:PosRepository,tenantId:String,sale:Sale,dismiss:()->Unit,saved:()->Unit) = key(tenantId,sale.id) {
    var revision by remember {mutableIntStateOf(0)}
    val loaded=operationsLoad(repo,tenantId,revision) {repo.returnableQuantities(tenantId,sale.id) to repo.creditReturnAllowance(tenantId,sale.id)}
    val quantities=remember {mutableStateMapOf<String,String>()}
    var reason by rememberSaveable {mutableStateOf("")}
    var restock by rememberSaveable {mutableStateOf(false)}
    var reviewed by remember {mutableStateOf(false)}
    var reviewedAllowance by remember {mutableStateOf<Pair<Map<String,Int>,CreditReturnAllowance>?>(null)}
    var confirmed by remember {mutableStateOf(false)}
    val operation=rememberSaveable {UUID.randomUUID().toString()}
    fun edit() {reviewed=false;confirmed=false}
    fun selected():Map<String,Int> {
        val remaining=requireNotNull(loaded?.getOrThrow()) {"Wait for return eligibility to load."}.first
        return sale.lines.mapNotNull {line ->
            val input=quantities[line.key].orEmpty()
            if(input.isBlank())null else {
                val count=requireNotNull(quantityCount(input,line.quantityPrecision)) {"Enter an exact quantity in ${line.sellingUnit}."}
                require(count>0 && count<=remaining.getValue(line.key)) {"Return exceeds remaining quantity or is zero."}
                line.key to count
            }
        }.toMap().also {require(it.isNotEmpty()) {"Choose at least one returned item."}}
    }
    fun value(picked:Map<String,Int>):Long {
        val remaining=requireNotNull(reviewedAllowance ?: loaded?.getOrThrow()).first
        return sale.lines.fold(0L) {sum,line ->
            val previous=line.quantity-remaining.getValue(line.key)
            Math.addExact(sum,Math.subtractExact(line.cumulativeRefundMinor(previous+(picked[line.key] ?: 0)),line.cumulativeRefundMinor(previous)))
        }
    }
    OperationsDialog("Return credit goods · ${sale.id.takeLast(8)}",dismiss,if(reviewed)"Save return" else "Review return",action={
        val picked=selected()
        require(reason.trim().length in 3..250 && reason.trim().none {it.isISOControl()}) {"Enter a reason from 3 to 250 characters."}
        if(!reviewed) {reviewedAllowance=requireNotNull(loaded?.getOrThrow());reviewed=true} else {
            require(confirmed) {"Confirm the returned goods and actual cash refund, if any."}
            val expected=requireNotNull(reviewedAllowance)
            withContext(Dispatchers.IO) {synchronized(repo) {
                if(repo.saleReturns(tenantId,sale.id).none {it.id==operation})require(repo.returnableQuantities(tenantId,sale.id)==expected.first) {"Returned quantities changed. Close and reopen this return."}
                repo.returnCreditItemsReviewed(tenantId,sale.id,picked,restock,reason,operation,expected.second)
            }}
            saved()
        }
    }) {
        OperationsLoadState(loaded,"return quantities and customer debt",{revision++;edit()})
        Text("Original receipt units and prices apply. Assign saved repayments first and restore any written-off debt on this receipt in Customers. The app will not guess which receipt was paid.")
        sale.lines.forEach {line ->
            PosTextField(quantities[line.key].orEmpty(),{quantities[line.key]=it;edit()},"${line.product.name} · ${line.sellingUnit}",hint="Remaining ${quantityLabel((loaded?.getOrNull()?.first?.get(line.key) ?: 0).toLong(),line.quantityPrecision)}")
        }
        PosTextField(reason,{reason=it;edit()},"Reason for return")
        OperationsCheck(restock,{restock=it;edit()},"Add returned goods to sellable stock")
        if(reviewed) {
            val allowance=requireNotNull(reviewedAllowance).second
            val total=value(selected());val debt=minOf(total,allowance.outstandingCreditMinor);val cash=Math.subtractExact(total,debt)
            LabelValueRow("Returned goods value",money(total))
            LabelValueRow("Customer debt reduction",money(debt),emphasized=true)
            LabelValueRow("Actual cash refund from drawer",money(cash),emphasized=true)
            LabelValueRow("Customer owes after return",money(Math.subtractExact(allowance.customerDebtMinor,debt)))
            Text("The return stays linked to the original receipt. Debt reduction and cash refund are separate saved events.")
            OperationsCheck(confirmed,{confirmed=it},if(cash>0)"I checked the goods and am paying this actual cash refund." else "I checked the goods. No cash is being refunded.")
        }
    }
}
