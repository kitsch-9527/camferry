package com.kitsch.gx85sync.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors =
    darkColorScheme(
        surface = Color(0xff141d17),
        onSurface = Color(0xffe2ece2),
        onSurfaceVariant = Color(0xffb8c9ba),
        primary = Color(0xffa2d6b5),
        onPrimary = Color(0xff123725),
        secondaryContainer = Color(0xff285840),
        onSecondaryContainer = Color(0xffddf6e5),
        surfaceVariant = Color(0xff293b2f),
        surfaceContainerHighest = Color(0xff202d24),
        outline = Color(0xff52665a),
        error = Color(0xffffb4a9),
        errorContainer = Color(0xff482725),
        surfaceContainer = Color(0xff202d24),
        background = Color(0xff141d17),
        onBackground = Color(0xffe2ece2),
        primaryContainer = Color(0xff285840),
        onPrimaryContainer = Color(0xffddf6e5),
        surfaceTint = Color(0xffa2d6b5),
        surfaceContainerLow = Color(0xff202d24),
        secondary = Color(0xffa2d6b5),
    )
private val LightColors =
    lightColorScheme(
        surface = Color(0xfff9faf5),
        onSurface = Color(0xff19241d),
        onSurfaceVariant = Color(0xff4e5e53),
        primary = Color(0xff265c43),
        onPrimary = Color(0xffffffff),
        secondaryContainer = Color(0xffccebd5),
        onSecondaryContainer = Color(0xff173f2c),
        surfaceVariant = Color(0xffe7f0e5),
        surfaceContainerHighest = Color(0xffeef2ea),
        outline = Color(0xffbac8bc),
        error = Color(0xff8e3228),
        errorContainer = Color(0xfffbe8e4),
        surfaceContainer = Color(0xffeef3eb),
        background = Color(0xfff9faf5),
        onBackground = Color(0xff19241d),
        primaryContainer = Color(0xffccebd5),
        onPrimaryContainer = Color(0xff173f2c),
        surfaceTint = Color(0xff265c43),
        surfaceContainerLow = Color(0xffeef2ea),
        secondary = Color(0xff265c43),
    )

@Composable
fun Gx85SyncTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
