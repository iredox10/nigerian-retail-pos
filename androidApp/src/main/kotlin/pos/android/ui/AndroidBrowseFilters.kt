package pos.android.ui

import pos.domain.*
import pos.screens.ReportDateRange
import java.time.LocalDate

internal fun stockBrowseRows(values: List<Product>, search: String, archived: Boolean, favourites: Boolean, lowStock: Boolean, category: String?): List<Product> =
    values.filter { product ->
        product.archived == archived && product.matchesCatalogueSearch(search) &&
            (!favourites || product.favourite) && (category == null || product.category == category) &&
            (!lowStock || !product.archived && product.reorderLevel?.let { product.stock <= it } == true)
    }

internal fun salesBrowsePeriod(from: String, through: String): ReportDateRange? {
    if (from.isBlank() && through.isBlank()) return null
    require(isValidCreditDueDate(from) && isValidCreditDueDate(through)) { "Enter both inclusive WAT dates as YYYY-MM-DD, or leave both blank." }
    return ReportDateRange(LocalDate.parse(from), LocalDate.parse(through))
}
