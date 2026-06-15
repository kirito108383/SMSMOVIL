package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
  primary = BentoPrimaryContainer,
  secondary = BentoSecondaryContainer,
  background = BentoOnBackground,
  surface = Color(0xFF2B2930),
  onBackground = BentoBackground,
  onSurface = BentoBackground
)

private val LightColorScheme = lightColorScheme(
  primary = BentoPrimary,
  onPrimary = BentoOnPrimary,
  primaryContainer = BentoPrimaryContainer,
  onPrimaryContainer = BentoOnPrimaryContainer,
  secondaryContainer = BentoSecondaryContainer,
  onSecondaryContainer = BentoOnSecondaryContainer,
  tertiaryContainer = BentoTertiaryContainer,
  background = BentoBackground,
  onBackground = BentoOnBackground,
  surface = BentoSurface,
  onSurface = BentoOnSurface,
  surfaceVariant = BentoSurface,
  onSurfaceVariant = BentoMutedText,
  outline = BentoOutline
)

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  // Disable dynamic color so that the Bento Grid theme branding is consistently preserved
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val context = LocalContext.current
      if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    darkTheme -> DarkColorScheme
    else -> LightColorScheme
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    content = content
  )
}
