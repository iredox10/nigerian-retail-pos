package pos.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

private data class AndroidMatrixRow(val first: String, val second: String?, val sku: String,
    val barcode: String = "", val price: String, val opening: String = "0", val selected: Boolean = true)

@Composable
fun AndroidVariantMatrixScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Product?>(null) }
    var showGoods by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val batches = operationsLoad(repo, tenantId, revision) { repo.variantMatrixBatches(tenantId) }
    val goods = operationsLoad(repo, tenantId, revision) { repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { repo.products(tenantId, true) to repo.productVariants(tenantId) } }
    fun changed(message: String) { revision++; notice = message; onChanged() }
    if (creating) AndroidMatrixCreator(repo, tenantId, { creating = false }) {
        creating = false; showGoods = false; changed("Variant matrix and counted opening stock saved on this device")
    }
    editing?.let { product -> AndroidVariantFamilyEditor(repo, tenantId, product, { editing = null }) {
        editing = null; changed("Family label saved on this device with revision history")
    } }
    LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Variant matrix", "Create separately stocked goods, or update an existing item's family label.") }
        item { PosButton("New variant matrix", { creating = true }, Modifier.fillMaxWidth()) }
        notice?.let { item { InlineNotice(it, tone = NoticeTone.Success) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showGoods, { showGoods = false }, label = { Text("Previous matrices") })
            FilterChip(showGoods, { showGoods = true }, label = { Text("Family labels") })
        } }
        if (showGoods) {
            item { PosTextField(search, { search = it }, "Find goods or family") }
            item { OperationsLoadState(goods, "goods and families", { revision++ }) }
            val data = goods?.getOrNull()
            val matches = data?.first.orEmpty().filter { item -> item.name.contains(search, true) || data?.second?.get(item.id)?.description?.contains(search, true) == true }
            if (goods?.isSuccess == true && matches.isEmpty()) item { EmptyState("No matching goods", "Add goods in Stock or create a variant matrix.") }
            items(matches, key = { it.id }) { product -> OperationsCard {
                Text(product.name, style = MaterialTheme.typography.titleMedium)
                Text(data?.second?.get(product.id)?.description ?: "No family label")
                Text("${product.stockLabel} ${product.unit} · ${if (product.archived) "Archived" else "Active"}")
                PosButton(if (product.archived) "View family history" else "Edit family label", { editing = product }, Modifier.fillMaxWidth())
            } }
        } else {
            item { OperationsLoadState(batches, "previous matrices", { revision++ }) }
            if (batches?.isSuccess == true && batches.getOrNull().orEmpty().isEmpty()) item { EmptyState("No matrices saved", "Each saved batch keeps its option, SKU, price and opening-count history.") }
            items(batches?.getOrNull().orEmpty(), key = { it.id }) { batch -> OperationsCard {
                Text(batch.definition.family, style = MaterialTheme.typography.titleMedium)
                Text("${batch.rows.size} new goods · ${batch.createdAt}")
                Text("Reason: ${batch.reason}")
                TextButton({ expanded = if (expanded == batch.id) null else batch.id }, Modifier.heightIn(min = 48.dp)) { Text(if (expanded == batch.id) "Hide variants" else "View saved variants") }
                if (expanded == batch.id) batch.rows.forEach { row ->
                    Text(variantMatrixLabel(batch.definition, row.values), style = MaterialTheme.typography.titleSmall)
                    Text("SKU ${row.values.sku} · ${money(row.values.priceMinor)} / ${batch.definition.unit}")
                    Text("Opening count ${quantityLabel(row.values.openingScaled, batch.definition.precision)} ${batch.definition.unit}")
                    row.values.barcode?.let { Text("Barcode · $it") }; HorizontalDivider()
                }
                Text("Saved creation history. Change current item details in Stock or its family label here.", style = MaterialTheme.typography.bodySmall)
            } }
        }
    }
}

