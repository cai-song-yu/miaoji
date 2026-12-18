package com.example.miaoji.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.miaoji.ledger.BookMonth
import com.example.miaoji.ui.theme.LocalPalette
import com.example.miaoji.ui.theme.Palette

// Only the illustrations are rasterized. Month, amounts and controls remain native.
@Composable
internal fun CardBackground(artwork: Int, modifier: Modifier) {
    Image(painterResource(artwork), null, modifier, contentScale = ContentScale.FillBounds)
}

@Composable
internal fun MonthCard(data: BookMonth, month: Int, hidden: Boolean, chooseMonth: () -> Unit) {
    val theme = LocalPalette.current
    val butter = theme == Palette.BUTTER
    val orbit = theme == Palette.ORBIT
    val mint = theme == Palette.MINT
    val pink = theme == Palette.PINK
    val total = currency(data.expense, hidden)
    val income = currency(data.income, hidden)
    val balance = currency(data.income - data.expense, hidden)
    val scale = LocalDensity.current.fontScale
    val shadow = theme.receipt.copy(alpha = .38f)
    BoxWithConstraints(Modifier.fillMaxWidth().shadow(7.dp, RoundedCornerShape(24.dp),
        ambientColor = shadow, spotColor = shadow)) {
        val width = maxWidth
        val wideText = scale > 1.32f || width < 270.dp ||
            maxOf(total.length, income.length, balance.length) * 8.4f * scale > width.value * (if (orbit) .365f else .39f)
        val dark = orbit || mint
        val caption = if (wideText && dark) Color.White else theme.caption
        @Composable fun date() {
            Row(Modifier.clickable(role = Role.Button, onClick = chooseMonth).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${month / 12} 年 ${month % 12 + 1} 月支出", color = caption,
                    fontWeight = FontWeight.Medium, fontSize = if (orbit && !wideText) 13.sp else 14.sp)
                BookIcon(Glyph.Down, tint = caption, sizeDp = 13.dp)
            }
        }
        @Composable fun fact(first: Boolean, modifier: Modifier) {
            val center = butter && !wideText
            val right = !first && mint && !wideText
            val align = when { center -> Alignment.CenterHorizontally; right -> Alignment.End; else -> Alignment.Start }
            Column(modifier, horizontalAlignment = align) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (theme == Palette.CLEAR) Spacer(Modifier.padding(end = 5.dp).size(6.dp)
                        .background(if (first) Color(0xFF17AA86) else Color(0xFF568AF2), CircleShape))
                    Text(if (first) "本月收入" else "本月结余", fontSize = 13.sp, lineHeight = 18.sp, color = caption)
                }
                FittedMoney(if (first) income else balance, 19.sp, Modifier.fillMaxWidth(), centered = center,
                    color = if (first && orbit) Color(0xFFA0F5CF) else theme.ink, smallSymbol = true, endAligned = right)
            }
        }
        if (wideText) {
            // Give unusually long amounts and accessibility fonts full rows.
            Column(Modifier.fillMaxWidth().background(if (dark) theme.receipt else when (theme) {
                Palette.BUTTER -> Color(0xFFFFF1D6)
                Palette.PINK -> Color(0xFFFFEEF0)
                else -> Color(0xFFE2EFFF)
            }).padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                date()
                FittedMoney(total, 40.sp, Modifier.fillMaxWidth(), color = theme.ink, smallSymbol = true)
                fact(true, Modifier.fillMaxWidth())
                fact(false, Modifier.fillMaxWidth())
            }
        } else {
            val h = (width * (186f / 350)).coerceIn(180.dp, 240.dp) * scale.coerceIn(1f, 1.32f)
            Box(Modifier.fillMaxWidth().height(h)) {
                CardBackground(theme.artwork, Modifier.matchParentSize())
                val left = if (butter) 0.dp else width * .06f
                Box(Modifier.align(if (butter) Alignment.TopCenter else Alignment.TopStart)
                    .padding(start = left, top = if (butter || pink || mint) 0.dp else 5.dp)) { date() }
                val y = when { butter -> .187f; pink -> .21f; orbit -> .28f; mint -> .211f; else -> .246f }
                val w = when { butter -> .94f; orbit -> .48f; mint -> .51f; else -> .62f }
                val size = when { butter -> 39.sp; pink -> 42.sp; else -> 45.sp }
                Box(Modifier.align(if (butter) Alignment.TopCenter else Alignment.TopStart)
                    .offset(left, h * y).width(width * w).height(h * if (butter) .25f else .30f),
                    contentAlignment = Alignment.CenterStart) {
                    FittedMoney(total, size, Modifier.fillMaxWidth(), centered = butter, color = theme.ink, smallSymbol = true)
                }
                if (orbit) {
                    Column(Modifier.align(Alignment.CenterEnd).padding(end = width * .04f)
                        .width(width * .37f).fillMaxHeight(.73f), verticalArrangement = Arrangement.SpaceBetween) {
                        fact(true, Modifier)
                        fact(false, Modifier)
                    }
                } else {
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = width * if (pink) .038f else .06f, vertical = h * if (pink) .068f else .09f),
                        horizontalArrangement = Arrangement.spacedBy(width * if (pink) .028f else .08f)) {
                        for (first in listOf(true, false)) {
                            val tile = if (pink) Modifier.background(Color(0xD9FFFCFB), RoundedCornerShape(16.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp) else Modifier
                            fact(first, Modifier.weight(1f).then(tile))
                        }
                    }
                }
            }
        }
    }
}
