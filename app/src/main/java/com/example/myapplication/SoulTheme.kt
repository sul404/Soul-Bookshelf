package com.example.myapplication

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

// The same Pure Black / Silver palette used by Soul Keyboard, with accessible action contrast.
fun soulColorScheme(dark: Boolean): ColorScheme {
    val bg = Color(if (dark) 0xFF111214 else 0xFFBFC4CB)
    val surface = Color(if (dark) 0xFF25272B else 0xFFE2E5E9)
    val text = Color(if (dark) 0xFFF4F5F7 else 0xFF24282D)
    val muted = Color(if (dark) 0xFFB1B5BB else 0xFF565D65)
    val accent = Color(if (dark) 0xFFD0D2D6 else 0xFF45494F)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (dark) Color(0xFF20242B) else Color.White,
        primaryContainer = surface, onPrimaryContainer = text,
        secondary = muted, onSecondary = if (dark) Color.Black else Color.White,
        secondaryContainer = surface, onSecondaryContainer = text,
        tertiary = accent, onTertiary = if (dark) Color.Black else Color.White,
        tertiaryContainer = surface, onTertiaryContainer = text,
        background = bg, onBackground = text, surface = surface, onSurface = text,
        surfaceVariant = surface, onSurfaceVariant = muted,
        surfaceContainer = surface, surfaceContainerLow = surface, surfaceContainerHigh = surface,
        surfaceContainerHighest = surface, surfaceContainerLowest = bg,
        outline = muted, outlineVariant = Color(if (dark) 0xFF45484E else 0xFF9099A5), surfaceTint = Color.Transparent)
}

@Composable fun SoulTheme(appearance: AppAppearance, content: @Composable () -> Unit) {
    val dark = when (appearance) { AppAppearance.SYSTEM -> isSystemInDarkTheme(); AppAppearance.DARK -> true; AppAppearance.LIGHT -> false }
    val context = LocalContext.current
    SideEffect { (context as? Activity)?.window?.let { w ->
        WindowCompat.getInsetsController(w, w.decorView).apply {
            isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
        }
    } }
    MaterialTheme(colorScheme = soulColorScheme(dark), content = content)
}

val SoulAccent: Color @Composable get() = MaterialTheme.colorScheme.primary
val SoulMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val SoulBackground: Color @Composable get() = MaterialTheme.colorScheme.background