@Composable
private fun AndroidMatrixCreator(repo: PosRepository, tenantId: String, dismiss: () -> Unit, saved: () -> Unit) {
    var family by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("piece") }
    var precisionText by rememberSaveable { mutableStateOf("0") }
    var firstName by rememberSaveable { mutableStateOf("Size") }
    var firstValues by rememberSaveable { mutableStateOf("") }
    var secondEnabled by rememberSaveable { mutableStateOf(false) }
    var secondName by rememberSaveable { mutableStateOf("Colour") }
    var secondValues by rememberSaveable { mutableStateOf("") }
    var prefix by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var definition by remember { mutableStateOf<VariantMatrixDefinition?>(null) }
    var rows by remember { mutableStateOf(emptyList<AndroidMatrixRow>()) }
    var reviewed by remember { mutableStateOf<VariantMatrixReview?>(null) }
    var rowIndex by remember { mutableIntStateOf(0) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    fun values(text: String) = text.split(',').map(String::trim).filter(String::isNotEmpty)
    OperationsDialog("New variant matrix", dismiss,
        if (definition == null) "Build variant rows" else if (reviewed == null) "Review new goods" else "Save new goods", action = {
        val current = definition
        if (current == null) {
            val precision = requireNotNull(precisionText.toIntOrNull()?.takeIf { it in 0..6 }) { "Enter 0 to 6 decimal places." }
            val candidate = VariantMatrixDefinition(family.trim(), unit.trim(), precision, VariantOptionAxis(firstName.trim(), values(firstValues)),
                if (secondEnabled) VariantOptionAxis(secondName.trim(), values(secondValues)) else null)
            val combinations = variantMatrixCombinations(candidate)
            require(prefix.trim().isNotEmpty()) { "Enter an SKU prefix." }
            require(parseNaira(price) != null) { "Enter an exact starting selling price." }
            rows = combinations.mapIndexed { index, pair -> AndroidMatrixRow(pair.first, pair.second, "${prefix.trim()}-${index + 1}", price = price) }
            definition = candidate; rowIndex = 0
        } else if (reviewed == null) {
            val selected = rows.filter { it.selected }.map { row -> VariantMatrixRow(row.first, row.second, row.sku.trim(), row.barcode.trim().ifEmpty { null },
                requireNotNull(parseNaira(row.price)) { "Enter an exact price for ${row.first}." },
                requireNotNull(parseQuantity(row.opening, current.precision)) { "Enter a counted opening quantity for ${row.first}." }.scaledUnits) }
            require(reason.trim().length in 3..250) { "Enter a reason from 3 to 250 characters." }
            reviewed = withContext(Dispatchers.IO) { repo.reviewVariantMatrix(tenantId, current, selected) }
        } else {
            withContext(Dispatchers.IO) { repo.createVariantMatrix(tenantId, requireNotNull(reviewed), reason.trim(), operation) }
            saved()
        }
    }) {
        val current = definition
        val checked = reviewed
        when {
            current == null -> {
                Text("Every selected combination gets separate stock, SKU and price. Existing goods remain separate.")
                PosTextField(family, { family = it }, "Product family")
                PosTextField(unit, { unit = it }, "Base selling unit")
                PosTextField(precisionText, { precisionText = it }, "Quantity decimal places (0–6)")
                PosTextField(firstName, { firstName = it }, "First option name")
                PosTextField(firstValues, { firstValues = it }, "First option values (separate with commas)")
                OperationsCheck(secondEnabled, { secondEnabled = it }, "Use a second option")
                if (secondEnabled) {
                    PosTextField(secondName, { secondName = it }, "Second option name")
                    PosTextField(secondValues, { secondValues = it }, "Second option values (separate with commas)")
                }
                PosTextField(prefix, { prefix = it }, "SKU prefix (each row can be changed)")
                PosTextField(price, { price = it }, "Starting selling price per $unit (₦)")
            }
            checked == null -> {
                Text("${current.family} · ${rows.count { it.selected }} of ${rows.size} combinations selected", style = MaterialTheme.typography.titleMedium)
                Text("Enter the opening stock actually counted for each item. Zero leaves it empty until stock arrives.")
                val row = rows[rowIndex]
                fun update(value: AndroidMatrixRow) { rows = rows.toMutableList().also { it[rowIndex] = value } }
                Text("Combination ${rowIndex + 1} of ${rows.size} · ${current.first.name} ${row.first}" + (row.second?.let { " · ${current.second?.name} $it" } ?: ""))
                OperationsCheck(row.selected, { update(row.copy(selected = it)) }, "Create this combination")
                if (row.selected) {
                    PosTextField(row.sku, { update(row.copy(sku = it)) }, "SKU")
                    PosTextField(row.barcode, { update(row.copy(barcode = it)) }, "Barcode (optional)")
                    PosTextField(row.price, { update(row.copy(price = it)) }, "Selling price per ${current.unit} (₦)")
                    PosTextField(row.opening, { update(row.copy(opening = it)) }, "Counted opening stock (${current.unit})")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ rowIndex-- }, enabled = rowIndex > 0, modifier = Modifier.heightIn(min = 48.dp)) { Text("Previous") }
                    OutlinedButton({ rowIndex++ }, enabled = rowIndex < rows.lastIndex, modifier = Modifier.heightIn(min = 48.dp)) { Text("Next") }
                }
                PosTextField(reason, { reason = it }, "Reason for creating these goods")
                TextButton({ definition = null; rows = emptyList() }) { Text("Change family or options") }
            }
            else -> {
                Text("${current.family} · ${checked.rows.size} new goods", style = MaterialTheme.typography.titleMedium)
                checked.rows.forEach { row ->
                    Text(variantMatrixLabel(current, row))
                    Text("SKU ${row.sku} · ${money(row.priceMinor)} / ${current.unit}")
                    Text("Opening ${quantityLabel(row.openingScaled, current.precision)} ${current.unit}")
                    row.barcode?.let { Text("Barcode · $it") }; HorizontalDivider()
                }
                Text("Reason: ${reason.trim()}")
                Text("All selected goods save together. Identifier or family-label changes require a fresh review. No cash or sale is recorded.")
                TextButton({ reviewed = null }) { Text("Change rows or review again") }
            }
        }
    }
}

