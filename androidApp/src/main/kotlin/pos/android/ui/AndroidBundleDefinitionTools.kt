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

/** Keep the reviewed unit meaning and prices stable until the definition commits. */
internal fun PosRepository.saveAndroidReviewedBundle(tenantId: String, bundleId: String, terms: BundleTerms,
    expectedVersion: Long, reason: String, operation: String): BundleDefinition = featureWrite(tenantId, StaffPermission.MANAGE_STOCK) {
    // Let the repository replay an already committed request before checking today's catalogue.
    val replay = featureQuery("SELECT bundle_id FROM bundle_versions WHERE tenant_id=? AND id=?", tenantId, operation) { it.getString(1) }.singleOrNull()
    if (replay == null) {
        val goods = products(tenantId, true).associateBy { it.id }
        val packs = sellingUnits(tenantId, includeArchived = true).associateBy { it.id }
        terms.components.forEach { c ->
            val item = requireNotNull(goods[c.productId]) { "A component is unavailable. Review again." }
            val pack = c.sellingUnitId?.let { requireNotNull(packs[it]) { "A selling pack is unavailable." } }
            val current = BundleComponent(item.id, pack?.id, c.quantity, if (pack == null) item.quantityPrecision else 0,
                item.name, item.unit, item.quantityPrecision, pack?.name ?: item.unit, pack?.baseUnitsPerUnit ?: 1, pack?.priceMinor ?: item.priceMinor)
            require(current == c && (!terms.active || !item.archived && pack?.archived != true)) {
                "A component's name, price, unit or availability changed. Review the bundle again."
            }
        }
    }
    saveBundle(tenantId, bundleId, terms.name, terms.active, terms.fixedPriceMinor,
        terms.components.map { BundleComponentInput(it.productId, it.sellingUnitId, it.quantity) }, expectedVersion, reason, operation)
}

