package com.lotlines.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lotlines.app.R

object LotLinesPalette {
    val Bg = Color(0xFF11100E)
    val Surface = Color(0xFF1A1916)
    val Surface2 = Color(0xFF24221D)
    val Fg = Color(0xFFF3EFE6)
    val Muted = Color(0xFF9A9488)
    val Faint = Color(0xFF6D685E)
    val Border = Color(0xFF2E2C27)
    val Accent = Color(0xFFD8D2C6)
    val AccentFg = Color(0xFF141311)

    // Blueprint drafting paper tokens
    val Paper = Color(0xFFEFE6D4)
    val PaperInk = Color(0xFF1C1A16)
    val Grid = Color(0xFFD4CBB6)
    val GridMajor = Color(0xFFB9AE96)
    val Wall = Color(0xFF2A2722)
    val WallInterior = Color(0xFF423D36)
    val Door = Color(0xFF6B5344)
    val Window = Color(0xFF4F6D78)
    val RoomFill = Color(0xFFE4D7BC)
    val Danger = Color(0xFFB4554A)
    val Ghost = Color(0xFF8A7F6C)
    val Success = Color(0xFF6A8E6E)
}

val DisplayFontFamily = FontFamily(
    Font(R.font.instrument_serif, FontWeight.Normal)
)

val SansFontFamily = FontFamily(
    Font(R.font.figtree, FontWeight.Normal),
    Font(R.font.figtree, FontWeight.Medium),
    Font(R.font.figtree, FontWeight.SemiBold),
    Font(R.font.figtree, FontWeight.Bold)
)

val MonoFontFamily = FontFamily(
    Font(R.font.ibm_plex_mono, FontWeight.Normal),
    Font(R.font.ibm_plex_mono, FontWeight.Medium)
)

private val LotLinesDarkScheme = darkColorScheme(
    primary = LotLinesPalette.Accent,
    onPrimary = LotLinesPalette.AccentFg,
    primaryContainer = LotLinesPalette.Surface2,
    onPrimaryContainer = LotLinesPalette.Fg,
    secondary = LotLinesPalette.Window,
    onSecondary = LotLinesPalette.Fg,
    secondaryContainer = LotLinesPalette.Surface2,
    onSecondaryContainer = LotLinesPalette.Fg,
    tertiary = LotLinesPalette.Door,
    onTertiary = LotLinesPalette.Fg,
    background = LotLinesPalette.Bg,
    onBackground = LotLinesPalette.Fg,
    surface = LotLinesPalette.Surface,
    onSurface = LotLinesPalette.Fg,
    surfaceVariant = LotLinesPalette.Surface2,
    onSurfaceVariant = LotLinesPalette.Muted,
    outline = LotLinesPalette.Border,
    outlineVariant = LotLinesPalette.Faint,
    error = LotLinesPalette.Danger,
    onError = LotLinesPalette.Fg
)

val LotLinesTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 28.sp,
        lineHeight = 32.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 24.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 22.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = MonoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = MonoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

val LotLinesShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun LotLinesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LotLinesDarkScheme,
        typography = LotLinesTypography,
        shapes = LotLinesShapes,
        content = content
    )
}