@Composable
private fun AndroidVariantFamilyEditor(repo: PosRepository, tenantId: String, product: Product, dismiss: () -> Unit, saved: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.productVariantHistory(tenantId, product.id) }
    var baseline by remember { mutableStateOf<List<ProductVariantChange>?>(null) }
    val expectedVersion = baseline?.lastOrNull()?.version ?: 0
    var family by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var remove by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf("") }
    var reviewed by remember { mutableStateOf(false) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    LaunchedEffect(loaded) {
        if (baseline == null && loaded?.isSuccess == true) {
            val initial = requireNotNull(loaded.getOrNull()).toList()
            val current = initial.lastOrNull()?.variant
            family = current?.family.orEmpty(); label = current?.label.orEmpty(); baseline = initial
        }
    }
    if (product.archived) {
        AlertDialog(onDismissRequest = dismiss, title = { Text("Family label history") }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("Restore this item in Stock before editing its family label."); OperationsLoadState(loaded, "family history", { revision++ }) }
                loaded?.getOrNull()?.reversed()?.forEach { event -> item { Text("Revision ${event.version} · ${event.variant?.description ?: "Label removed"}"); Text("${event.createdAt} · ${event.reason}") } }
            }
        }, confirmButton = { TextButton(dismiss) { Text("Close") } })
    } else OperationsDialog("Family label · ${product.name}", dismiss, if (reviewed) "Save family label" else "Review family label", action = {
        val events = requireNotNull(baseline) { "Wait for family history to load." }
        val variant = if (remove) null else ProductVariant(family.trim(), label.trim())
        require(reason.trim().length in 3..250) { "Enter a reason from 3 to 250 characters." }
        require(events.lastOrNull()?.variant != variant) { "Change the family label before saving." }
        if (!reviewed) reviewed = true else {
            withContext(Dispatchers.IO) { repo.saveProductVariant(tenantId, product.id, variant, expectedVersion, reason.trim(), operation) }
            saved()
        }
    }) {
        OperationsLoadState(loaded, "family history", { revision++ })
        if (reviewed) {
            Text(if (remove) "Remove this item's family label" else "${family.trim()} · ${label.trim()}", style = MaterialTheme.typography.titleMedium)
            Text("Revision $expectedVersion → ${expectedVersion + 1}")
            Text("Reason: ${reason.trim()}"); Text("Stock, units and completed sales stay unchanged. The previous label remains in history.")
            TextButton({ reviewed = false }) { Text("Change details") }
        } else {
            OperationsCheck(remove, { remove = it }, "Remove family label")
            if (!remove) { PosTextField(family, { family = it }, "Product family"); PosTextField(label, { label = it }, "Variant label") }
            PosTextField(reason, { reason = it }, "Reason for this label change")
        }
        Text("Saved label history", style = MaterialTheme.typography.titleSmall)
        if (loaded?.isSuccess == true && loaded.getOrNull().orEmpty().isEmpty()) Text("No family label changes saved yet.")
        loaded?.getOrNull()?.reversed()?.forEach { event ->
            Text("Revision ${event.version} · ${event.variant?.description ?: "Label removed"}")
            Text("${event.createdAt} · ${event.reason}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
