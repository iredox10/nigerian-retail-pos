package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pos.data.*
import pos.domain.*
import pos.ui.components.*

/** Captured when opening the editor, including an explicitly absent first policy. */
internal data class AndroidMinimumPriceEdit(val line:CartLine,val policy:MinimumPricePolicy?)

internal fun PosRepository.saveAndroidMinimumPrice(tenantId:String,baseline:AndroidMinimumPriceEdit,amount:Long?,reason:String,operationId:String):MinimumPricePolicy=synchronized(this) {
    requirePricingLines(this,tenantId,listOf(baseline.line))
    saveMinimumPrice(tenantId,baseline.line.product.id,baseline.line.sellingUnitId,amount,baseline.policy?.version ?: 0,reason,operationId)
}

/** A failed/background reload cannot replace an already displayed review. Only a new explicit key can. */
@Composable
private fun <T> frozenPricingLoad(key:Any?,loaded:Result<T>?):T? {
    var frozen by remember(key) {mutableStateOf<T?>(null)}
    LaunchedEffect(key,loaded) {if(frozen==null && loaded?.isSuccess==true)frozen=loaded.getOrThrow()}
    return frozen
}

/** Only price/unit identity is frozen; another local sale may change available stock. */
internal fun requirePricingUnits(repo: PosRepository, tenantId: String, products: List<Product>, units: List<SellingUnit>, selected: List<Pair<String, String?>>) {
    val freshProducts=repo.products(tenantId,true).associateBy {it.id}
    val freshUnits=repo.sellingUnits(tenantId,includeArchived=true).associateBy {it.id}
    selected.distinct().forEach {(productId,unitId) ->
        val before=requireNotNull(products.singleOrNull {it.id==productId}) {"Saved goods are unavailable. Close and reload this review."}
        val after=requireNotNull(freshProducts[productId]) {"Goods are unavailable. Close and reload this review."}
        require(before.name==after.name && before.unit==after.unit && before.priceMinor==after.priceMinor && before.quantityPrecision==after.quantityPrecision && before.archived==after.archived) {"Goods or prices changed. Close and reload this review."}
        if(unitId!=null) {
            val old=requireNotNull(units.singleOrNull {it.id==unitId && it.productId==productId}) {"Saved selling unit is unavailable. Close and reload this review."}
            val current=requireNotNull(freshUnits[unitId]) {"Selling unit is unavailable. Close and reload this review."}
            require(old.productId==current.productId && old.name==current.name && old.baseUnit==current.baseUnit && old.baseUnitsPerUnit==current.baseUnitsPerUnit && old.priceMinor==current.priceMinor && old.archived==current.archived) {"Selling unit changed. Close and reload this review."}
        }
    }
}

internal fun requirePricingLines(repo:PosRepository,tenantId:String,lines:List<CartLine>) {
    val products=repo.products(tenantId)
    val units=repo.sellingUnits(tenantId)
    lines.forEach {line ->
        val product=requireNotNull(products.singleOrNull {it.id==line.product.id}) {"Goods are unavailable. Review this sale."}
        val unit=line.sellingUnitId?.let {id ->requireNotNull(units.singleOrNull {it.id==id && it.productId==product.id}) {"Selling unit is unavailable. Review this sale."}}
        val current=if(unit==null) CartLine(product,line.quantity) else CartLine(product,line.quantity,unit.id,unit.name,unit.priceMinor,unit.baseUnitsPerUnit)
        require(line.product.name==current.product.name && line.product.unit==current.product.unit && line.product.priceMinor==current.product.priceMinor && line.sellingUnit==current.sellingUnit && line.unitPriceMinor==current.unitPriceMinor && line.baseUnitsPerUnit==current.baseUnitsPerUnit && line.quantityPrecision==current.quantityPrecision) {"Goods, selling unit or prices changed. Review this sale again."}
    }
}

/** Persist only the existing unit-discount provenance; every changed basket needs a fresh allocation. */
internal fun sellDraftWithPricing(draft:SaleDraft,lines:List<CartLine>):SaleDraft = draft.copy(
    cart=lines.joinToString(";") {"${it.key}:${it.quantity}"},
    discounts=lines.filter {it.discountPerUnitMinor>0}.associate {it.key to UnitDiscount(it.unitPriceMinor,it.discountPerUnitMinor,requireNotNull(it.discountReason))},
    basketDiscount=null,basketBasis=null,
)

