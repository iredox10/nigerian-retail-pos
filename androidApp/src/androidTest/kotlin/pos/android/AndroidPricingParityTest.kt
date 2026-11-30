package pos.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.*
import pos.data.*
import pos.domain.*
import java.time.LocalDate
import java.time.ZoneId

/** Runs shared pricing transactions through Android SQLite and Android checkout draft helpers. */
@RunWith(AndroidJUnit4::class)
class AndroidPricingParityTest {
    private fun fixture(test:(PosRepository,String)->Unit) {
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        PosRepository(":memory:").use {repo ->test(repo,repo.createTenant("Pricing parity").id)}
    }

    @Test fun explicitMeasuredAndPackPricesKeepDraftPrecisionAndSavedCashStockOnRetry()=fixture {repo,shop ->
        val rice=repo.addProduct(shop,"Rice","kg",1000,10.0,quantityPrecision=3)
        val drink=repo.addProduct(shop,"Drink","bottle",100,60.0)
        val pack=repo.addSellingUnit(shop,drink.id,"carton",12,1200,null)
        val customer=repo.addCustomer(shop,"Ada")
        val shift=repo.openCashShift(shop,100)
        val details=PriceListDetails("Ada bulk prices",PriceListKind.CUSTOMER,customer.id,listOf(
            PriceListTier(rice.id,null,1375,3,901),PriceListTier(drink.id,pack.id,2,0,1000)))
        val saved=repo.savePriceList(shop,"ada",details,0,"Initial agreed prices","list-create")
        assertEquals(saved,repo.savePriceList(shop,"ada",details,0,"Initial agreed prices","list-create"))
        assertTrue(repo.checkoutPriceLists(shop,null).isEmpty())
        val raw=listOf(CartLine(rice,1375),CartLine(drink,2,pack.id,pack.name,pack.priceMinor,pack.baseUnitsPerUnit))
        val quotes=repo.quotePriceList(shop,"ada",raw,customer.id)
        assertEquals(3775L,cartTotal(raw))
        val priced=applySellPriceList(raw,quotes)
        assertEquals(3239L,cartTotal(priced))
        val draft=sellDraftWithPricing(SaleDraft("","bulk-sale","40",customerId=customer.id),priced)
        val decoded=sellDraftLines(draft,listOf(rice,drink),listOf(pack))
        assertEquals(priced,decoded)
        assertEquals(1375L,decoded.first().baseQuantity)
        assertEquals(24L,decoded.last().baseQuantity)
        val payment=reviewSellPayment(draft,decoded,false)
        val sale=repo.checkout(shop,decoded,payment.cashMinor,customer.id,draft.operationId,cashGivenMinor=payment.cashGivenMinor)
        assertEquals(761L,sale.changeMinor)
        val persisted=repo.sales(shop).single()
        assertEquals(sale.totalMinor,persisted.totalMinor)
        assertEquals(sale.cashGivenMinor,persisted.cashGivenMinor)
        val snapshot=repo.exportTenantSnapshot(shop)
        assertEquals(persisted,repo.checkout(shop,decoded,payment.cashMinor,customer.id,draft.operationId,cashGivenMinor=payment.cashGivenMinor))
        assertEquals(snapshot,repo.exportTenantSnapshot(shop))
        assertEquals(3339L,repo.expectedCash(shop,shift.id))
        assertEquals(8625L,repo.products(shop).single {it.id==rice.id}.exactStockScaled)
        assertEquals(36L,repo.products(shop).single {it.id==drink.id}.exactStockScaled)
        val archive=repo.savePriceList(shop,"ada",details.copy(archived=true),1,"Suspend Ada pricing","list-archive")
        assertTrue(repo.checkoutPriceLists(shop,customer.id).isEmpty())
        repo.savePriceList(shop,"ada",details,archive.version,"Restore Ada pricing","list-restore")
        val restored=repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop),"Recovered pricing")
        assertEquals(3,repo.priceListHistory(restored.id,"ada").size)
        assertEquals(persisted.copy(tenantId=restored.id,lines=persisted.lines.map {it.copy(product=it.product.copy(tenantId=restored.id))}),repo.sales(restored.id).single())
        assertEquals(sale.lines.map {it.discountReason},repo.sales(restored.id).single().lines.map {it.discountReason})
    }

    @Test fun staleDeniedAndLateFailureReviewsDoNotWriteHistoryOrFinancialEvents()=fixture {repo,shop ->
        val item=repo.addProduct(shop,"Oil","bottle",1000,5.0)
        val details=PriceListDetails("Wholesale",PriceListKind.WHOLESALE,tiers=listOf(PriceListTier(item.id,null,2,0,900)))
        val before=repo.exportTenantSnapshot(shop)
        repo.setActorProvider {error("Identity no longer active")}
        assertThrows(IllegalStateException::class.java) {repo.savePriceList(shop,"list",details,0,"Wholesale prices","retry-create")}
        repo.setActorProvider(null)
        assertEquals(before,repo.exportTenantSnapshot(shop))
        val saved=repo.savePriceList(shop,"list",details,0,"Wholesale prices","retry-create")
        val line=CartLine(item,2)
        val quoted=repo.quotePriceList(shop,"list",listOf(line),null)
        val changed=repo.savePriceList(shop,"list",details.copy(name="New wholesale"),saved.version,"Change list name","outside-change")
        val unchanged=repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {repo.savePriceList(shop,"list",details.copy(archived=true),saved.version,"Stale archive","stale")}
        assertThrows(IllegalArgumentException::class.java) {repo.checkout(shop,applySellPriceList(listOf(line),quoted),1800,operationId="stale-sale")}
        repo.setPermissionCheck {_,p ->require(p !in setOf(StaffPermission.MANAGE_STOCK,StaffPermission.DISCOUNT,StaffPermission.MANAGE_SETTINGS)) {"Denied"}}
        assertThrows(IllegalArgumentException::class.java) {repo.checkoutPriceLists(shop,null)}
        assertThrows(IllegalArgumentException::class.java) {repo.savePriceList(shop,"list",changed.details.copy(archived=true),changed.version,"Denied archive","denied")}
        assertThrows(IllegalArgumentException::class.java) {repo.saveMinimumPrice(shop,item.id,null,800,0,"Denied minimum","denied-minimum")}
        repo.setPermissionCheck(null)
        assertEquals(unchanged,repo.exportTenantSnapshot(shop))
        assertTrue(repo.sales(shop).isEmpty())
        assertEquals(5L,repo.products(shop).single().exactStockScaled)
        // An open Android editor must retain version zero even if its first policy arrives remotely.
        val initialMinimum=AndroidMinimumPriceEdit(line.copy(quantity=1),null)
        val remoteMinimum=repo.saveMinimumPrice(shop,item.id,null,800,0,"Minimum changed elsewhere","remote-minimum")
        val remoteSnapshot=repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {repo.saveAndroidMinimumPrice(shop,initialMinimum,850,"Old reviewed first policy","old-minimum-review")}
        assertEquals(remoteSnapshot,repo.exportTenantSnapshot(shop))
        // Existing-policy edits also keep their captured revision after a remote replacement.
        val existingMinimum=AndroidMinimumPriceEdit(line.copy(quantity=1),remoteMinimum)
        repo.saveMinimumPrice(shop,item.id,null,700,remoteMinimum.version,"Newer remote minimum","newer-minimum")
        val newerSnapshot=repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {repo.saveAndroidMinimumPrice(shop,existingMinimum,750,"Reviewed before remote edit","stale-existing-minimum")}
        assertEquals(newerSnapshot,repo.exportTenantSnapshot(shop))

    }

    @Test fun measuredPromotionNeverStacksAndArchiveRestoreKeepsSavedRevisionAndUsage()=fixture {repo,shop ->
        val item=repo.addProduct(shop,"Measured rice","kg",1000,10.0,quantityPrecision=3)
        val pack=repo.addSellingUnit(shop,item.id,"bag",2,1900,null)
        val today=LocalDate.now(ZoneId.of("Africa/Lagos"))
        val terms=PromotionTerms("Measured offer",item.id,null,1375,3,today.toString(),today.plusDays(1).toString(),PromotionReduction.FIXED,99,maximumSales=1)
        val promotion=repo.savePromotion(shop,"measured",terms,0,"Agreed measured offer","promo-create")
        assertEquals(promotion,repo.savePromotion(shop,"measured",terms,0,"Agreed measured offer","promo-create"))
        val raw=CartLine(item,1375)
        assertTrue(repo.quotePromotions(shop,listOf(raw.copy(quantity=1374),CartLine(item,1,pack.id,pack.name,pack.priceMinor,pack.baseUnitsPerUnit))).isEmpty())
        val quote=repo.quotePromotions(shop,listOf(raw)).single()
        val promoted=raw.copy(discountPerUnitMinor=quote.discount.amountMinor,discountReason=quote.discount.reason)
        val basket=BasketDiscount("fixed",1,"Extra reduction")
        val before=repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {repo.checkout(shop,allocateBasketDiscount(listOf(promoted),basket),1238,operationId="stack",basketDiscount=basket)}
        assertEquals(before,repo.exportTenantSnapshot(shop))
        val draft=sellDraftWithPricing(SaleDraft("","promo-sale","13"),listOf(promoted))
        val lines=sellDraftLines(draft,listOf(item),listOf(pack))
        val sale=repo.checkout(shop,lines,1239,operationId=draft.operationId,cashGivenMinor=1300)
        val persisted=repo.sales(shop).single()
        assertEquals(sale.totalMinor,persisted.totalMinor)
        assertEquals(sale.cashGivenMinor,persisted.cashGivenMinor)
        val savedSnapshot=repo.exportTenantSnapshot(shop)
        assertEquals(persisted,repo.checkout(shop,lines,1239,operationId=draft.operationId,cashGivenMinor=1300))
        assertEquals(savedSnapshot,repo.exportTenantSnapshot(shop))
        assertEquals(1L,repo.promotions(shop).single().sales)
        assertTrue(repo.quotePromotions(shop,listOf(raw)).isEmpty())
        val archived=repo.savePromotion(shop,"measured",terms.copy(archived=true),1,"Stop promotion","promo-archive")
        repo.savePromotion(shop,"measured",terms.copy(maximumSales=2),archived.version,"Restore with two sales","promo-restore")
        val restored=repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop),"Recovered offers")
        assertEquals(3,repo.promotionHistory(restored.id,"measured").size)
        assertEquals(1L,repo.promotions(restored.id).single().sales)
        assertEquals(1239L,repo.sales(restored.id).single().totalMinor)
        assertEquals(persisted.copy(tenantId=restored.id,lines=persisted.lines.map {it.copy(product=it.product.copy(tenantId=restored.id))}),repo.sales(restored.id).single())
        assertEquals(1L,PromotionSource.decode(repo.sales(restored.id).single().lines.single().discountReason!!)!!.version)
    }

    @Test fun minimumRoundsMeasuredKoboUpAndFrozenUnitsRejectChangesWithoutLosingSavedSales()=fixture {repo,shop ->
        val rice=repo.addProduct(shop,"Rice","kg",1000,5.0,quantityPrecision=3)
        val pack=repo.addSellingUnit(shop,rice.id,"bag",2,2000,null)
        val floor=repo.saveMinimumPrice(shop,rice.id,null,900,0,"Measured minimum","floor")
        assertEquals(floor,repo.saveMinimumPrice(shop,rice.id,null,900,0,"Measured minimum","floor"))
        val before=repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {repo.checkout(shop,listOf(CartLine(rice,1,discountPerUnitMinor=900,discountReason="Tiny price")),0,operationId="tiny")}
        assertEquals(before,repo.exportTenantSnapshot(shop))
        val line=CartLine(rice,1375,discountPerUnitMinor=99,discountReason="Agreed price within minimum")
        requirePricingLines(repo,shop,listOf(line))
        val sale=repo.checkout(shop,listOf(line),1239,operationId="floor-sale")
        val snapshot=repo.exportTenantSnapshot(shop)
        assertEquals("1238",snapshot.tables.getValue("sale_minimum_price_checks").single()["required_minor"])
        // Stock can change while editing; price/unit meaning cannot.
        requirePricingUnits(repo,shop,listOf(rice),listOf(pack),listOf(rice.id to pack.id))
        repo.archiveSellingUnit(shop,pack.id,true)
        assertThrows(IllegalArgumentException::class.java) {requirePricingUnits(repo,shop,listOf(rice),listOf(pack),listOf(rice.id to pack.id))}
        repo.updateProduct(shop,rice.id,"New rice",rice.unit,1200,null,"price-change")
        assertThrows(IllegalArgumentException::class.java) {requirePricingLines(repo,shop,listOf(line))}
        repo.saveMinimumPrice(shop,rice.id,null,null,1,"Remove old minimum","remove-floor")
        repo.saveMinimumPrice(shop,rice.id,null,950,2,"Restore new minimum","restore-floor")
        val restored=repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop),"Recovered floors")
        assertEquals(3,repo.minimumPriceHistory(restored.id,rice.id,null).size)
        assertEquals(sale.totalMinor,repo.sales(restored.id).single().totalMinor)
        assertEquals("1",repo.exportTenantSnapshot(restored.id).tables.getValue("sale_minimum_price_checks").single()["policy_version"])
    }
}
