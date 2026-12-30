package com.tvwebdav.player.ui.theme

import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object NetflixColors {
    val Background = Color(0xFF141414)
    val Surface = Color(0xFF1F1F1F)
    val SurfaceElevated = Color(0xFF2B2B2B)
    val SurfaceOverlay = Color(0xE6141414)
    val Red = Color(0xFFE50914)
    val RedDark = Color(0xFFB20710)
    val White = Color(0xFFFFFFFF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextMuted = Color(0xFF7A7A7A)
    val BorderSubtle = Color(0xFF333333)
    val SuccessGreen = Color(0xFF46D369)
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val TvNetflixColorScheme = darkColorScheme(
    primary = NetflixColors.Red,
    onPrimary = NetflixColors.White,
    primaryContainer = NetflixColors.RedDark,
    onPrimaryContainer = NetflixColors.White,
    secondary = NetflixColors.White,
    onSecondary = NetflixColors.Background,
    background = NetflixColors.Background,
    onBackground = NetflixColors.TextPrimary,
    surface = NetflixColors.Surface,
    onSurface = NetflixColors.TextPrimary,
    surfaceVariant = NetflixColors.SurfaceElevated,
    onSurfaceVariant = NetflixColors.TextSecondary,
    border = NetflixColors.BorderSubtle
)

private val M3NetflixColorScheme = m3DarkColorScheme(
    primary = NetflixColors.Red,
    onPrimary = NetflixColors.White,
    secondary = NetflixColors.White,
    onSecondary = NetflixColors.Background,
    background = NetflixColors.Background,
    onBackground = NetflixColors.TextPrimary,
    surface = NetflixColors.Surface,
    onSurface = NetflixColors.TextPrimary,
    surfaceVariant = NetflixColors.SurfaceElevated,
    onSurfaceVariant = NetflixColors.TextSecondary,
    outline = NetflixColors.BorderSubtle
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WebFlixTvTheme(content: @Composable () -> Unit) {
    M3MaterialTheme(colorScheme = M3NetflixColorScheme) {
        MaterialTheme(
            colorScheme = TvNetflixColorScheme,
            content = content
        )
    }
}
