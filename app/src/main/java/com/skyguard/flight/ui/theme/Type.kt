package com.skyguard.flight.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.skyguard.flight.R

/** Весь текст, коды аэропортов и числа. */
internal val TextFamily = FontFamily(
    Font(R.font.commissioner_light, FontWeight.Light),
    Font(R.font.commissioner_regular, FontWeight.Normal),
    Font(R.font.commissioner_medium, FontWeight.Medium),
    Font(R.font.commissioner_semibold, FontWeight.SemiBold),
    Font(R.font.commissioner_bold, FontWeight.Bold),
)

/** Только заголовки экранов, разделов и окон. */
internal val TitleFamily = FontFamily(
    Font(R.font.source_serif_regular, FontWeight.Normal),
    Font(R.font.source_serif_semibold, FontWeight.SemiBold),
    Font(R.font.source_serif_bold, FontWeight.Bold),
)

private fun title(size: TextUnit, line: TextUnit) =
    TextStyle(fontFamily = TitleFamily, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = line)

private fun text(size: TextUnit, line: TextUnit, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = TextFamily, fontWeight = weight, fontSize = size, lineHeight = line)

/** Единая шкала размеров: 12, 13, 14, 16, 18, 20, 22, 24, 28, 36, 42. Мельче 12 sp текста нет. */
internal val SkyTypography = Typography(
    displayLarge = title(42.sp, 48.sp),
    displayMedium = title(36.sp, 42.sp),
    displaySmall = title(28.sp, 34.sp),
    headlineLarge = title(28.sp, 34.sp),
    headlineMedium = title(24.sp, 30.sp),
    headlineSmall = title(22.sp, 28.sp),
    titleLarge = title(20.sp, 26.sp),
    titleMedium = text(16.sp, 22.sp, FontWeight.SemiBold),
    titleSmall = text(14.sp, 20.sp, FontWeight.SemiBold),
    bodyLarge = text(16.sp, 24.sp),
    bodyMedium = text(14.sp, 20.sp),
    bodySmall = text(13.sp, 18.sp),
    labelLarge = text(14.sp, 20.sp, FontWeight.SemiBold),
    labelMedium = text(12.sp, 16.sp, FontWeight.Medium),
    labelSmall = text(12.sp, 16.sp, FontWeight.Medium),
)
