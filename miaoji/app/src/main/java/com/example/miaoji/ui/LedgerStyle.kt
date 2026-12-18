package com.example.miaoji.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.example.miaoji.ui.theme.mintTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*

internal val pageInset = 20.dp
internal val summaryInset = 12.dp
private val summaryShape = RoundedCornerShape(28.dp)

@Composable
internal fun Modifier.summaryCard() = fillMaxWidth()
    .shadow(7.dp, summaryShape, ambientColor = MaterialTheme.colorScheme.primary,
        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .55f))
    .clip(summaryShape)

// Clip the viewport, not the moving rows, so all four corners stay in place.
@Composable
internal fun PinnedLedger(
    bottomSpace: Dp,
    list: LazyListState = rememberLazyListState(),
    inset: Dp = summaryInset,
    controls: (@Composable () -> Unit)? = null,
    summary: @Composable () -> Unit,
    rows: LazyListScope.() -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxSize().padding(bottom = bottomSpace)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = inset)
            .padding(top = 6.dp, bottom = if (controls == null) 14.dp else 10.dp)
            .scrollable(list, Orientation.Vertical, reverseDirection = true)) {
            summary()
        }
        if (controls != null) Column(Modifier.padding(horizontal = pageInset)) { controls() }
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = pageInset)
            .clip(panelShape).background(surface).drawWithContent {
                drawContent()
                val edge = minOf(12.dp.toPx(), size.height / 5)
                if (edge > 0f && list.canScrollBackward) {
                    drawRect(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)), endY = edge),
                        size = Size(size.width, edge))
                }
                if (edge > 0f && list.canScrollForward) {
                    val top = size.height - edge
                    drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface), startY = top),
                        topLeft = Offset(0f, top), size = Size(size.width, edge))
                }
            }) {
            LazyColumn(Modifier.fillMaxWidth(), state = list, content = rows)
        }
    }
}

internal val sectionSpace = 24.dp
internal val panelShape = RoundedCornerShape(22.dp)

@Composable
internal fun LedgerGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val card = modifier.fillMaxWidth().clip(panelShape)
    val panel = if (mintTheme) card.background(Brush.linearGradient(listOf(Color(0xFF142120), scheme.surface)))
        .border(1.dp, scheme.outlineVariant, panelShape) else card.background(scheme.surface)
    Column(panel, content = content)
}

@Composable
internal fun LedgerSectionTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        action?.invoke()
    }
}

@Composable
internal fun FittedMoney(
    value: String, maxSize: TextUnit, modifier: Modifier = Modifier, centered: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurface, smallSymbol: Boolean = false, endAligned: Boolean = false
) {
    val minimum = if (LocalDensity.current.fontScale > 1.4f) 16.sp else 13.sp
    val amount = buildAnnotatedString {
        if (smallSymbol && value.startsWith("¥")) {
            withStyle(SpanStyle(fontSize = .62.em)) { append("¥ ") }
            append(value.drop(1))
        } else append(value)
    }
    BasicText(amount, modifier, maxLines = 1, softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = minimum, maxFontSize = maxSize, stepSize = 1.sp),
        style = MaterialTheme.typography.bodyLarge.copy(
            color = color, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
            letterSpacing = (-.025).em, lineHeight = TextUnit.Unspecified,
            textAlign = if (centered) TextAlign.Center else if (endAligned) TextAlign.End else TextAlign.Start
        ))
}
