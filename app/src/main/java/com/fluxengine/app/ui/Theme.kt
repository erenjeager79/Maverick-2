package com.fluxengine.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Spec §15 palette
val FluxBackground = Color(0xFF090B10)
val FluxCard = Color(0xFF151922)
val FluxPrimary = Color(0xFF4388FF)
val FluxSpeed = Color(0xFF42D6A4)
val FluxText = Color(0xFFF1F5F9)

private val FluxDarkScheme = darkColorScheme(
    primary = FluxPrimary,
    onPrimary = Color.White,
    background = FluxBackground,
    onBackground = FluxText,
    surface = FluxCard,
    onSurface = FluxText,
    secondary = FluxSpeed,
    onSecondary = Color.Black,
    error = Color(0xFFFF6B6B),
)

/**
 * Single dark theme per spec (§15). The app is dark-only; [isSystemInDarkTheme]
 * is accepted so the signature stays conventional but colors never flip —
 * the spec fixes exact hex values.
 */
@Composable
fun FluxTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme()
    MaterialTheme(colorScheme = FluxDarkScheme, content = content)
}
