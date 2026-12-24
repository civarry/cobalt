package com.imessagepx.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val IMessageBlue = Color(0xFF007AFF)
val IMessageBlueLightTop = Color(0xFF2896FF)
val IMessageBlueDark = Color(0xFF0A84FF)
val IMessageGreen = Color(0xFF34C759)
val BubbleGrayLight = Color(0xFFE9E9EB)
val BubbleGrayDark = Color(0xFF262629)
val OnlineGreen = Color(0xFF34C759)
val GroupedBgLight = Color(0xFFF2F2F7)
val GroupedBgDark = Color(0xFF000000)
val GroupedCardLight = Color(0xFFFFFFFF)
val GroupedCardDark = Color(0xFF1C1C1E)

private val LightColors = lightColorScheme(
    primary = IMessageBlue,
    onPrimary = Color.White,
    secondary = BubbleGrayLight,
    onSecondary = Color(0xFF111114),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111114),
    surface = Color(0xFFF9F9FB),
    onSurface = Color(0xFF111114),
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6C6C70),
    outline = Color(0xFFD1D1D6),
)

private val DarkColors = darkColorScheme(
    primary = IMessageBlueDark,
    onPrimary = Color.White,
    secondary = BubbleGrayDark,
    onSecondary = Color(0xFFF5F5F7),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF111113),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF98989D),
    outline = Color(0xFF38383A),
)

@Composable
fun IMessagePXTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
