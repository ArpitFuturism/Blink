package com.blink.randomcall.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val BlinkColorScheme = darkColorScheme(
    primary = Signal,
    onPrimary = Ink,
    secondary = Mist,
    onSecondary = Ink,
    background = Ink,
    onBackground = Fog,
    surface = InkElevated,
    onSurface = Fog,
    error = Ember,
    onError = Fog
)

@Composable
fun BlinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BlinkColorScheme,
        typography = BlinkTypography,
        content = content
    )
}
