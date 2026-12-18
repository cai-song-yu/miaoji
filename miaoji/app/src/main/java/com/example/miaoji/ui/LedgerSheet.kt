package com.example.miaoji.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LedgerSheet(
    title: String, onClose: () -> Unit, closeLabel: String = "关闭", enabled: Boolean = true,
    secure: Boolean = false, footer: (@Composable () -> Unit)? = null,
    headerIcon: Glyph? = null, iconClose: Boolean = headerIcon != null, content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = enabled,
        sheetMaxWidth = 560.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.background, contentColor = colors.onSurface,
        scrimColor = Color.Black.copy(alpha = .34f),
        properties = ModalBottomSheetProperties(
            securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
            shouldDismissOnBackPress = enabled, shouldDismissOnClickOutside = enabled
        ),
        dragHandle = {
            Spacer(Modifier.padding(top = 9.dp, bottom = 5.dp).size(34.dp, 4.dp)
                .background(colors.onSurfaceVariant.copy(alpha = .37f), CircleShape))
        }
    ) {
        Row(Modifier.fillMaxWidth().padding(start = pageInset, end = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (headerIcon != null) {
                Box(Modifier.size(36.dp).background(colors.primaryContainer, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    BookIcon(headerIcon, tint = colors.primary, sizeDp = 19.dp)
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (iconClose) {
                IconButton(enabled = enabled, onClick = onClose) {
                    Box(Modifier.size(30.dp).background(colors.onSurface.copy(alpha = .07f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        BookIcon(Glyph.Close, closeLabel, colors.onSurfaceVariant, 17.dp)
                    }
                }
            } else TextButton(enabled = enabled, onClick = onClose) {
                Text(closeLabel, color = colors.onSurfaceVariant)
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(start = pageInset, end = pageInset, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        if (footer != null) {
            HorizontalDivider(thickness = .5.dp, color = colors.outlineVariant)
            Box(Modifier.fillMaxWidth().padding(horizontal = pageInset, vertical = 10.dp)) { footer() }
        }
    }
}

@Composable
internal fun SheetButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, destructive: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled,
        shape = RoundedCornerShape(15.dp),
        colors = if (destructive) ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
            else ButtonDefaults.buttonColors()) { Text(text) }
}

@Composable
internal fun LedgerTabs(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(scheme.outlineVariant.copy(alpha = .62f))
        .selectableGroup().padding(3.dp)) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                .background(if (active) scheme.surface else Color.Transparent)
                .selectable(active, role = Role.Tab) { select(index) }.heightIn(min = 42.dp)
                .padding(horizontal = 3.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (active) scheme.primary else scheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

internal val fieldShape = RoundedCornerShape(15.dp)

@Composable
internal fun ledgerFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surface, unfocusedContainerColor = scheme.surface,
        unfocusedBorderColor = scheme.outlineVariant, focusedBorderColor = scheme.primary
    )
}
