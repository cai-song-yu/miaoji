package com.example.miaoji.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.miaoji.R
import com.example.miaoji.ledger.Book
import com.example.miaoji.ui.theme.LedgerHeadings

@Composable
internal fun BrandTile(size: Dp) {
    val shape = RoundedCornerShape(28)
    Box(Modifier.size(size).background(colorResource(R.color.brand_ink), shape)
        .border(1.dp, Color.White.copy(alpha = .18f), shape), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_miaoji_cat), null, Modifier.fillMaxSize(), tint = Color.White)
    }
}

@Composable
internal fun BrandHeader(book: Book, books: () -> Unit, search: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = pageInset, end = 12.dp, top = 4.dp, bottom = 2.dp)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        BrandTile(30.dp)
        Text("喵计", Modifier.padding(start = 7.dp), color = scheme.onSurface, fontSize = 18.sp, fontFamily = LedgerHeadings, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = books)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(book.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            BookIcon(Glyph.Down, tint = scheme.onSurfaceVariant, sizeDp = 13.dp)
        }
        TextButton(onClick = search, contentPadding = PaddingValues(horizontal = 6.dp)) {
            BookIcon(Glyph.Search, "搜索账目", sizeDp = 15.dp)
            Spacer(Modifier.width(4.dp))
            Text("查询", fontSize = 13.sp)
        }
    }
}

@Composable
internal fun BookNavigation(tab: MainTab, select: (MainTab) -> Unit, manual: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val fade = Brush.verticalGradient(0f to scheme.background.copy(alpha = 0f),
        .35f to scheme.background.copy(alpha = .88f), 1f to scheme.background)
    val glass = Brush.verticalGradient(listOf(scheme.surface.copy(alpha = .97f), scheme.surface.copy(alpha = .90f)))
    Box(Modifier.fillMaxWidth().background(fade).padding(horizontal = 20.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = if (manual == null) 288.dp else 384.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NavigationTabs(tab, select, glass, Modifier.weight(1f))
            if (manual != null) {
                Button(onClick = manual, shape = CircleShape,
                    modifier = Modifier.heightIn(min = 52.dp).widthIn(min = 88.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("记一笔", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun NavigationTabs(tab: MainTab, select: (MainTab) -> Unit, glass: Brush, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(modifier
        .shadow(8.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(CircleShape).background(glass).border(.7.dp, scheme.outlineVariant.copy(alpha = .8f), CircleShape)
        .padding(4.dp)) {
        val width = maxWidth / MainTab.entries.size
        val x by animateDpAsState(width * tab.ordinal, tween(190), label = "当前页面")
        Box(Modifier.matchParentSize()) {
            Spacer(Modifier.offset(x = x).width(width).fillMaxHeight().background(scheme.primaryContainer, CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            MainTab.entries.forEach { item ->
                val active = item == tab
                val tint = if (active) scheme.primary else scheme.onSurfaceVariant
                Column(Modifier.weight(1f).clip(CircleShape).selectable(active, role = Role.Tab) { select(item) }
                    .heightIn(min = 48.dp).padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    BookIcon(item.icon, tint = tint, sizeDp = 20.dp)
                    Text(item.title, color = tint, fontSize = 11.sp, lineHeight = 16.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
