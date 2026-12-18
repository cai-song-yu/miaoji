package com.example.miaoji.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import com.example.miaoji.ui.theme.amountInk
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.Money

private val zeroBudget = Regex("""0(?:\.0{1,2})?""")

@Composable
internal fun BudgetSheet(budget: Long, cancel: () -> Unit, save: (Long) -> Unit) {
    var input by rememberSaveable { mutableStateOf(if (budget > 0) Money.format(budget) else "") }
    val value = if (input.isEmpty() || zeroBudget.matches(input)) 0L else Money.parse(input)
    LedgerSheet("月度预算", cancel, closeLabel = "取消", headerIcon = Glyph.Budget, secure = true,
        footer = { SheetButton("保存预算", { value?.let(save) }, enabled = value != null) }) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            val width = (maxWidth.value - 76f) / LocalDensity.current.fontScale
            val size = (width / (.62f * input.length.coerceAtLeast(4))).coerceIn(16f, 34f)
            OutlinedTextField(
                value = input, onValueChange = { input = it.trim() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)
                    .semantics { contentDescription = "预算金额（元）" },
                singleLine = true, shape = fieldShape, colors = ledgerFieldColors(),
                textStyle = MaterialTheme.typography.headlineMedium.copy(fontSize = size.sp,
                    color = MaterialTheme.colorScheme.amountInk, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                leadingIcon = { Text("¥", fontSize = 23.sp, fontWeight = FontWeight.Medium) },
                placeholder = { Text("0.00", fontSize = size.sp) },
                isError = value == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        if (value == null) Text("请输入有效金额，最多 9 位整数和 2 位小数",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}
