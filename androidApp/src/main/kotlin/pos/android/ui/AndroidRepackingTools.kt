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

@Composable
fun AndroidRepackingScreen(repo: PosRepository, tenantId: String, onChanged: () -> Unit) = key(tenantId) {
    var revision by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<RepackingRecipe?>(null) }
    var running by remember { mutableStateOf<RepackingRecipe?>(null) }
    var history by remember { mutableStateOf<RepackingRecipe?>(null) }
    var showRuns by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.repackingRecipes(tenantId) to repo.repackingHistory(tenantId) }
    fun changed(message: String) { revision++; notice = message; onChanged() }
    if (editing) AndroidRepackingRecipeEditor(repo, tenantId, selected, { editing = false }) {
        editing = false; changed("Recipe saved on this device with revision history")
    }
    running?.let { recipe -> AndroidRepackingRun(repo, tenantId, recipe, { running = null }) {
        running = null; showRuns = true; changed("Both stock movements saved on this device")
    } }
    history?.let { AndroidRepackingRecipeHistory(repo, tenantId, it, { history = null }) }
    LazyColumn(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { SectionHeader("Repack goods", "Move stock between two goods using quantities you have checked.") }
        item { InlineNotice("Check actual quantities", "A recipe uses your declared input and output. Repacking moves physical stock only; it records no sale, cash, cost or profit.", NoticeTone.Info) }
        item { PosButton("New repacking recipe", { selected = null; editing = true }, Modifier.fillMaxWidth()) }
        notice?.let { item { InlineNotice(it, tone = NoticeTone.Success) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!showRuns, { showRuns = false }, label = { Text("Recipes") })
            FilterChip(showRuns, { showRuns = true }, label = { Text("Completed repacking") })
        } }
        item { PosTextField(search, { search = it }, "Find recipe, goods or reason") }
        item { OperationsLoadState(loaded, "repacking", { revision++ }) }
        if (showRuns) {
            val runs = loaded?.getOrNull()?.second.orEmpty().filter { listOf(it.details.name, it.details.sourceName, it.details.destinationName, it.reason).any { value -> value.contains(search, true) } }
            if (loaded?.isSuccess == true && runs.isEmpty()) item { EmptyState("No matching repacking", "Completed runs retain both stock movements and the original recipe revision.") }
            items(runs, key = { it.id }) { run -> OperationsCard {
                Text(run.details.name, style = MaterialTheme.typography.titleMedium)
                Text("${run.batches} whole batch(es) · Revision ${run.recipeVersion} · ${run.createdAt}", style = MaterialTheme.typography.bodySmall)
                AndroidRepackingRatio(run.details, run.batches)
                LabelValueRow("${run.details.sourceName} stock", "${quantityLabel(run.sourceBefore, run.details.sourcePrecision)} → ${quantityLabel(run.sourceAfter, run.details.sourcePrecision)} ${run.details.sourceUnit}")
                LabelValueRow("${run.details.destinationName} stock", "${quantityLabel(run.destinationBefore, run.details.destinationPrecision)} → ${quantityLabel(run.destinationAfter, run.details.destinationPrecision)} ${run.details.destinationUnit}")
                Text("Reason: ${run.reason}"); Text("Saved record ${run.id}", style = MaterialTheme.typography.bodySmall)
            } }
        } else {
            val recipes = loaded?.getOrNull()?.first.orEmpty().filter { listOf(it.details.name, it.details.sourceName, it.details.destinationName).any { value -> value.contains(search, true) } }
            if (loaded?.isSuccess == true && recipes.isEmpty()) item { EmptyState("No matching recipes", "Check the real goods used and packed in one batch, then create a recipe.") }
            items(recipes, key = { it.id }) { recipe -> OperationsCard {
                Text(recipe.details.name, style = MaterialTheme.typography.titleMedium)
                Text("Revision ${recipe.version} · ${if (recipe.details.archived) "Archived" else "Active"}")
                AndroidRepackingRatio(recipe.details)
                PosButton("Repack using recipe", { running = recipe }, Modifier.fillMaxWidth(), enabled = !recipe.details.archived)
                OutlinedButton({ selected = recipe; editing = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit or change availability") }
                TextButton({ history = recipe }, Modifier.heightIn(min = 48.dp)) { Text("Recipe history") }
            } }
        }
    }
}

