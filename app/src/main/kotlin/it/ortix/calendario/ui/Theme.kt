package it.ortix.calendario.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import it.ortix.calendario.data.Repo

/** Colori comuni delle app Ortix (stile-ortix/colori.json); i fondi dei contenitori sono gradini fra surface e surfaceVariant. */
internal val light = lightColorScheme(
    primary = Color(0xFF2E7D23), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFC9EDB2), onPrimaryContainer = Color(0xFF0F2E0A),
    secondary = Color(0xFF4B6344), onSecondary = Color(0xFFFFFFFF), secondaryContainer = Color(0xFFDDEBD5), onSecondaryContainer = Color(0xFF132010),
    background = Color(0xFFF8FBF5), onBackground = Color(0xFF18181B), surface = Color(0xFFFFFFFF), onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFE6ECE1), onSurfaceVariant = Color(0xFF43493F), outline = Color(0xFF72796E), error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF), tertiary = Color(0xFF2E7D23), onTertiary = Color(0xFFFFFFFF), outlineVariant = Color(0xFFD5DBD0),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF8FBF5), surfaceContainer = Color(0xFFF2F6EE), surfaceContainerHigh = Color(0xFFEFF4EB),
    surfaceContainerHighest = Color(0xFFECF1E8), surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE6ECE1), surfaceTint = Color(0xFF2E7D23),
    inverseSurface = Color(0xFF2A2C2B), inverseOnSurface = Color(0xFFECEFEA), inversePrimary = Color(0xFF8FD86E),
)
internal val dark = darkColorScheme(
    primary = Color(0xFF8FD86E), onPrimary = Color(0xFF0B2A06), primaryContainer = Color(0xFF1C5216), onPrimaryContainer = Color(0xFFC9EDB2),
    secondary = Color(0xFFB4CCA8), onSecondary = Color(0xFF20351A), secondaryContainer = Color(0xFF364B2F), onSecondaryContainer = Color(0xFFDDEBD5),
    background = Color(0xFF111113), onBackground = Color(0xFFECEFEA), surface = Color(0xFF18181B), onSurface = Color(0xFFECEFEA),
    surfaceVariant = Color(0xFF2A2C2B), onSurfaceVariant = Color(0xFFC3C9BD), outline = Color(0xFF8C9388), error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005), tertiary = Color(0xFF8FD86E), onTertiary = Color(0xFF0B2A06), outlineVariant = Color(0xFF3A3D3A),
    surfaceContainerLowest = Color(0xFF111113), surfaceContainerLow = Color(0xFF1D1E1F), surfaceContainer = Color(0xFF212223), surfaceContainerHigh = Color(0xFF252728),
    surfaceContainerHighest = Color(0xFF2A2C2B), surfaceBright = Color(0xFF2A2C2B), surfaceDim = Color(0xFF111113), surfaceTint = Color(0xFF8FD86E),
    inverseSurface = Color(0xFFFFFFFF), inverseOnSurface = Color(0xFF18181B), inversePrimary = Color(0xFF2E7D23),
)

@Composable
fun isDark() = when (Repo.settings.theme) { "chiaro" -> false; "scuro" -> true; else -> isSystemInDarkTheme() }

@Composable
fun OrtixTheme(content: @Composable () -> Unit) = MaterialTheme(if (isDark()) dark else light, content = content)

fun Color.onIt() = if (luminance() > 0.45f) Color(0xFF1F1F1F) else Color.White
