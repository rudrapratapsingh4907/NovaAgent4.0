package com.nova.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgMidnight = Color(0xFF090B14)
val BgSurface = Color(0xFF111526)
val BgCard = Color(0xFF171C33)
val BgElevated = Color(0xFF1E2542)
val BorderSoft = Color(0xFF283154)

val AccentIndigo = Color(0xFF6366F1)
val AccentCyan = Color(0xFF38BDF8)
val AccentViolet = Color(0xFFA78BFA)
val SuccessGreen = Color(0xFF34D399)
val ErrorCoral = Color(0xFFF87171)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val NovaDarkScheme = darkColorScheme(
    primary = AccentIndigo,
    onPrimary = Color.White,
    secondary = AccentCyan,
    onSecondary = Color(0xFF06131F),
    tertiary = AccentViolet,
    background = BgMidnight,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgCard,
    onSurfaceVariant = TextSecondary,
    outline = BorderSoft,
    error = ErrorCoral
)

@Composable
fun NovaAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NovaDarkScheme,
        content = content
    )
}