@Composable
private fun AndroidRepackingRatio(details: RepackingRecipeDetails, batches: Long = 1) {
    LabelValueRow("Use · ${details.sourceName}", "${quantityLabel(details.sourceQuantity(batches), details.sourcePrecision)} ${details.sourceUnit}")
    LabelValueRow("Pack · ${details.destinationName}", "${quantityLabel(details.destinationQuantity(batches), details.destinationPrecision)} ${details.destinationUnit}")
}

@Composable
private fun AndroidRepackingRecipeEditor(repo: PosRepository, tenantId: String, original: RepackingRecipe?, dismiss: () -> Unit, saved: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val goods = operationsLoad(repo, tenantId, revision) { repo.featureRead(tenantId, StaffPermission.MANAGE_STOCK) { repo.products(tenantId, true) } }
    var name by rememberSaveable { mutableStateOf(original?.details?.name.orEmpty()) }
    var sourceId by rememberSaveable { mutableStateOf(original?.details?.sourceId) }
    var destinationId by rememberSaveable { mutableStateOf(original?.details?.destinationId) }
    var source by rememberSaveable { mutableStateOf(original?.details?.let { quantityLabel(it.sourcePerBatch, it.sourcePrecision) }.orEmpty()) }
    var destination by rememberSaveable { mutableStateOf(original?.details?.let { quantityLabel(it.destinationPerBatch, it.destinationPrecision) }.orEmpty()) }
    var archived by rememberSaveable { mutableStateOf(original?.details?.archived ?: false) }
    var search by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var reviewed by remember { mutableStateOf<RepackingRecipeDetails?>(null) }
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    OperationsDialog(if (original == null) "New repacking recipe" else "Edit repacking recipe", dismiss,
        if (reviewed == null) "Review recipe" else "Save recipe", action = {
        if (reviewed == null) {
            val items = requireNotNull(goods?.getOrThrow()) { "Wait for goods to load." }
            val from = requireNotNull(items.singleOrNull { it.id == sourceId }) { "Choose source goods." }
            val to = requireNotNull(items.singleOrNull { it.id == destinationId }) { "Choose packed goods." }
            require(reason.trim().length in 3..500) { "Enter a reason from 3 to 500 characters." }
            reviewed = RepackingRecipeDetails(name.trim(), from.id, from.name, from.unit, from.quantityPrecision,
                requireNotNull(parseQuantity(source, from.quantityPrecision)) { "Enter exact source quantity per batch." }.scaledUnits,
                to.id, to.name, to.unit, to.quantityPrecision,
                requireNotNull(parseQuantity(destination, to.quantityPrecision)) { "Enter exact packed quantity per batch." }.scaledUnits, archived)
        } else {
            withContext(Dispatchers.IO) { repo.saveRepackingRecipe(tenantId, id, requireNotNull(reviewed), original?.version ?: 0, reason.trim(), operation) }
            saved()
        }
    }) {
        val checked = reviewed
        if (checked != null) {
            Text(checked.name, style = MaterialTheme.typography.titleMedium)
            Text("Revision ${original?.version ?: 0} → ${(original?.version ?: 0) + 1} · ${if (checked.archived) "Archived" else "Active"}")
            AndroidRepackingRatio(checked)
            Text("Reason: ${reason.trim()}")
            Text("These are quantities for one whole batch. Saving a recipe leaves stock and cash unchanged.")
            TextButton({ reviewed = null; revision++ }) { Text("Change details or reload goods") }
        } else {
            OperationsLoadState(goods, "catalogue goods", { revision++ })
            PosTextField(name, { name = it }, "Recipe name")
            Text("Use catalogue base units. Selling packs of the same item already share one stock balance.")
            LabelValueRow("Source goods", goods?.getOrNull()?.singleOrNull { it.id == sourceId }?.let { "${it.name} · ${it.unit}" } ?: "Choose below")
            LabelValueRow("Packed goods", goods?.getOrNull()?.singleOrNull { it.id == destinationId }?.let { "${it.name} · ${it.unit}" } ?: "Choose below")
            PosTextField(search, { search = it }, "Find goods to choose")
            val matches = goods?.getOrNull().orEmpty().filter { (!it.archived || archived) && it.name.contains(search, true) }
            matches.take(10).forEach { item ->
                Text("${item.name} · ${item.unit}${if (item.archived) " · Archived" else ""}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ sourceId = item.id; source = "" }, Modifier.heightIn(min = 48.dp)) { Text("Use as source") }
                    TextButton({ destinationId = item.id; destination = "" }, Modifier.heightIn(min = 48.dp)) { Text("Use as packed goods") }
                }
            }
            if (matches.size > 10) Text("Showing 10 matches. Narrow the search to find others.")
            val from = goods?.getOrNull()?.singleOrNull { it.id == sourceId }
            val to = goods?.getOrNull()?.singleOrNull { it.id == destinationId }
            PosTextField(source, { source = it }, "Used per batch (${from?.unit ?: "source base unit"})")
            PosTextField(destination, { destination = it }, "Packed per batch (${to?.unit ?: "packed base unit"})")
            OperationsCheck(archived, { archived = it }, "Archive recipe (keep all history)")
            PosTextField(reason, { reason = it }, "Reason for this recipe revision")
        }
    }
}

