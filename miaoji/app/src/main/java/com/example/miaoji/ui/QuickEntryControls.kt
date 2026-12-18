package com.example.miaoji.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.miaoji.ui.theme.mintTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import com.example.miaoji.R
import com.example.miaoji.ledger.*

private val payments = mapOf(PaymentReceipt.WECHAT to R.drawable.pay_wechat,
    PaymentReceipt.ALIPAY to R.drawable.pay_alipay, "cash" to R.drawable.pay_cash, "other" to R.drawable.pay_other)

@Composable
internal fun PaymentMark(payment: String, large: Boolean = false) {
    val cash = payment == "cash"
    val width = if (cash) { if (large) 44 else 25 } else { if (large) 30 else 17 }
    Image(painterResource(payments.getValue(payment)), null, Modifier.width(width.dp), alpha = if (large) 1f else .78f)
}

@Composable
internal fun PaymentChoices(selected: String, choose: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(17.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (key in payments.keys) {
            val on = selected == key
            Box(Modifier.weight(1f).height(56.dp).clip(shape)
                .background(if (on) scheme.primaryContainer else scheme.background)
                .then(if (on) Modifier.border(1.5.dp, scheme.primary, shape) else Modifier)
                .semantics { contentDescription = walletName(key) }
                .clickable(role = Role.Button) { choose(key) }, contentAlignment = Alignment.Center) {
                PaymentMark(key, large = true)
            }
        }
    }
}

@Composable
internal fun Modifier.entryField(focused: Boolean = false): Modifier {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    return shadow(6.dp, shape, ambientColor = scheme.primary.copy(alpha = .3f),
        spotColor = if (mintTheme) Color.Black else scheme.primary.copy(alpha = .33f)).background(scheme.surface, shape)
        .border(if (focused) 1.5.dp else 1.dp,
            if (focused) scheme.primary else lerp(scheme.outlineVariant, scheme.primary, .09f), shape)
}

private val quickCategories = subcategoryPaths.keys.toList()
private val foodColors = listOf(Color(0xFFC07A32), Color(0xFF397CB9), Color(0xFFB56C53), Color(0xFF7064B0),
    Color(0xFFAD6B93), Color(0xFF95644C), Color(0xFF398974), Color(0xFFBF7F42))

@Composable
internal fun QuickCategories(category: Category, child: String, matched: Boolean, select: (Category, String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val index = quickCategories.indexOf(category)
    val focus = LocalFocusManager.current
    val highlight = remember { Animatable(0f) }
    BoxWithConstraints {
        val width = maxWidth
        LaunchedEffect(index, matched, child, width) {
            highlight.snapTo(0f)
            if (index < 0) { expanded = false; return@LaunchedEffect }
            val target = with(density) { ((58 * index + 22).dp - width / 2).roundToPx() }.coerceAtLeast(0)
            if (matched) {
                expanded = false
                scroll.animateScrollTo(target, tween(190))
                highlight.snapTo(.25f)
                highlight.animateTo(0f, tween(360))
            } else if (!expanded) scroll.scrollTo(target)
        }
        Column {
            Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (item in quickCategories) {
                    val on = item == category
                    val ink = if (on) scheme.primary else item.color()
                    Column(Modifier.width(44.dp).heightIn(min = 70.dp).clip(shape)
                        .clickable(role = Role.Button) {
                            expanded = !on || !expanded
                            select(item, if (on) child else "")
                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(42.dp).background(if (on) lerp(ink, scheme.surface, highlight.value) else ink.copy(alpha = .13f), shape),
                            contentAlignment = Alignment.Center) {
                            BookIcon(item.glyph(), tint = if (on) scheme.onPrimary else ink, sizeDp = 23.dp)
                        }
                        Text(if (item == Category.VIDEO) "影视" else item.label,
                            Modifier.padding(top = 5.dp), color = if (on) ink else scheme.onSurface, fontSize = 13.sp)
                    }
                }
            }
            if (!expanded && index >= 0 && child.isNotBlank()) {
                CategoryResult(category, child, Modifier.align(Alignment.CenterHorizontally)) {
                    focus.clearFocus()
                    expanded = true
                }
            }
            AnimatedVisibility(expanded && index >= 0, enter = expandVertically(tween(180), Alignment.Top),
                exit = shrinkVertically(tween(180), Alignment.Top)) {
                Column {
                    val start = (58 * index + 21).dp - with(density) { scroll.value.toDp() }
                    Box(Modifier.height(12.dp)) {
                        if (start in 6.dp..(width - 6.dp))
                            Spacer(Modifier.offset(x = start).size(2.dp, 12.dp).background(scheme.primary.copy(alpha = .4f)))
                    }
                    Subcategories(category, child) { select(category, it) }
                }
            }
        }
    }
}

@Composable
internal fun Subcategories(category: Category, child: String, choose: (String) -> Unit) {
    if (category.subcategories.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth().background(lerp(scheme.surface, scheme.primaryContainer, .52f),
        RoundedCornerShape(18.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        category.subcategories.chunked(4).forEachIndexed { row, group ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.forEachIndexed { col, name ->
                    val on = name == child
                    val tone = when {
                        category != Category.FOOD -> category.color()
                        mintTheme -> lerp(foodColors[row * 4 + col], scheme.onSurface, .32f)
                        else -> foodColors[row * 4 + col]
                    }
                    Column(Modifier.weight(1f).heightIn(min = 56.dp).clip(shape)
                        .then(if (on) Modifier.background(scheme.surface).border(1.dp, scheme.primary.copy(alpha = .25f), shape) else Modifier)
                        .clickable(role = Role.Button) { choose(if (on) "" else name) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        PathIcon(subcategoryPaths.getValue(category)[row * 4 + col], if (on) scheme.primary else lerp(tone, scheme.onSurface, .12f),
                            21.dp, filled = true)
                        Text(name, fontSize = 13.sp, color = if (on) scheme.primary else scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
