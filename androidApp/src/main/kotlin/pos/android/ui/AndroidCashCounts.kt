package pos.android.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import pos.domain.*
import pos.ui.components.*

@Composable
internal fun AndroidCashCountFields(inputs: Map<Long, String>, change: (Map<Long, String>) -> Unit) {
    Text("Enter whole numbers of notes or coins. Blank rows mean none; enter 0 in a row to explicitly count an empty drawer.")
    (nairaBanknotesMinor + nairaCoinsMinor).forEach { denomination ->
        PosTextField(inputs[denomination].orEmpty(), { change(inputs + (denomination to it)) }, "${money(denomination)} · number of ${if (denomination in nairaBanknotesMinor) "notes" else "coins"}")
    }
    val count = cashCountFromInputs(inputs)
    if (count == null) Text("Count total not ready. Enter a whole count, without fractions, signs or grouping.")
    else LabelValueRow("Physical count total", money(count.totalMinor), emphasized = true)
}

@Composable
internal fun AndroidSavedCashCount(title: String, count: CashCount?) {
    if (count == null) return
    Text(title, style = MaterialTheme.typography.titleSmall)
    if (count.counts.isEmpty()) Text("Explicit zero cash count")
    count.counts.toSortedMap(reverseOrder()).forEach { (denomination, pieces) ->
        LabelValueRow("$pieces × ${money(denomination)}", money(Math.multiplyExact(denomination, pieces)))
    }
    LabelValueRow("Saved count total", money(count.totalMinor))
}