@Composable
private fun AndroidRepackingRun(repo: PosRepository, tenantId: String, recipe: RepackingRecipe, dismiss: () -> Unit, saved: () -> Unit) {
    var batches by rememberSaveable { mutableStateOf("1") }
    var reason by rememberSaveable { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<RepackingReview?>(null) }
    val operation = rememberSaveable { UUID.randomUUID().toString() }
    OperationsDialog("Repack using ${recipe.details.name}", dismiss, if (review == null) "Review stock movements" else "Save both stock movements", action = {
        val count = requireNotNull(batches.toLongOrNull()?.takeIf { it > 0 }) { "Enter a positive whole number of batches." }
        if (review == null) {
            require(reason.trim().length in 3..500) { "Enter a reason from 3 to 500 characters." }
            val checked = withContext(Dispatchers.IO) { repo.repackingReview(tenantId, recipe.id, count) }
            require(checked.recipeVersion == recipe.version) { "The recipe changed. Close and reopen it to review the current quantities." }
            review = checked
        } else {
            require(confirmed) { "Check actual goods and quantities before saving." }
            withContext(Dispatchers.IO) { repo.executeRepacking(tenantId, recipe.id, count, reason.trim(), requireNotNull(review), operation) }
            saved()
        }
    }) {
        val checked = review
        if (checked == null) {
            AndroidRepackingRatio(recipe.details)
            PosTextField(batches, { batches = it }, "Number of whole batches")
            PosTextField(reason, { reason = it }, "Why are these goods being repacked?")
        } else {
            Text("${checked.batches} whole batch(es) · Recipe revision ${checked.recipeVersion}")
            AndroidRepackingRatio(recipe.details, checked.batches)
            val d = recipe.details
            LabelValueRow("Source stock", "${quantityLabel(checked.sourceBefore, d.sourcePrecision)} → ${quantityLabel(checked.sourceBefore - d.sourceQuantity(checked.batches), d.sourcePrecision)} ${d.sourceUnit}")
            LabelValueRow("Packed stock", "${quantityLabel(checked.destinationBefore, d.destinationPrecision)} → ${quantityLabel(Math.addExact(checked.destinationBefore, d.destinationQuantity(checked.batches)), d.destinationPrecision)} ${d.destinationUnit}")
            Text("Reason: ${reason.trim()}")
            OperationsCheck(confirmed, { confirmed = it }, "I checked the actual goods used and packed.")
            Text("Both balances save together. No cash, sale, cost or profit is recorded. Changed stock or recipe requires a new review.")
            TextButton({ review = null; confirmed = false }) { Text("Review again") }
        }
    }
}

@Composable
private fun AndroidRepackingRecipeHistory(repo: PosRepository, tenantId: String, recipe: RepackingRecipe, dismiss: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val loaded = operationsLoad(repo, tenantId, revision) { repo.repackingRecipeHistory(tenantId, recipe.id) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Recipe history") }, text = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { OperationsLoadState(loaded, "recipe history", { revision++ }) }
            loaded?.getOrNull()?.reversed()?.forEach { event -> item {
                Text("${event.current.name} · Revision ${event.version}", style = MaterialTheme.typography.titleMedium)
                Text("${event.createdAt} · ${if (event.current.archived) "Archived" else "Active"}")
                AndroidRepackingRatio(event.current)
                Text(event.reason); HorizontalDivider()
            } }
        }
    }, confirmButton = { TextButton(dismiss) { Text("Close") } })
}
