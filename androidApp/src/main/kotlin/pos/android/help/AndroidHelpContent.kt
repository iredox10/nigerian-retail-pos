package pos.android.help

/** Bundled Android guidance. Searching and reading never access the shop or network. */
data class AndroidHelpArticle(val id:String,val title:String,val summary:String,val steps:List<String>)

object AndroidHelpContent {
    val articles=listOf(
        AndroidHelpArticle("cash-sale","Make a cash sale","Choose goods, check units and take payment.",listOf(
            "Open Sell. Search by name or barcode, then choose the goods. Check This sale for quantities, selling units and prices.",
            "Choose Take payment, then Cash. Enter actual cash given or use Exact amount. Check the change before finishing.",
            "Wait for Sale saved. Find the saved receipt in Sales to print or share it again. Do not repeat a completed sale when printing fails.")),
        AndroidHelpArticle("credit","Let a customer pay later","Debt always needs a named customer and an explicit credit choice.",listOf(
            "Use Pay later and select who will pay the balance. Check any cash received, amount owed and agreed due date before saving.",
            "A short cash payment alone does not become debt. Credit limits and your staff permissions may prevent new credit.",
            "For a repayment, open Customers and Record payment. Record only cash actually received. In Payments & debt, assign that saved payment to its credit receipt; assigning does not receive cash or reduce total debt again.")),
        AndroidHelpArticle("saved-sales","Put a sale aside","Resume unfinished work without creating a sale or reserving stock.",listOf(
            "Choose Put sale aside and enter a name. Open Saved sales to resume it; put your current basket aside first.",
            "Review the stock, selling units and current prices before payment. Held baskets do not reserve stock or freeze prices.",
            "Supported unfinished baskets stay on this device. They are separate from completed sales and are excluded from shop backups.")),
        AndroidHelpArticle("stock","Receive and count stock","Buying packs and selling packs have explicit contents.",listOf(
            "Open Stock, choose an item and Add stock. Check the buying unit, actual quantity received and buying price per displayed unit.",
            "Define buying and selling packs separately under Manage item. Never assume how many bottles, pieces or base units a pack contains.",
            "Changing units clears quantities that would otherwise mean something different. Measured goods use their configured decimal precision.",
            "Use Count stock for a physical count with a reason. Completed purchases and sales stay in history.")),
        AndroidHelpArticle("cash","Count today's cash","Count real cash and retain shortages or excesses.",listOf(
            "Open Money and start the drawer with cash physically counted. Later saved cash sales, repayments, refunds, expenses and other cash movements affect expected cash.",
            "Transactions before opening stay outside that shift. Their physical cash may be part of your opening count; do not record the same transaction again.",
            "At closing, enter actual counted cash. A shortage or excess remains in the closing history and does not rewrite sales.")),
        AndroidHelpArticle("returns","Return goods or correct debt","Keep original receipts, units and correction history.",listOf(
            "Open the original receipt in Sales. Return items uses original units and prices. Check goods and choose whether they are sellable before restocking.",
            "For credit goods, assign saved repayments first and restore any write-off on that receipt in Customers. Review customer debt reduction separately from actual cash refund.",
            "Cash exchanges review returned value, replacement goods and cash difference. Confirm only cash actually collected or refunded.",
            "Undo incorrect payment assignments in Customers → Payments & debt, then assign to the right receipt. Write-offs and reinstatements require staff management authority. External-payment returns remain unavailable.")),
        AndroidHelpArticle("backup","Save an encrypted backup","A chosen document is separate from this device's working records.",listOf(
            "The owner can use More → Encrypted shop backup and choose a document location with a backup password.",
            "Keep a copy away from this device and keep its password safely. Backups exclude credentials, unfinished baskets and device settings; the working database is not encrypted by backup encryption.",
            "Restore creates a separate shop. Review the restored records and physically count cash before trading. A local saved record or waiting online change is not evidence of a successful backup.")),
        AndroidHelpArticle("offline","Work without internet","Local saving, device sharing and bank confirmation are separate.",listOf(
            "Supported local cash sales, customer credit, stock work, counts, reports and local backup documents work without a successful server request.",
            "Connected devices can share shop records when configured and online. Other devices may have changes you have not received. Saved on this device does not mean sharing has finished.",
            "Bank and card verification are separate. A screenshot, customer SMS or restored internet does not confirm that money arrived.",
            "Read a save error before retrying. Preserve completed financial history; use a reasoned correction rather than deleting it.")),
        AndroidHelpArticle("practice","Try a practice shop","Practice uses generated samples, never your real shop records.",listOf(
            "Choose Open practice shop below. A separate practice process opens with an in-memory shop and temporary unfinished baskets.",
            "Use Sell, Sales, Stock, Customers and Money to try local tasks. The practice label stays visible. No real shop, credentials or cloud connection is opened.",
            "Choose Exit practice when finished. Practice data is discarded; reopening or restarting practice begins with new sample records.")),
        AndroidHelpArticle("checks","Check the local app","Reviewed technical checks contain no shop names or financial amounts.",listOf(
            "An authorized owner can open Local app checks. It measures the local SQLite quick check and a private-storage write/read/cleanup probe.",
            "Printer jobs, network, sharing completion and backup health are not measured by these checks. Read their unavailable or not checked states literally.",
            "Review the exact report before choosing a document and saving it. Nothing is sent automatically."))
    )
    fun search(query:String):List<AndroidHelpArticle> {
        val terms=query.trim().lowercase().split(Regex("\\s+")).filter(String::isNotEmpty)
        return articles.filter {article -> val text="${article.title} ${article.summary} ${article.steps.joinToString(" ")}".lowercase();terms.all {it in text}}
    }
}
