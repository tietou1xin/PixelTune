package com.pixeltune.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 深色基底 + 紫/青/蓝强调色，避免廉价霓虹感
val Ink = Color(0xFF0B0B12)
val Surface1 = Color(0xFF14141F)
val Surface2 = Color(0xFF1D1D2B)
val Surface3 = Color(0xFF262638)
val Violet = Color(0xFF9B7BFF)
val Cyan = Color(0xFF4FE3E0)
val Blue = Color(0xFF6AA8FF)
val Coral = Color(0xFFFF8FA3)
val TextPrimary = Color(0xFFEDEDF7)
val TextSecondary = Color(0xFF9A9AB2)
val Outline = Color(0xFF33334A)

private val PixelScheme = darkColorScheme(
    primary = Violet,
    onPrimary = Color(0xFF12081F),
    primaryContainer = Color(0xFF2E2352),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Cyan,
    onSecondary = Color(0xFF04201F),
    secondaryContainer = Color(0xFF10363A),
    onSecondaryContainer = Color(0xFFC8FFFD),
    tertiary = Blue,
    onTertiary = Color(0xFF05142B),
    background = Ink,
    onBackground = TextPrimary,
    surface = Surface1,
    onSurface = TextPrimary,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextSecondary,
    outline = Outline,
    outlineVariant = Color(0xFF252538),
    error = Coral,
    onError = Color(0xFF2B0710)
)

val AppTypography = Typography().let { base ->
    Typography(
        displaySmall = base.displaySmall.copy(
            fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp
        ),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
        bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            letterSpacing = 1.sp
        )
    )
}

@Composable
fun PixelTuneTheme(content: @Composable () -> Unit) {
    // 固定深色：产品定位为复古深色主题
    MaterialTheme(
        colorScheme = PixelScheme,
        typography = AppTypography
    ) {
        // 用 Surface 提供深色基底与正确的 LocalContentColor，
        // 否则直接放在 Box 里的 Text 会继承黑色，出现低对比度标题。
        Surface(color = Ink, contentColor = TextPrimary) {
            content()
        }
    }
}
