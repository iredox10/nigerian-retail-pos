package pos.android.qa

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pos.android.platform.AndroidPrivateFiles
import pos.android.storage.AndroidSqliteDriver
import pos.android.ui.*
import pos.data.*
import pos.domain.*
import pos.ui.theme.PosTheme
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId

/** Acceptance source set only. Never starts MainActivity, credentials, normal persistence or cloud. */
class WorkflowPreviewActivity : ComponentActivity() {
    private var repository: PosRepository? = null
    private var directory: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Check the actual process before changing the process-global draft path.
        check(packageName == "ng.retailpos.android.acceptance") { "Workflow fixture requires Retail POS QA." }
        check(Application.getProcessName() == "$packageName:workflowqa") { "Workflow fixture requires its isolated process." }
        val section = intent.getStringExtra("section")
        if (section !in sections) { finishAndRemoveTask(); return }
        val parent = File(cacheDir, "workflow-qa").apply { mkdirs() }
        parent.listFiles()?.forEach { it.deleteRecursively() }
        val temporary = Files.createTempDirectory(parent.toPath(), "session-").toFile()
        directory = temporary
        System.setProperty("pos.dataDir", temporary.absolutePath)
        LocalSqlite.installPlatformAdapter(AndroidSqliteDriver::open)
        AndroidPrivateFiles.install()
        val repo = PosRepository(":memory:"); repository = repo
        val tenant = seed(repo)
        setContent { PosTheme {
            var revision by remember { mutableIntStateOf(0) }
            var receipt by remember { mutableStateOf<String?>(null) }
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("QA workflows · Not a real shop", style = MaterialTheme.typography.titleMedium)
                        Text("Generated sample records · Memory only · $section", style = MaterialTheme.typography.bodySmall)
                        TextButton({ finishAndRemoveTask() }) { Text("Close workflow sample") }
                    }
                }
                Box(Modifier.weight(1f).padding(16.dp)) {
                    if (receipt != null) AndroidReceiptScreen(repo, tenant, requireNotNull(receipt)) { receipt = null }
                    else when (section) {
                        "bundles" -> AndroidBundlesScreen(repo, tenant, { revision++ }, canManage = true)
                        "minimums" -> AndroidMinimumPricesScreen(repo, tenant) { revision++ }
                        "price-lists" -> AndroidPriceListsScreen(repo, tenant) { revision++ }
                        "promotions" -> AndroidPromotionsScreen(repo, tenant) { revision++ }
                        "variants" -> AndroidVariantMatrixScreen(repo, tenant) { revision++ }
                        "repacking" -> AndroidRepackingScreen(repo, tenant) { revision++ }
                        "customers" -> AndroidCustomersScreen(repo, tenant) { revision++ }
                        "money" -> AndroidMoneyScreen(repo, tenant) { revision++ }
                        "suppliers" -> AndroidSupplierTools(repo, tenant) { revision++ }
                        "quotations" -> AndroidQuotationsScreen(repo, tenant, { revision++ }, onReceipt = { receipt = it })
                        "sales" -> AndroidSalesScreen(repo, tenant, { receipt = it }) { revision++ }
                        "help" -> AndroidHelpScreen()
                        "costs" -> AndroidStockCostsScreen(repo, tenant) { revision++ }
                        "ageing" -> AndroidCustomerAgeingScreen(repo, tenant)
                        "labels" -> AndroidBarcodeLabelsScreen(repo, tenant)
                        "csv-exports" -> AndroidCsvExportScreen(repo, tenant)
                        "purchases" -> AndroidPurchaseOrdersScreen(repo, tenant) { revision++ }
                    }
                }
            }
        } }
    }

    private fun seed(repo: PosRepository): String {
        val tenant = repo.createTenant("QA workflow sample only").id
        val soap = repo.addProduct(tenant, "QA soap", "piece", 100000, 40.0, barcode = "000012345678")
        repo.addSellingUnit(tenant, soap.id, "six pack", 6, 550000, operationId = "qa-six-pack")
        val rice = repo.addProduct(tenant, "QA loose rice", "kg", 200000, 20.125, quantityPrecision = 3)
        val bag = repo.addProduct(tenant, "QA rice bag", "bag", 8000000, 4.0)
        repo.openCashShift(tenant, 1000000)
        val customer = repo.addCustomer(tenant, "QA Ada", phone = "08012345678", creditLimitMinor = 2000000)
        repo.checkout(tenant, listOf(CartLine(soap, 4)), 0, customer.id, "qa-credit-sale")
        repo.recordRepayment(tenant, customer.id, 100000, "qa-unassigned-payment")
        repo.checkout(tenant, listOf(CartLine(repo.products(tenant).single { it.id == soap.id }, 1)), 100000,
            operationId = "qa-cash-sale", cashGivenMinor = 100000)
        val supplier = repo.addSupplierProfile(tenant, SupplierDetails("QA Market Supply", paymentTerms = "Sample payment due in 7 days"), "qa-supplier")
        repo.receiveStockForSupplier(tenant, soap.id, 10, 70000, 0, supplier.id, "qa-unpaid-receipt")
        val purchase = repo.createPurchaseOrder(tenant, supplier.id, listOf(PurchaseOrderLineInput("qa-order-line", soap.id, 6, 70000)), "Generated QA purchase order", "qa-purchase-order")
        val approved = repo.approvePurchaseOrder(tenant, purchase.id, purchase.version, "qa-purchase-approval")
        val receivingStock = repo.products(tenant).single { it.id == soap.id }.exactStockScaled
        repo.receivePurchaseOrder(tenant, approved.id, listOf(PurchaseDeliveryInput("qa-order-line", 3, 0, receivingStock)), approved.version, "qa-purchase-delivery")
        repo.saveBundle(tenant, "qa-bundle", "QA soap pair", true, 190000,
            listOf(BundleComponentInput(soap.id, null, 2)), 0, "Generated QA bundle sample", "qa-bundle-definition")
        repo.saveRepackingRecipe(tenant, "qa-recipe", RepackingRecipeDetails("QA open rice bag", bag.id, bag.name, bag.unit, 0, 1,
            rice.id, rice.name, rice.unit, 3, 50000), 0, "Generated QA measured recipe", "qa-recipe-definition")
        repo.savePriceList(tenant, "qa-wholesale", PriceListDetails("QA wholesale soap", PriceListKind.WHOLESALE,
            tiers = listOf(PriceListTier(soap.id, null, 6, 0, 90000))), 0, "Generated QA price list", "qa-price-list")
        val today = LocalDate.now(ZoneId.of("Africa/Lagos"))
        repo.savePromotion(tenant, "qa-promotion", PromotionTerms("QA soap offer", soap.id, null, 2, 0,
            today.toString(), today.plusDays(7).toString(), PromotionReduction.FIXED, 5000), 0,
            "Generated QA promotion", "qa-promotion-definition")
        val matrix = VariantMatrixDefinition("QA T-shirt", "piece", 0, VariantOptionAxis("Size", listOf("Small", "Medium")))
        val rows = listOf(VariantMatrixRow("Small", null, "QA-TS-S", null, 300000, 2), VariantMatrixRow("Medium", null, "QA-TS-M", null, 300000, 3))
        repo.createVariantMatrix(tenant, repo.reviewVariantMatrix(tenant, matrix, rows), "Generated QA clothing sample", "qa-matrix")
        repo.issueQuotation(tenant, listOf(QuotationLineInput(soap.id, null, 2, 100000)), today.plusDays(7).toString(),
            QuotationCustomer(customer.id, customer.name, customer.phone), "Generated QA quotation", "qa-quotation")
        return tenant
    }

    override fun onDestroy() {
        repository?.close(); repository = null
        directory?.deleteRecursively(); directory = null
        System.clearProperty("pos.dataDir")
        super.onDestroy()
    }

    companion object {
        private val sections = setOf("bundles", "minimums", "price-lists", "promotions", "variants", "repacking", "customers",
            "money", "suppliers", "quotations", "sales", "help", "costs", "ageing", "labels", "csv-exports", "purchases")
    }
}
