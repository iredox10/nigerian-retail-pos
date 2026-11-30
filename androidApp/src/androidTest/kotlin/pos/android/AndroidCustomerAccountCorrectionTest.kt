package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.data.*
import pos.domain.*

/** Native SQLite exercises the same financial rules used by the Android review dialogs. */
@RunWith(AndroidJUnit4::class)
class AndroidCustomerAccountCorrectionTest {
    private fun fixture(work:(PosRepository,String)->Unit) {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use {r ->work(r,r.createTenant("Native account corrections").id)}
    }
    @Test fun receiptAssignmentCorrectionAndDebtAdjustmentRetainCashAndHistory()=fixture {r,t ->
        val c=r.addCustomer(t,"Amina");val p=r.addProduct(t,"Soap","piece",100,20.0)
        val shift=r.openCashShift(t,1000)
        val first=r.checkout(t,listOf(CartLine(p,5)),0,c.id,"first")
        val second=r.checkout(t,listOf(CartLine(p,5)),0,c.id,"second")
        r.recordRepayment(t,c.id,300,"payment")
        val payment=r.repayments(t,c.id).single()
        assertThrows(IllegalArgumentException::class.java) {r.reviewDebtAdjustment(t,first.id,100)}
        val assignment=r.allocateRepayment(t,payment.id,first.id,300,"assignment")
        assertEquals(assignment,r.allocateRepayment(t,payment.id,first.id,300,"assignment"))
        val reversal=r.reverseRepaymentAllocation(t,assignment.id,"Wrong receipt selected","undo")
        assertEquals(reversal,r.reverseRepaymentAllocation(t,assignment.id,"Wrong receipt selected","undo"))
        r.allocateRepayment(t,payment.id,second.id,300,"corrected")
        val review=r.reviewDebtAdjustment(t,first.id,100)
        val adjustment=r.saveDebtAdjustment(t,review,"Customer unable to repay","writeoff")
        assertEquals(adjustment,r.saveDebtAdjustment(t,review,"Customer unable to repay","writeoff"))
        assertEquals(600L,r.customers(t).single().balanceMinor)
        assertThrows(IllegalArgumentException::class.java) {r.creditReturnAllowance(t,first.id)}
        val restored=r.reviewDebtAdjustment(t,first.id,100,adjustment.id)
        r.saveDebtAdjustment(t,restored,"Customer agreed to repay","restore")
        assertEquals(700L,r.customers(t).single().balanceMinor)
        assertEquals(1300L,r.expectedCash(t,shift.id));assertEquals(10L,r.products(t).single().exactStockScaled)
        assertEquals(2,r.repaymentAllocations(t,c.id,true).size);assertEquals(1,r.allocationReversals(t,c.id).size)
        assertEquals(2,r.debtAdjustments(t,c.id).size)
        val stale=r.reviewDebtAdjustment(t,first.id,100)
        r.recordRepayment(t,c.id,100,"later-payment")
        val before=r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) {r.saveDebtAdjustment(t,stale,"Stale reviewed balance","stale")}
        assertEquals(before,r.exportTenantSnapshot(t))
        r.setPermissionCheck {_,permission ->require(permission!=StaffPermission.MANAGE_STAFF)}
        assertThrows(IllegalArgumentException::class.java) {r.reviewDebtAdjustment(t,first.id,100)}
        r.setPermissionCheck {_,permission ->require(permission!=StaffPermission.MANAGE_CUSTOMERS)}
        assertThrows(IllegalArgumentException::class.java) {r.reverseRepaymentAllocation(t,"corrected","Authority removed","denied")}
        r.setPermissionCheck(null)
        assertEquals(before,r.exportTenantSnapshot(t))
    }
    @Test fun measuredPartialCreditReturnsConserveOriginalValueDebtCashAndStock()=fixture {r,t ->
        val c=r.addCustomer(t,"Bisi");val p=r.addProduct(t,"Rice","kg",1001,5.0,quantityPrecision=3)
        val discount=BasketDiscount("fixed",1,"Agreed rounded total")
        val sale=r.checkout(t,allocateBasketDiscount(listOf(CartLine(p,1000)),discount),300,c.id,"measured-sale",basketDiscount=discount)
        val shift=r.openCashShift(t,300)
        val initial=r.creditReturnAllowance(t,sale.id)
        val first=r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 125),true,"Part returned","partial",initial)
        assertEquals(first,r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 125),true,"Part returned","partial",initial))
        val before=r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) {r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 375),true,"Stale allowance","stale",initial)}
        assertEquals(before,r.exportTenantSnapshot(t))
        r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 375),true,"Second portion returned","portion",r.creditReturnAllowance(t,sale.id))
        r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 500),true,"Remaining portion returned","last",r.creditReturnAllowance(t,sale.id))
        val returns=r.saleReturns(t,sale.id)
        assertEquals(1000L,returns.sumOf {it.returnedValueMinor});assertEquals(700L,returns.sumOf {it.creditReductionMinor});assertEquals(300L,returns.sumOf {it.refundMinor})
        assertEquals(0L,r.customers(t).single().balanceMinor);assertEquals(5000L,r.products(t).single().exactStockScaled)
        assertEquals(0L,r.expectedCash(t,shift.id));assertEquals(700L,r.sales(t).single().creditMinor)
        assertEquals(3,r.creditReturnReductions(t,c.id).size)
    }
    @Test fun repaidCreditRequiresAssignmentAndRefundFundingCannotBeReused()=fixture {r,t ->
        val c=r.addCustomer(t,"Chidi");val p=r.addProduct(t,"Milk","tin",100,20.0)
        val sale=r.checkout(t,listOf(CartLine(p,10)),200,c.id,"sale")
        val shift=r.openCashShift(t,1000)
        r.recordRepayment(t,c.id,400,"payment")
        val payment=r.repayments(t,c.id).single()
        assertThrows(IllegalArgumentException::class.java) {r.creditReturnAllowance(t,sale.id)}
        r.allocateRepayment(t,payment.id,sale.id,400,"assignment")
        val allowance=r.creditReturnAllowance(t,sale.id)
        r.setPermissionCheck {_,permission ->require(permission!=StaffPermission.RETURN_SALE)}
        assertThrows(IllegalArgumentException::class.java) {r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 10),true,"All returned","denied",allowance)}
        r.setPermissionCheck(null)
        val returned=r.returnCreditItemsReviewed(t,sale.id,mapOf(p.id to 10),true,"All returned","returned",allowance)
        assertEquals(400L,returned.creditReductionMinor);assertEquals(600L,returned.refundMinor)
        val before=r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) {r.reverseRepaymentAllocation(t,"assignment","Reassign refunded money","undo")}
        assertEquals(before,r.exportTenantSnapshot(t));assertEquals(800L,r.expectedCash(t,shift.id))
    }
    @Test fun packExchangePreservesOriginalUnitAndRejectsStaleReplacementOrDeniedSave()=fixture {r,t ->
        val p=r.addProduct(t,"Malt","bottle",100,24.0)
        val pack=r.addSellingUnit(t,p.id,"six pack",6,600)
        val replacement=r.addProduct(t,"Juice","bottle",900,3.0)
        val shift=r.openCashShift(t,0)
        val original=r.checkout(t,listOf(CartLine(p,2,pack.id,pack.name,pack.priceMinor,6)),1200,operationId="sale")
        val key=original.lines.single().key
        val review=r.reviewCashExchange(t,original.id,mapOf(key to 1),listOf(CartLine(replacement,1)),true,"Customer chose juice")
        assertEquals(300L,review.cashToCollectMinor)
        r.setPermissionCheck {_,permission ->require(permission!=StaffPermission.SELL)}
        assertThrows(IllegalArgumentException::class.java) {r.saveCashExchange(t,review,"denied")}
        r.setPermissionCheck(null)
        val saved=r.saveCashExchange(t,review,"exchange")
        assertEquals(saved,r.saveCashExchange(t,review,"exchange"))
        assertEquals(1500L,r.expectedCash(t,shift.id));assertEquals(18L,r.products(t).single {it.id==p.id}.exactStockScaled)
        assertEquals(1,r.returnableQuantities(t,original.id).getValue(key))
        val replacementSale=r.sales(t).single {it.id==saved.replacementReceiptId}
        assertEquals(600L,replacementSale.exchange!!.amountMinor);assertEquals(300L,replacementSale.cashMinor)
        val stale=r.reviewCashExchange(t,original.id,mapOf(key to 1),listOf(CartLine(r.products(t).single {it.id==replacement.id},1)),false,"Second exchange")
        r.checkout(t,listOf(CartLine(r.products(t).single {it.id==replacement.id},1)),900,operationId="stock-moved")
        val before=r.exportTenantSnapshot(t)
        assertThrows(IllegalArgumentException::class.java) {r.saveCashExchange(t,stale,"stale")}
        assertEquals(before,r.exportTenantSnapshot(t))
    }
}
