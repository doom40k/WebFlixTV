package com.tvwebdav.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object MobileLightPalette {
    val Primary = Color(0xFFC62828)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFFFDAD6)
    val OnPrimaryContainer = Color(0xFF410002)

    val Secondary = Color(0xFF6B5778)
    val OnSecondary = Color(0xFFFFFFFF)
    val SecondaryContainer = Color(0xFFF3DAFF)
    val OnSecondaryContainer = Color(0xFF251431)

    val Tertiary = Color(0xFF9C5E14) // Warm lossless gold accent
    val OnTertiary = Color(0xFFFFFFFF)
    val TertiaryContainer = Color(0xFFFFE0B8)
    val OnTertiaryContainer = Color(0xFF331B00)

    val Background = Color(0xFFFAF9FC)
    val OnBackground = Color(0xFF1A1B20)
    val Surface = Color(0xFFFAF9FC)
    val OnSurface = Color(0xFF1A1B20)
    val SurfaceVariant = Color(0xFFEBE8F2)
    val OnSurfaceVariant = Color(0xFF4E4C59)

    val SurfaceContainerLowest = Color(0xFFFFFFFF)
    val SurfaceContainerLow = Color(0xFFF4F2F8)
    val SurfaceContainer = Color(0xFFEEEBF4)
    val SurfaceContainerHigh = Color(0xFFE8E4F0)
    val SurfaceContainerHighest = Color(0xFFE2DDE9)

    val Outline = Color(0xFF7D7988)
    val OutlineVariant = Color(0xFFD2CEDC)

    val ImageBadgeBg = Color(0xFFE0F2EC)
    val ImageBadgeFg = Color(0xFF156549)
    val AudioBadgeBg = Color(0xFFF3E4FA)
    val AudioBadgeFg = Color(0xFF722486)
    val LosslessBadgeBg = Color(0xFFFFEBC8)
    val LosslessBadgeFg = Color(0xFF8C5006)
    val VideoBadgeBg = Color(0xFFFFE2DF)
    val VideoBadgeFg = Color(0xFFB71C1C)
}

private val ExpressiveLightColorScheme = lightColorScheme(
    primary = MobileLightPalette.Primary,
    onPrimary = MobileLightPalette.OnPrimary,
    primaryContainer = MobileLightPalette.PrimaryContainer,
    onPrimaryContainer = MobileLightPalette.OnPrimaryContainer,
    secondary = MobileLightPalette.Secondary,
    onSecondary = MobileLightPalette.OnSecondary,
    secondaryContainer = MobileLightPalette.SecondaryContainer,
    onSecondaryContainer = MobileLightPalette.OnSecondaryContainer,
    tertiary = MobileLightPalette.Tertiary,
    onTertiary = MobileLightPalette.OnTertiary,
    tertiaryContainer = MobileLightPalette.TertiaryContainer,
    onTertiaryContainer = MobileLightPalette.OnTertiaryContainer,
    background = MobileLightPalette.Background,
    onBackground = MobileLightPalette.OnBackground,
    surface = MobileLightPalette.Surface,
    onSurface = MobileLightPalette.OnSurface,
    surfaceVariant = MobileLightPalette.SurfaceVariant,
    onSurfaceVariant = MobileLightPalette.OnSurfaceVariant,
    surfaceContainerLowest = MobileLightPalette.SurfaceContainerLowest,
    surfaceContainerLow = MobileLightPalette.SurfaceContainerLow,
    surfaceContainer = MobileLightPalette.SurfaceContainer,
    surfaceContainerHigh = MobileLightPalette.SurfaceContainerHigh,
    surfaceContainerHighest = MobileLightPalette.SurfaceContainerHighest,
    outline = MobileLightPalette.Outline,
    outlineVariant = MobileLightPalette.OutlineVariant
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val ExpressiveTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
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
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun WebFlixMobileTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ExpressiveLightColorScheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content
    )
}
