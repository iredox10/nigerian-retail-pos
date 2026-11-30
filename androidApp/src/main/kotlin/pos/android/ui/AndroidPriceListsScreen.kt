package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pos.data.*
import pos.domain.*
import pos.ui.components.*
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Stock subsection using the existing Carbon-derived table/detail reference lock. */
@Composable
fun AndroidPriceListsScreen(repo:PosRepository,tenantId:String,onChanged:()->Unit) {
    var revision by remember(tenantId) {mutableIntStateOf(0)}
    var editing by remember(tenantId) {mutableStateOf(false)}
    var selected by remember(tenantId) {mutableStateOf<PriceList?>(null)}
    var history by remember(tenantId) {mutableStateOf<PriceList?>(null)}
    var search by remember(tenantId) {mutableStateOf("")}
    var message by remember(tenantId) {mutableStateOf<String?>(null)}
    val loadState=operationsLoad(repo,tenantId,revision) {repo.priceLists(tenantId)}
    val loaded=loadState ?: Result.success(emptyList())
    val lists=loaded.getOrDefault(emptyList()).filter {it.details.name.contains(search,true) || it.details.kind.label.contains(search,true)}
    LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        item(key="price-lists-heading") {SectionHeader("Price lists","Retail, wholesale and customer quantity prices · Apply explicitly when selling",Modifier.fillMaxWidth())}
        item(key="price-lists-create") {PosButton("New price list",{selected=null;editing=true},enabled=loadState?.isSuccess==true)}
        item(key="price-lists-explanation") {InlineNotice("Normal prices stay unchanged","List prices can match or reduce normal prices. To charge more, raise the normal selling price first. No price list is applied automatically.",NoticeTone.Info)}
        item(key="price-lists-load") {OperationsLoadState(loadState,"price lists",{revision++})}
        message?.let {item(key="price-lists-saved") {InlineNotice(it,tone=NoticeTone.Success)}}
        item(key="price-lists-search") {PosTextField(search,{search=it},"Find a price list",hint="Name or retail, wholesale, customer")}
        if(lists.isEmpty() && loadState?.isSuccess==true) item {EmptyState("No matching price lists","Create a list, choose goods and add the quantity needed for each price.")}
        items(lists,key={it.id}) {list ->Surface(shape=MaterialTheme.shapes.medium) {Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(list.details.name,Modifier.fillMaxWidth(),style=MaterialTheme.typography.titleLarge)
                StatusPill(if(list.details.archived) "Archived" else list.details.kind.label,NoticeTone.Neutral)
                NeutralButton("Edit list",{selected=list;editing=true},modifier=Modifier.heightIn(min=48.dp))
                NeutralButton("History",{history=list},modifier=Modifier.heightIn(min=48.dp))
            }
            Text("${list.details.tiers.size} quantity price(s) · Revision ${list.version} · ${list.updatedAt}",style=MaterialTheme.typography.bodySmall)
            list.details.customerId?.let {Text("Customer account: $it",style=MaterialTheme.typography.bodySmall)}
        }}}
    }
    if(editing) PriceListEditor(repo,tenantId,selected,{editing=false}) {saved ->message="${saved.details.name} saved. Existing sales retain their original prices.";editing=false;revision++;onChanged()}
    history?.let {list ->
        val values=operationsLoad(repo,tenantId,list.id to revision) {repo.priceListHistory(tenantId,list.id)}
        AlertDialog(onDismissRequest={history=null},title={Text("${list.details.name} history")},text={Column(Modifier.heightIn(max=520.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            OperationsLoadState(values,"price-list history",{revision++})
            values?.getOrNull().orEmpty().asReversed().forEach {event ->
                Text("Revision ${event.version} · ${event.createdAt}",style=MaterialTheme.typography.titleMedium)
                Text(event.reason);Text("${event.current.name} · ${event.current.kind.label} · ${event.current.tiers.size} price(s)${if(event.current.archived) " · Archived" else ""}",style=MaterialTheme.typography.bodySmall)
                HorizontalDivider()
            }
        }},confirmButton={TextButton({history=null}) {Text("Close")}})
    }
}

