package com.blinkcare.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val TealPrimary = Color(0xFF0F766E)
val TealLight = Color(0xFF5EEAD4)
val TealContainerLight = Color(0xFFCCFBF1)
val TealContainerDark = Color(0xFF134E4A)

val SageBackgroundLight = Color(0xFFF3F9F8)
val SageSurfaceLight = Color(0xFFFFFFFF)
val SageSurfaceVariantLight = Color(0xFFE6F2F0)

val NightBackgroundDark = Color(0xFF0B1414)
val NightSurfaceDark = Color(0xFF132020)
val NightSurfaceVariantDark = Color(0xFF1B2D2D)

val AmberWarm = Color(0xFFF59E0B)
val CoralGentle = Color(0xFFFB7185)

private val LightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = Color(0xFF063A36),
    secondary = Color(0xFF0E7490),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = AmberWarm,
    background = SageBackgroundLight,
    onBackground = Color(0xFF0F2020),
    surface = SageSurfaceLight,
    onSurface = Color(0xFF0F2020),
    surfaceVariant = SageSurfaceVariantLight,
    onSurfaceVariant = Color(0xFF47605E),
    outline = Color(0xFFC5DBD8)
)

private val DarkColors = darkColorScheme(
    primary = TealLight,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = TealContainerDark,
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF67E8F9),
    onSecondary = Color(0xFF083344),
    secondaryContainer = Color(0xFF164E63),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = AmberWarm,
    background = NightBackgroundDark,
    onBackground = Color(0xFFECFDFB),
    surface = NightSurfaceDark,
    onSurface = Color(0xFFECFDFB),
    surfaceVariant = NightSurfaceVariantDark,
    onSurfaceVariant = Color(0xFF99B8B5),
    outline = Color(0xFF2B4342)
)

private val BlinkTypography = Typography(
    displayMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 50.sp,
        letterSpacing = (-1).sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun BlinkCareTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = BlinkTypography,
        content = content
    )
}
