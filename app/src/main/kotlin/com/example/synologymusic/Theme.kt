package com.example.synologymusic

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Scheme = darkColorScheme(
    primary = Color(0xFF2EE06F), onPrimary = Color.Black,
    background = Color(0xFF121212), onBackground = Color.White,
    surface = Color(0xFF181818), onSurface = Color.White,
    surfaceVariant = Color(0xFF282828), onSurfaceVariant = Color(0xFFB3B3B3),
    secondaryContainer = Color(0xFF263A2E), onSecondaryContainer = Color.White,
    outline = Color(0xFF535353), outlineVariant = Color(0xFF2E2E2E),
    error = Color(0xFFFF6B6B),
)

@Composable fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Scheme) {
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground, content = content)
}
