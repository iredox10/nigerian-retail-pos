package pos.android

import kotlin.test.*
import org.junit.Test
import pos.android.ui.salesBrowsePeriod
import pos.android.ui.stockBrowseRows
import pos.domain.Product

class AndroidBrowseFiltersTest {
    @Test fun stockFiltersCombineMetadataAndMeasuredThresholdWithoutIncludingArchivedGoods() {
        val low = Product("a","t","Rice","kg",100,1.125,reorderLevel=2,category="Food",favourite=true,quantityPrecision=3,stockScaled=1125)
        val available = low.copy(id="b",stock=2.001,stockScaled=2001)
        val archived = low.copy(id="c",archived=true)
        assertEquals(listOf(low),stockBrowseRows(listOf(low,available,archived),"Rice",false,true,true,"Food"))
        assertTrue(stockBrowseRows(listOf(archived),"",true,false,true,null).isEmpty())
        assertEquals(listOf(available),stockBrowseRows(listOf(available),"",false,false,false,null))
        assertTrue(stockBrowseRows(listOf(low),"",false,false,false,"Drinks").isEmpty())
    }
    @Test fun legacyFractionalOpeningStockDoesNotBecomeAnEmptyCount() {
        val fractional=Product("a","t","Old measured balance","piece",100,0.5,reorderLevel=0)
        assertTrue(stockBrowseRows(listOf(fractional),"",false,false,true,null).isEmpty())
    }
    @Test fun salesFiltersUseInclusiveWatDaysAndRejectPartialOrInvertedPeriods() {
        assertNull(salesBrowsePeriod("",""))
        val range=salesBrowsePeriod("2026-11-30","2026-11-30")!!
        assertFalse(range.contains("2026-11-29T22:59:59Z"))
        assertTrue(range.contains("2026-11-29T23:00:00Z"))
        assertTrue(range.contains("2026-11-30T22:59:59Z"))
        assertFalse(range.contains("2026-11-30T23:00:00Z"))
        assertFailsWith<IllegalArgumentException> {salesBrowsePeriod("2026-11-30","")}
        assertFailsWith<IllegalArgumentException> {salesBrowsePeriod("2026-11-30","2026-11-29")}
    }
}
