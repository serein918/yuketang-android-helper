package com.yuketang.helper.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val YktBlue = Color(0xFF4C6EF5)
val YktBlueDark = Color(0xFF3B5BDB)
val YktBlueLight = Color(0xFFEDF2FF)
val YktBg = Color(0xFFF5F7FA)
val YktSurface = Color(0xFFFFFFFF)
val YktTextPrimary = Color(0xFF1F2329)
val YktTextSecondary = Color(0xFF646A73)
val YktGreen = Color(0xFF00B578)
val YktOrange = Color(0xFFFF7D00)
val YktPurple = Color(0xFF722ED1)
val YktRed = Color(0xFFF53F3F)

private val LightColors = lightColorScheme(
    primary = YktBlue,
    onPrimary = Color.White,
    primaryContainer = YktBlueLight,
    onPrimaryContainer = YktBlueDark,
    secondary = YktPurple,
    background = YktBg,
    surface = YktSurface,
    onBackground = YktTextPrimary,
    onSurface = YktTextPrimary,
    onSurfaceVariant = YktTextSecondary,
    error = YktRed
)

@Composable
fun YuketangTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
