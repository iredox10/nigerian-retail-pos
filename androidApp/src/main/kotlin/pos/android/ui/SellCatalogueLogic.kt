package pos.android.ui

import pos.domain.*

/** An exact code identifies one active selling choice. Ambiguous catalogues fail closed. */
internal fun resolveSellBarcode(products:List<Product>,units:List<SellingUnit>,text:String):CartLine {
    val code=text.trim()
    require(code.isNotEmpty() && code.length<=128 && code.none {it.isISOControl()}) {"Use a barcode of at most 128 printable characters."}
    val active=products.filterNot {it.archived}
    val matching=active.filter {it.barcode==code}.map {CartLine(it,Math.toIntExact(quantityScaleFactor(it.quantityPrecision)))} +
        units.filter {!it.archived && it.barcode==code}.map {unit ->
            val product=requireNotNull(active.singleOrNull {it.id==unit.productId}) {"This barcode's item is unavailable. Restore it under Stock."}
            CartLine(product,1,unit.id,unit.name,unit.priceMinor,unit.baseUnitsPerUnit)
        }
    require(matching.size<=1) {"This barcode matches more than one selling unit. Review its item and pack codes under Stock."}
    return requireNotNull(matching.singleOrNull()) {"No item matches this barcode. Search by name or add its barcode under Stock."}
}

/** Scanning changes quantity only; an agreed price/reason remains on its existing selling line. */
internal fun addSellBarcode(lines:List<CartLine>,option:CartLine):List<CartLine> {
    require(lines.map {it.key}.distinct().size==lines.size) {"The sale contains duplicate selling lines. Review it before scanning."}
    val previous=lines.singleOrNull {it.key==option.key} ?: return lines+option
    require(previous.unitPriceMinor==option.unitPriceMinor && previous.baseUnitsPerUnit==option.baseUnitsPerUnit && previous.sellingUnit==option.sellingUnit && previous.quantityPrecision==option.quantityPrecision && previous.product.unit==option.product.unit) {"This selling unit changed. Review the existing sale line before scanning more."}
    return lines.map {if(it.key==option.key) it.copy(quantity=Math.addExact(it.quantity,option.quantity),basketDiscountMinor=0) else it.copy(basketDiscountMinor=0)}
}

internal fun filterSellCatalogue(products:List<Product>,units:List<SellingUnit>,search:String,mode:String,category:String?,frequentIds:List<String>):List<Product> {
    val ranks=frequentIds.withIndex().associate {it.value to it.index}
    val matches=products.filter {product ->!product.archived && (mode!="favourites" || product.favourite) &&
        (mode!="frequent" || product.id in ranks) && (category==null || product.category==category) &&
        (product.matchesCatalogueSearch(search) || units.any {it.productId==product.id && !it.archived && (it.name.contains(search,true) || it.barcode?.contains(search.trim())==true)})}
    return if(mode=="frequent")matches.sortedBy {ranks[it.id]} else matches
}