@Composable
internal fun AndroidBundleEditor(repo: PosRepository, tenantId: String, previous: BundleDefinition?, dismiss: () -> Unit, saved: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val loaded = operationsLoad(repo, tenantId, revision) {
        repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { repo.products(tenantId, true) to repo.sellingUnits(tenantId, includeArchived = true) }
    }
    var name by rememberSaveable { mutableStateOf(previous?.terms?.name.orEmpty()) }
    var active by rememberSaveable { mutableStateOf(previous?.terms?.active ?: true) }
    var fixed by rememberSaveable { mutableStateOf(previous?.terms?.fixedPriceMinor != null) }
    var price by rememberSaveable { mutableStateOf(previous?.terms?.fixedPriceMinor?.let { java.math.BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()) }
    var reason by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(previous?.terms?.components?.map { BundleComponentInput(it.productId, it.sellingUnitId, it.quantity) }.orEmpty()) }
    var quantities by remember { mutableStateOf(previous?.terms?.components?.associate { it.key to quantityLabel(it.quantity.toLong(), it.quantityPrecision) }.orEmpty()) }
    var reviewed by remember { mutableStateOf<BundleTerms?>(null) }
    val id = rememberSaveable { previous?.id ?: UUID.randomUUID().toString() }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    fun componentKey(productId: String, unitId: String?) = unitId?.let { "$productId~$it" } ?: productId
    OperationsDialog(if (previous == null) "New bundle" else "Edit bundle", dismiss, if (reviewed == null) "Review bundle definition" else "Save bundle", action = {
        if (reviewed == null) {
            val data = requireNotNull(loaded?.getOrThrow()) { "Wait for goods to load." }
            val components = chosen.map { input ->
                val item = data.first.single { it.id == input.productId }
                val pack = input.sellingUnitId?.let { unitId -> data.second.single { it.id == unitId } }
                val precision = if (pack == null) item.quantityPrecision else 0
                val quantity = requireNotNull(parseQuantity(quantities[componentKey(item.id, pack?.id)].orEmpty(), precision)) { "Enter an exact quantity for ${item.name}." }.scaledUnits
                require(quantity in 1..Int.MAX_VALUE.toLong()) { "Enter a positive supported component quantity." }
                BundleComponent(item.id, pack?.id, quantity.toInt(), precision, item.name, item.unit, item.quantityPrecision,
                    pack?.name ?: item.unit, pack?.baseUnitsPerUnit ?: 1, pack?.priceMinor ?: item.priceMinor)
            }
            require(name.trim().isNotEmpty() && components.isNotEmpty()) { "Enter a name and choose at least one component." }
            require(reason.trim().length in 3..250) { "Enter a reason from 3 to 250 characters." }
            val amount = if (fixed) requireNotNull(parseNaira(price)) { "Enter an exact bundle price." } else null
            val normal = components.fold(0L) { total, c -> Math.addExact(total, Quantity(c.quantity.toLong(), c.quantityPrecision).lineTotalMinor(c.priceAtDefinitionMinor)) }
            require(amount == null || amount <= normal) { "The bundle price cannot exceed current component prices." }
            reviewed = BundleTerms(name.trim(), active, amount, components)
        } else {
            val terms = requireNotNull(reviewed)
            withContext(Dispatchers.IO) { repo.saveAndroidReviewedBundle(tenantId, id, terms, previous?.version ?: 0, reason.trim(), operation) }
            saved()
        }
    }) {
        val checked = reviewed
        if (checked != null) {
            Text(checked.name, style = MaterialTheme.typography.titleMedium)
            Text("Revision ${previous?.version ?: 0} → ${(previous?.version ?: 0) + 1} · ${if (checked.active) "Active" else "Inactive"}")
            checked.components.forEach { c ->
                Text("${quantityLabel(c.quantity.toLong(), c.quantityPrecision)} ${c.sellingUnit} · ${c.productName}")
                if (c.sellingUnitId != null) Text("1 ${c.sellingUnit} = ${c.baseUnitsPerUnit} ${c.baseUnit}", style = MaterialTheme.typography.bodySmall)
            }
            LabelValueRow("Price per bundle", checked.fixedPriceMinor?.let(::money) ?: "Current component prices")
            Text("Reason: ${reason.trim()}")
            Text("Saving keeps prior definitions and completed sales. No stock or cash moves until a sale is saved.")
            TextButton({ reviewed = null; revision++ }) { Text("Change details or reload goods") }
        } else {
            OperationsLoadState(loaded, "bundle goods", { revision++ })
            PosTextField(name, { name = it }, "Bundle name")
            OperationsCheck(active, { active = it }, "Active for new sales")
            OperationsCheck(fixed, { fixed = it }, "Use a fixed bundle price")
            if (fixed) PosTextField(price, { price = it }, "Price per bundle (₦)")
            Text("Choose goods and a base unit or selling pack. Pack quantities are whole packs; measured base quantities retain their decimal places.")
            chosen.forEach { input ->
                val item = loaded?.getOrNull()?.first?.singleOrNull { it.id == input.productId }
                val pack = loaded?.getOrNull()?.second?.singleOrNull { it.id == input.sellingUnitId }
                val key = componentKey(input.productId, input.sellingUnitId)
                PosTextField(quantities[key].orEmpty(), { quantities = quantities + (key to it) }, "${item?.name ?: input.productId} · ${pack?.name ?: item?.unit.orEmpty()}")
                if (pack != null) Text("1 ${pack.name} = ${pack.baseUnitsPerUnit} ${pack.baseUnit}")
                TextButton({ chosen = chosen.filterNot { componentKey(it.productId, it.sellingUnitId) == key }; quantities = quantities - key }) { Text("Remove component") }
            }
            PosTextField(search, { search = it }, "Find component goods")
            val matches = loaded?.getOrNull()?.first.orEmpty().filter { !it.archived && it.name.contains(search, true) }
            matches.take(12).forEach { item ->
                TextButton({
                    val key = item.id
                    if (chosen.none { componentKey(it.productId, it.sellingUnitId) == key }) { chosen = chosen + BundleComponentInput(item.id, null, 1); quantities = quantities + (key to "1") }
                }, Modifier.heightIn(min = 48.dp)) { Text("Add ${item.name} · ${item.unit}") }
                loaded?.getOrNull()?.second.orEmpty().filter { it.productId == item.id && !it.archived }.forEach { pack ->
                    TextButton({
                        val key = componentKey(item.id, pack.id)
                        if (chosen.none { componentKey(it.productId, it.sellingUnitId) == key }) { chosen = chosen + BundleComponentInput(item.id, pack.id, 1); quantities = quantities + (key to "1") }
                    }, Modifier.heightIn(min = 48.dp)) { Text("Add ${item.name} · ${pack.name} (${pack.baseUnitsPerUnit} ${item.unit})") }
                }
            }
            if (matches.size > 12) Text("Showing 12 matching goods. Narrow the search to find others.")
            PosTextField(reason, { reason = it }, "Reason for this revision")
        }
    }
}

@Composable
internal fun AndroidBundleHistory(repo: PosRepository, tenantId: String, bundle: BundleDefinition, dismiss: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.bundleHistory(tenantId, bundle.id) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Bundle definition history") }, text = {
        androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { OperationsLoadState(loaded, "bundle history", { revision++ }) }
            loaded?.getOrNull()?.reversed()?.forEach { entry -> item {
                Text("${entry.terms.name} · Revision ${entry.version}", style = MaterialTheme.typography.titleMedium)
                Text("${entry.createdAt} · ${if (entry.terms.active) "Active" else "Inactive"}")
                LabelValueRow("Price", entry.terms.fixedPriceMinor?.let(::money) ?: "Current component prices")
                entry.terms.components.forEach { c -> Text("${quantityLabel(c.quantity.toLong(), c.quantityPrecision)} ${c.sellingUnit} · ${c.productName}") }
                Text(entry.reason); HorizontalDivider()
            } }
        }
    }, confirmButton = { TextButton(dismiss) { Text("Close") } })
}
