package pos.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import pos.android.platform.AndroidPrivateFiles
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.saveAndroidReviewedBundle
import pos.data.*
import pos.domain.*
import java.util.UUID

/** Catalogue workflows against Android's real SQLite transaction and restore implementation. */
@RunWith(AndroidJUnit4::class)
class AndroidCatalogueWorkflowParityTest {
    private fun fixture(run: (PosRepository) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = java.io.File(context.cacheDir, "catalogue-parity-${UUID.randomUUID()}").apply { mkdirs() }
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        AndroidPrivateFiles.install()
        try { PosRepository(directory.resolve("pos.db").path).use(run) } finally { directory.deleteRecursively() }
    }

    @Test fun bundleDefinitionGuardRejectsChangedPricesAndRetainsVersionAndCashSaleHistory() = fixture { repo ->
        val shop = repo.createTenant("Native bundle editing").id
        val item = repo.addProduct(shop, "Soap", "piece", 10000, 20.0)
        val component = BundleComponent(item.id, null, 2, 0, item.name, item.unit, 0, item.unit, 1, item.priceMinor)
        val terms = BundleTerms("Soap pair", true, 19000, listOf(component))
        repo.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) { "Permission removed" } }
        assertThrows(IllegalArgumentException::class.java) { repo.saveAndroidReviewedBundle(shop, "pair", terms, 0, "Agreed pair offer", "create") }
        repo.setPermissionCheck(null)
        assertTrue(repo.bundleDefinitions(shop).isEmpty())
        val first = repo.saveAndroidReviewedBundle(shop, "pair", terms, 0, "Agreed pair offer", "create")
        assertEquals(first, repo.saveAndroidReviewedBundle(shop, "pair", terms, 0, "Agreed pair offer", "create"))
        repo.updateProduct(shop, item.id, item.name, item.unit, 11000, null, "price-change")
        // The exact committed retry stays safe even after current catalogue prices change.
        assertEquals(first, repo.saveAndroidReviewedBundle(shop, "pair", terms, 0, "Agreed pair offer", "create"))
        val before = repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) {
            repo.saveAndroidReviewedBundle(shop, "pair", terms.copy(name = "New name"), 1, "Review stale price", "stale")
        }
        assertEquals(before, repo.exportTenantSnapshot(shop))
        val current = terms.copy(active = false, components = listOf(component.copy(priceAtDefinitionMinor = 11000)))
        repo.saveAndroidReviewedBundle(shop, "pair", current, 1, "Pause pair offer", "pause")
        assertThrows(IllegalArgumentException::class.java) { repo.reviewBundleSale(shop, "pair", 1) }
        repo.saveAndroidReviewedBundle(shop, "pair", current.copy(active = true), 2, "Restore pair offer", "restore")
        repo.openCashShift(shop, 0)
        val review = repo.reviewBundleSale(shop, "pair", 1)
        val beforeShortCash = repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) { repo.completeBundleCashSale(shop, review, 18000, "short-cash") }
        assertEquals(beforeShortCash, repo.exportTenantSnapshot(shop))
        val sale = repo.completeBundleCashSale(shop, review, 20000, "sale")
        assertEquals(1000L, sale.changeMinor)
        assertEquals(18L, repo.products(shop).single().exactStockScaled)
        val restored = repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop), "Recovered bundle editor")
        assertEquals(3, repo.bundleHistory(restored.id, "pair").size)
        assertEquals(3L, repo.bundleSales(restored.id).single().bundleVersion)
        assertEquals(19000L, repo.sales(restored.id).single().cashMinor)
        assertEquals(19000L, repo.cashEntries(restored.id).sumOf { it.amountMinor })
    }

    @Test fun matrixCreationIsAtomicStaleProtectedPermissionCheckedAndFamilyLabelsHaveHistory() = fixture { repo ->
        val shop = repo.createTenant("Native variant matrix").id
        val definition = VariantMatrixDefinition("T-shirt", "piece", 0, VariantOptionAxis("Size", listOf("S", "M")))
        val rows = listOf(VariantMatrixRow("S", null, "TS-S", "10001", 20000, 2), VariantMatrixRow("M", null, "TS-M", null, 25000, 3))
        val review = repo.reviewVariantMatrix(shop, definition, rows)
        val other = repo.addProduct(shop, "Other item", "piece", 1000, 1.0)
        repo.updateProductMetadata(shop, other.id, ProductMetadata(sku = "OTHER"), "other-sku")
        val before = repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) { repo.createVariantMatrix(shop, review, "Counted new clothes", "matrix") }
        assertEquals(before, repo.exportTenantSnapshot(shop))
        val fresh = repo.reviewVariantMatrix(shop, definition, rows)
        repo.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) { "Permission removed" } }
        assertThrows(IllegalArgumentException::class.java) { repo.createVariantMatrix(shop, fresh, "Counted new clothes", "matrix") }
        repo.setPermissionCheck(null)
        assertEquals(before, repo.exportTenantSnapshot(shop))
        val batch = repo.createVariantMatrix(shop, fresh, "Counted new clothes", "matrix")
        assertEquals(batch, repo.createVariantMatrix(shop, fresh, "Counted new clothes", "matrix"))
        val productId = batch.rows.first().productId
        val change = repo.saveProductVariant(shop, productId, ProductVariant("Cotton T-shirt", "Small"), 1, "Clarified family label", "label")
        assertEquals(change, repo.saveProductVariant(shop, productId, change.variant, 1, "Clarified family label", "label"))
        assertThrows(IllegalArgumentException::class.java) { repo.saveProductVariant(shop, productId, null, 1, "Stale clear request", "stale-label") }
        repo.saveProductVariant(shop, productId, null, 2, "Remove family assignment", "clear")
        // A refreshed history must not replace the editor's original version or block its exact retry.
        assertEquals(change, repo.saveProductVariant(shop, productId, change.variant, 1, "Clarified family label", "label"))
        assertThrows(IllegalArgumentException::class.java) {
            repo.saveProductVariant(shop, productId, ProductVariant("Another family", "Small"), 1, "Original editor baseline", "stale-after-refresh")
        }
        assertEquals(3, repo.productVariantHistory(shop, productId).size)
        assertTrue(repo.cashEntries(shop).isEmpty()); assertTrue(repo.sales(shop).isEmpty())
        val restored = repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop), "Recovered matrix")
        assertEquals(batch, repo.variantMatrixBatches(restored.id).single())
        assertEquals(3, repo.productVariantHistory(restored.id, productId).size)
        assertEquals(2L, repo.products(restored.id).single { it.id == productId }.exactStockScaled)
    }

    @Test fun repackingRecipeRevisionsRejectStaleRunsAndRetryKeepsBothMovementsWithoutCash() = fixture { repo ->
        val shop = repo.createTenant("Native repacking").id
        val source = repo.addProduct(shop, "Rice bag", "bag", 5000000, 5.0)
        val target = repo.addProduct(shop, "Loose rice", "kg", 100000, 2.125, quantityPrecision = 3)
        val details = RepackingRecipeDetails("Open rice bag", source.id, source.name, source.unit, 0, 1,
            target.id, target.name, target.unit, 3, 50000)
        val first = repo.saveRepackingRecipe(shop, "rice", details, 0, "Measured packed quantities", "recipe")
        assertEquals(first, repo.saveRepackingRecipe(shop, "rice", details, 0, "Measured packed quantities", "recipe"))
        val stale = repo.repackingReview(shop, "rice", 1)
        repo.saveRepackingRecipe(shop, "rice", details.copy(destinationPerBatch = 49000), 1, "Measured usable goods", "revision")
        val before = repo.exportTenantSnapshot(shop)
        assertThrows(IllegalArgumentException::class.java) { repo.executeRepacking(shop, "rice", 1, "Stale recipe check", stale, "stale") }
        assertEquals(before, repo.exportTenantSnapshot(shop))
        val checked = repo.repackingReview(shop, "rice", 2)
        val run = repo.executeRepacking(shop, "rice", 2, "Opened two checked bags", checked, "run")
        assertEquals(run, repo.executeRepacking(shop, "rice", 2, "Opened two checked bags", checked, "run"))
        assertEquals(3L, repo.products(shop).single { it.id == source.id }.exactStockScaled)
        assertEquals(100125L, repo.products(shop).single { it.id == target.id }.exactStockScaled)
        assertThrows(IllegalArgumentException::class.java) { repo.repackingReview(shop, "rice", 4) }
        val revised = details.copy(destinationPerBatch = 49000)
        repo.saveRepackingRecipe(shop, "rice", revised.copy(archived = true), 2, "Pause repacking recipe", "archive")
        assertThrows(IllegalArgumentException::class.java) { repo.repackingReview(shop, "rice", 1) }
        repo.saveRepackingRecipe(shop, "rice", revised, 3, "Restore repacking recipe", "unarchive")
        assertTrue(repo.cashEntries(shop).isEmpty()); assertTrue(repo.sales(shop).isEmpty()); assertTrue(repo.stockReceipts(shop).isEmpty())
        val restored = repo.restoreTenantSnapshot(repo.exportTenantSnapshot(shop), "Recovered repacking")
        assertEquals(4, repo.repackingRecipeHistory(restored.id, "rice").size)
        assertEquals(run.copy(tenantId = restored.id), repo.repackingHistory(restored.id).single())
        assertEquals(2L, repo.repackingHistory(restored.id).single().recipeVersion)
        val currentReview = repo.repackingReview(shop, "rice", 1)
        val beforeDenied = repo.exportTenantSnapshot(shop)
        repo.setPermissionCheck { _, permission -> require(permission != StaffPermission.MANAGE_STOCK) { "Permission removed" } }
        assertThrows(IllegalArgumentException::class.java) { repo.executeRepacking(shop, "rice", 1, "Permission removed after review", currentReview, "denied") }
        repo.setPermissionCheck(null)
        assertEquals(beforeDenied, repo.exportTenantSnapshot(shop))
        assertEquals(100125L, repo.products(restored.id).single { it.id == target.id }.exactStockScaled)
    }
}