@Composable
private fun PriceListEditor(repo:PosRepository,tenantId:String,initial:PriceList?,onDismiss:()->Unit,onSaved:(PriceList)->Unit) {
    val existing=remember {initial}
    var reload by remember {mutableIntStateOf(0)}
    val loadState=operationsLoad(repo,tenantId,reload) {Triple(repo.products(tenantId,true),repo.sellingUnits(tenantId,includeArchived=true),repo.customers(tenantId))}
    val loaded=loadState ?: Result.failure(IllegalStateException("Wait for local goods to load."))
    var catalogue by remember(reload) {mutableStateOf<Triple<List<Product>,List<SellingUnit>,List<Customer>>?>(null)}
    LaunchedEffect(reload,loadState) {if(catalogue==null && loadState?.isSuccess==true)catalogue=loadState.getOrThrow()}
    val goods=catalogue?.first.orEmpty()
    val units=catalogue?.second.orEmpty()
    val customers=catalogue?.third.orEmpty()
    var name by remember {mutableStateOf(existing?.details?.name.orEmpty())}
    var kind by remember {mutableStateOf(existing?.details?.kind ?: PriceListKind.WHOLESALE)}
    var customerId by remember {mutableStateOf(existing?.details?.customerId)}
    var archived by remember {mutableStateOf(existing?.details?.archived ?: false)}
    val tiers=remember {mutableStateListOf<PriceListTier>().also {it.addAll(existing?.details?.tiers.orEmpty())}}
    var productId by remember {mutableStateOf<String?>(null)}
    var unitId by remember {mutableStateOf<String?>(null)}
    var itemMenu by remember {mutableStateOf(false)}
    var unitMenu by remember {mutableStateOf(false)}
    var customerMenu by remember {mutableStateOf(false)}
    var quantity by remember(productId,unitId) {mutableStateOf("")}
    var price by remember(productId,unitId) {mutableStateOf("")}
    var itemSearch by remember {mutableStateOf("")}
    var reason by remember {mutableStateOf(if(existing==null) "Initial price-list setup" else "")}
    var error by remember {mutableStateOf<String?>(null)}
    val operation=remember(name,kind,customerId,archived,tiers.toList(),reason) {UUID.randomUUID().toString()}
    val listId=remember {existing?.id ?: UUID.randomUUID().toString()}
    val product=goods.find {it.id==productId}
    val unit=units.find {it.id==unitId && it.productId==productId}
    val precision=if(unit==null) product?.quantityPrecision ?: 0 else 0
    fun tierLabel(tier:PriceListTier):String {
        val item=goods.find {it.id==tier.productId};val pack=units.find {it.id==tier.sellingUnitId}
        return "${item?.name ?: tier.productId} · from ${tier.minimumLabel} ${pack?.name ?: item?.unit ?: "saved unit"} · ${money(tier.unitPriceMinor)} each"
    }
    var reviewed by remember(name,kind,customerId,archived,tiers.toList(),reason,reload) {mutableStateOf(false)}
    OperationsDialog(if(existing==null) "New price list" else "Edit price list",onDismiss,if(reviewed) "Save price list" else "Review price list",action={
        loaded.getOrThrow()
        requireNotNull(catalogue) {"Wait for local goods to load."}
        val details=PriceListDetails(name.trim(),kind,if(kind==PriceListKind.CUSTOMER) customerId else null,tiers.toList(),archived)
        require(reason.trim().length in 3..250) {"Explain this revision in 3–250 characters."}
        if(!reviewed) reviewed=true else {
            val saved=withContext(Dispatchers.IO) {synchronized(repo) {
                requirePricingUnits(repo,tenantId,goods,units,details.tiers.map {it.productId to it.sellingUnitId})
                repo.savePriceList(tenantId,listId,details,existing?.version ?: 0,reason.trim(),operation)
            }}
            onSaved(saved)
        }
    }) {
        OperationsLoadState(loadState,"goods",{reload++})
        if(loadState?.isSuccess==true) TextButton({reload++}) {Text("Reload goods and reset review")}
        Text("List prices reduce or match normal prices. Larger quantity breaks must have the same or a lower unit price. Completed sales keep their saved list revision.",style=MaterialTheme.typography.bodySmall)
        PosTextField(name,{name=it},"List name")
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {PriceListKind.entries.forEach {option ->FilterChip(kind==option,{kind=option;if(option!=PriceListKind.CUSTOMER) customerId=null},label={Text(option.label)})}}
        if(kind==PriceListKind.CUSTOMER) Box {
            NeutralButton(customers.find {it.id==customerId}?.name ?: "Choose customer",{customerMenu=true},modifier=Modifier.heightIn(min=48.dp))
            DropdownMenu(customerMenu,{customerMenu=false},modifier=Modifier.heightIn(max=280.dp)) {customers.forEach {customer ->DropdownMenuItem(text={Text(customer.name)},onClick={customerId=customer.id;customerMenu=false})}}
        }
        if(existing!=null) OperationsCheck(archived,{archived=it},"Archive list · Clear to restore for new sales")
        HorizontalDivider();Text("Add a quantity price",style=MaterialTheme.typography.titleMedium)
        PosTextField(itemSearch,{itemSearch=it},"Find goods",hint="Name or barcode")
        Box {NeutralButton(product?.name ?: "Choose item",{itemMenu=true},modifier=Modifier.heightIn(min=48.dp));DropdownMenu(itemMenu,{itemMenu=false},modifier=Modifier.heightIn(max=250.dp)) {goods.filter {!it.archived && it.matchesCatalogueSearch(itemSearch)}.forEach {item ->DropdownMenuItem(text={Text(item.name)},onClick={productId=item.id;unitId=null;itemMenu=false})}}}
        product?.let {item ->
            Box {NeutralButton("Selling unit: ${unit?.name ?: item.unit}",{unitMenu=true},modifier=Modifier.heightIn(min=48.dp));DropdownMenu(unitMenu,{unitMenu=false}) {
                DropdownMenuItem(text={Text(item.unit)},onClick={unitId=null;unitMenu=false})
                units.filter {it.productId==item.id && !it.archived}.forEach {pack ->DropdownMenuItem(text={Text(pack.name)},onClick={unitId=pack.id;unitMenu=false})}
            }}
            Text("Normal price: ${money(unit?.priceMinor ?: item.priceMinor)} per ${unit?.name ?: item.unit}",style=MaterialTheme.typography.bodySmall)
            PosTextField(quantity,{quantity=it},"Minimum quantity in ${unit?.name ?: item.unit}",hint="More than zero · up to $precision decimal places")
            PosTextField(price,{price=it},"List price per ${unit?.name ?: item.unit} (₦)")
            NeutralButton("Add quantity price",{
                try {
                    val qty=requireNotNull(parseQuantity(quantity,precision)) {"Enter a valid positive minimum quantity."}.scaledUnits
                    val amount=requireNotNull(parseNaira(price)) {"Enter a non-negative naira price."}
                    require(amount<=(unit?.priceMinor ?: item.priceMinor)) {"List price exceeds the normal price. Raise the normal price first if needed."}
                    val tier=PriceListTier(item.id,unit?.id,Math.toIntExact(qty),precision,amount)
                    require(tiers.none {it.productId==tier.productId && it.sellingUnitId==tier.sellingUnitId && it.minimumQuantity==tier.minimumQuantity}) {"Remove the existing matching quantity threshold before adding its replacement."}
                    PriceListDetails(name.trim().ifBlank {"Draft"},if(kind==PriceListKind.CUSTOMER && customerId==null) PriceListKind.WHOLESALE else kind,customerId,tier.let {tiers.toList()+it},archived)
                    tiers+=tier;quantity="";price="";error=null
                } catch(e:Exception) {error=e.message}
            },modifier=Modifier.heightIn(min=48.dp))
        }
        Text("${tiers.size} quantity price(s)",style=MaterialTheme.typography.titleMedium)
        tiers.toList().forEach {tier ->Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {Text(tierLabel(tier));TextButton({tiers.remove(tier)}) {Text("Remove this quantity price")}}}
        PosTextField(reason,{reason=it},"Reason for this revision")
        error?.let {InlineNotice("Price list not saved",it,NoticeTone.Danger)}
        if(reviewed) InlineNotice("Review these prices", "${tiers.size} quantity prices · ${if(archived) "Archived; unavailable for new sales" else "Active"}. Check goods, units and reason before saving.", NoticeTone.Info)
    }
}
