package com.example.miaoji.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.Category
import com.example.miaoji.ui.theme.LedgerHeadings
import com.example.miaoji.ui.theme.Night
import com.example.miaoji.ui.theme.Palette
import com.example.miaoji.ui.theme.mintTheme

@Composable
internal fun BookSettings(
    palette: Palette, night: Night, hidden: Boolean, budget: Long, autoEnabled: Boolean, version: String,
    setHidden: (Boolean) -> Unit, appearance: () -> Unit,
    auto: () -> Unit, editBudget: () -> Unit, categories: () -> Unit, diagnosis: () -> Unit, about: () -> Unit,
    files: () -> Unit, memory: Boolean, setMemory: (Boolean) -> Unit,
    bottomSpace: Dp = sectionSpace
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start = pageInset, end = pageInset, bottom = bottomSpace)) {
        LedgerSectionTitle("显示")
        LedgerGroup {
            SettingRow(Glyph.Theme, "主题与外观", "${palette.label} · ${if (palette == Palette.MINT) Night.DARK.label else night.label}", appearance)
            RowRule(60)
            Row(Modifier.fillMaxWidth().toggleable(hidden, role = Role.Switch, onValueChange = setHidden)
                .heightIn(min = 56.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                SettingIcon(Glyph.Eye)
                Text("隐藏金额", Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall)
                LedgerToggle(hidden)
            }
        }
        LedgerSectionTitle("记账")
        LedgerGroup {
            SettingRow(Glyph.Scan, "自动记账", if (autoEnabled) "已开启" else "未开启", auto)
            RowRule(60)
            SettingRow(Glyph.Budget, "月度预算", if (budget > 0) currency(budget, hidden) else "未设置", editBudget)
            RowRule(60)
            Row(Modifier.fillMaxWidth().toggleable(memory, role = Role.Switch, onValueChange = setMemory)
                .heightIn(min = 62.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                SettingIcon(Glyph.Tag)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("智能记忆分类", style = MaterialTheme.typography.titleSmall)
                    Caption("同一账本内，按商户或备注沿用上次分类")
                }
                LedgerToggle(memory)
            }
            RowRule(60)
            SettingRow(Glyph.Tag, "分类设置", "${Category.entries.size} 类", categories)
        }
        LedgerSectionTitle("数据")
        LedgerGroup { SettingRow(Glyph.Archive, "账单与备份", "导入、导出与恢复", files) }
        LedgerSectionTitle("应用")
        LedgerGroup {
            SettingRow(Glyph.Check, "识别诊断", "服务状态", diagnosis)
            RowRule(60)
            SettingRow(Glyph.Book, "关于喵计", version, about)
        }
    }
}

@Composable
internal fun LedgerToggle(checked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val active = if (mintTheme) scheme.primary else Color(0xFF248661)
    val track by animateColorAsState(if (checked) active else scheme.outlineVariant,
        tween(160), label = "开关颜色")
    val knob = when {
        !mintTheme -> Color.White
        checked -> scheme.background
        else -> scheme.onSurfaceVariant
    }
    val thumb by animateDpAsState(if (checked) 20.dp else 2.dp, tween(160), label = "开关位置")
    Box(Modifier.size(44.dp, 26.dp).clip(CircleShape).background(track), contentAlignment = Alignment.CenterStart) {
        Spacer(Modifier.offset(x = thumb).size(22.dp).shadow(1.dp, CircleShape).background(knob, CircleShape))
    }
}

@Composable
private fun SettingIcon(icon: Glyph) {
    val fill = if (mintTheme) MaterialTheme.colorScheme.primaryContainer else Color(when (icon) {
        Glyph.Theme -> 0xFF7661B6
        Glyph.Eye -> 0xFF5F7088
        Glyph.Scan -> 0xFF306FD0
        Glyph.Budget -> 0xFF238674
        Glyph.Tag -> 0xFFC1773A
        else -> 0xFF63748C
    })
    Box(Modifier.size(30.dp).background(fill, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
        BookIcon(icon, tint = if (mintTheme) MaterialTheme.colorScheme.primary else Color.White, sizeDp = 18.dp)
    }
}

@Composable
internal fun SettingRow(icon: Glyph, title: String, subtitle: String, click: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click)) {
        val stacked = maxWidth < 285.dp || LocalDensity.current.fontScale > 1.25f || subtitle.length > 14
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontFamily = LedgerHeadings)
                if (stacked) Caption(subtitle)
            }
            if (!stacked) Caption(subtitle)
            BookIcon(Glyph.Next, tint = MaterialTheme.colorScheme.onSurfaceVariant, sizeDp = 12.dp)
        }
    }
}
