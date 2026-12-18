package com.example.miaoji.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.miaoji.R

// Some Android font sets supply just one Chinese weight. Use Noto Sans SC subsets for fixed labels.
internal val LedgerHeadings = FontFamily(
    Font(R.font.ledger_semibold, FontWeight.SemiBold), Font(R.font.ledger_bold, FontWeight.Bold)
)

val Typography = Typography(
    headlineLarge = TextStyle(fontFamily = LedgerHeadings, fontSize = 34.sp, lineHeight = 43.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.8).sp),
    titleMedium = TextStyle(fontFamily = LedgerHeadings, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.35).sp),
    titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.15).sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
)