internal fun applySellPriceList(lines:List<CartLine>,quotes:List<PriceListQuote>):List<CartLine> {
    require(quotes.isNotEmpty() && quotes.map {it.lineKey}.distinct().size==quotes.size) {"Review qualifying prices first."}
    require(quotes.all {quote ->lines.any {it.key==quote.lineKey && it.quantity==quote.quantity && it.unitPriceMinor==quote.catalogueUnitPriceMinor && it.quantityPrecision==quote.tier.quantityPrecision && it.key==quote.tier.key}}) {"The sale changed. Review these prices again."}
    return lines.map {line ->quotes.singleOrNull {it.lineKey==line.key}?.let {quote ->
        val discount=quote.discount()
        line.copy(discountPerUnitMinor=discount?.amountMinor ?: 0,discountReason=discount?.reason,basketDiscountMinor=0)
    } ?: line.copy(basketDiscountMinor=0)}
}

@Composable
internal fun AndroidPriceListSelectionDialog(repo:PosRepository,tenantId:String,lines:List<CartLine>,customerId:String?,apply:(List<PriceListQuote>)->Unit,dismiss:()->Unit) {
    var selected by remember {mutableStateOf<String?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    val lists=operationsLoad(repo,tenantId,customerId to revision) {repo.checkoutPriceLists(tenantId,customerId)}
    val quote=operationsLoad(repo,tenantId,Triple(selected,lines,customerId) to revision) {selected?.let {repo.quotePriceList(tenantId,it,lines,customerId)}.orEmpty()}
    val shownLists=frozenPricingLoad(customerId to revision,lists)
    val shownQuote=frozenPricingLoad(Triple(selected,lines,customerId) to revision,quote)
    OperationsDialog("Review price-list prices",dismiss,"Apply reviewed prices",action={
        val wanted=requireNotNull(shownQuote) {"Wait for reviewed prices to load."}
        require(wanted.isNotEmpty()) {"Choose a list with qualifying quantity prices."}
        val chosen=requireNotNull(shownLists?.singleOrNull {it.id==selected}) {"Reload and choose a price list."}
        require(wanted.all {it.listId==chosen.id && it.listVersion==chosen.version}) {"Price list changed. Reload and review it again."}
        val fresh=withContext(Dispatchers.IO) {synchronized(repo) {
            requirePricingLines(repo,tenantId,lines)
            repo.quotePriceList(tenantId,requireNotNull(selected),lines,customerId).also {require(it==wanted) {"Price list changed. Reload and review these prices again."}}
        }}
        apply(fresh)
    }) {
        Text("Apply only the qualifying prices shown below. This replaces existing item discounts on these lines and removes the basket discount for another review.")
        if(customerId==null) Text("Choose a customer for this sale to see their customer-specific lists.")
        OperationsLoadState(lists,"price lists",{selected=null;revision++})
        TextButton({selected=null;revision++}) {Text("Reload lists and reset review")}
        shownLists.orEmpty().forEach {list ->FilterChip(selected==list.id,{selected=list.id},label={Text("${list.details.name} · ${list.details.kind.label} · v${list.version}")})}
        if(shownLists?.isEmpty()==true)Text("No active matching lists. Add price lists under More.")
        OperationsLoadState(quote,"reviewed prices",{revision++})
        shownQuote.orEmpty().forEach {value ->
            val line=lines.single {it.key==value.lineKey}
            Text("${line.product.name} · ${line.quantityLabel} ${line.sellingUnit}",style=MaterialTheme.typography.titleMedium)
            LabelValueRow("Price per ${line.sellingUnit}","${money(value.catalogueUnitPriceMinor)} → ${money(value.unitPriceMinor)}")
            Text("Qualifies from ${value.tier.minimumLabel} ${line.sellingUnit}")
        }
        if(selected!=null && shownQuote?.isEmpty()==true)Text("No sale lines qualify for this list's quantity prices.")
    }
}

@Composable
internal fun AndroidPromotionSelectionDialog(repo:PosRepository,tenantId:String,line:CartLine,hasBasketDiscount:Boolean,apply:(PromotionQuote)->Unit,dismiss:()->Unit) {
    var selected by remember {mutableStateOf<String?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    val offers=operationsLoad(repo,tenantId,line to revision) {repo.quotePromotions(tenantId,listOf(line))}
    val shownOffers=frozenPricingLoad(line to revision,offers)
    val wanted=shownOffers?.singleOrNull {it.promotion.id==selected}
    OperationsDialog("Choose promotion",dismiss,"Apply reviewed promotion",action={
        require(!hasBasketDiscount) {"Remove the basket discount before applying a promotion."}
        val reviewed=requireNotNull(wanted) {"Choose a qualifying promotion."}
        val fresh=withContext(Dispatchers.IO) {synchronized(repo) {
            requirePricingLines(repo,tenantId,listOf(line))
            repo.quotePromotions(tenantId,listOf(line)).singleOrNull {it.promotion.id==reviewed.promotion.id}.also {
                require(it==reviewed) {"Promotion or usage changed. Reload and review it again."}
            }
        }}
        apply(requireNotNull(fresh))
    }) {
        Text("${line.product.name} · ${line.quantityLabel} ${line.sellingUnit}")
        Text("Local rules use this device's date in Africa/Lagos (WAT). A promotion is never applied automatically.")
        if(hasBasketDiscount)InlineNotice("Basket discount applied","Remove it before applying a promotion. Promotions do not stack with basket discounts.",NoticeTone.Warning)
        OperationsLoadState(offers,"promotions",{selected=null;revision++})
        TextButton({selected=null;revision++}) {Text("Reload promotions and reset review")}
        shownOffers.orEmpty().forEach {offer ->FilterChip(selected==offer.promotion.id,{selected=offer.promotion.id},label={Text(offer.promotion.terms.name)})}
        if(shownOffers?.isEmpty()==true)Text("No promotion qualifies for this item and quantity today.")
        wanted?.let {offer ->
            LabelValueRow("Normal price per ${line.sellingUnit}",money(offer.discount.cataloguePriceMinor))
            LabelValueRow("Customer pays per ${line.sellingUnit}",money(offer.discount.cataloguePriceMinor-offer.discount.amountMinor),emphasized=true)
            Text("${offer.promotion.terms.from} to ${offer.promotion.terms.through} WAT")
            offer.promotion.terms.maximumSales?.let {Text("${offer.sales} of $it sales used")}
            if(line.discountPerUnitMinor>0)Text("Applying this promotion replaces this item's existing discount.")
        }
    }
}

@Composable
internal fun AndroidBasketDiscountDialog(repo:PosRepository,tenantId:String,lines:List<CartLine>,existing:BasketDiscount?,apply:(BasketDiscount?)->Unit,dismiss:()->Unit) {
    val raw=remember(lines) {lines.map {it.copy(basketDiscountMinor=0)}}
    var kind by remember {mutableStateOf(existing?.kind ?: "fixed")}
    var amount by remember {mutableStateOf(existing?.let {java.math.BigDecimal.valueOf(it.value,2).toPlainString()}.orEmpty())}
    var reason by remember {mutableStateOf(existing?.reason.orEmpty())}
    var reviewed by remember(kind,amount,reason,raw) {mutableStateOf<Pair<BasketDiscount,List<CartLine>>?>(null)}
    OperationsDialog("Discount this whole sale",dismiss,if(reviewed==null) "Review basket discount" else "Apply basket discount",action={
        require(raw.none {it.discountReason?.startsWith("@promotion/")==true}) {"Remove item promotions before adding a basket discount."}
        val value=if(kind=="fixed") requireNotNull(parseNaira(amount)) {"Enter a valid naira amount."} else requireNotNull(parseDiscountPercentage(amount)) {"Enter a percentage up to 100."}.basisPoints.toLong()
        val rule=BasketDiscount(kind,value,reason.trim())
        val proposed=rule to allocateBasketDiscount(raw,rule)
        if(reviewed==null)reviewed=proposed else {
            require(reviewed==proposed) {"The sale changed. Review its discount again."}
            withContext(Dispatchers.IO) {synchronized(repo) {repo.featureRead(tenantId,StaffPermission.DISCOUNT) {requirePricingLines(repo,tenantId,raw)}}}
            apply(rule)
        }
    }) {
        Text("Applied after item discounts. Returns refund each item's actual paid amount. Changing goods, units, quantities or prices requires another review.")
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(kind=="fixed",{kind="fixed";amount=""},label={Text("Amount off")})
            FilterChip(kind=="percentage",{kind="percentage";amount=""},label={Text("Percentage off")})
        }
        PosTextField(amount,{amount=it},if(kind=="fixed") "Amount off (₦)" else "Percentage off (%)")
        PosTextField(reason,{reason=it},"Reason for basket discount")
        reviewed?.second?.let {allocated ->
            LabelValueRow("Basket discount",money(allocated.sumOf {it.basketDiscountMinor}))
            allocated.forEach {Text("${it.product.name}: ${money(it.basketDiscountMinor)} off")}
            LabelValueRow("Customer pays",money(cartTotal(allocated)),emphasized=true)
        }
        if(existing!=null)TextButton({apply(null)}) {Text("Remove basket discount")}
    }
}
