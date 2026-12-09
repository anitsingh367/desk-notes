@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package io.anit.desknotes.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.anit.desknotes.R

/**
 * The Nothing look: black and white, one red for "look here", flat surfaces
 * with thin borders, dot-matrix numbers, monospace capital labels.
 * Nothing's own fonts aren't free, so these are close free ones:
 * Doto (dots), Space Grotesk (text), Space Mono (labels).
 */
data class NPalette(
    val bg: Color,          // the page
    val surface: Color,     // cards, widgets, the back button
    val raised: Color,      // pressed / selected
    val border: Color,      // dividers
    val borderStrong: Color,// outlines of buttons and boxes
    val disabled: Color,
    val secondary: Color,
    val primary: Color,     // normal text
    val display: Color,     // headings, the white button
    val onDisplay: Color,   // text on the white button
    val red: Color = Color(0xFFD71921),
)

val NDark = NPalette(
    bg = Color(0xFF000000), surface = Color(0xFF111111), raised = Color(0xFF1A1A1A),
    border = Color(0xFF222222), borderStrong = Color(0xFF333333), disabled = Color(0xFF666666),
    secondary = Color(0xFF999999), primary = Color(0xFFE8E8E8), display = Color(0xFFFFFFFF),
    onDisplay = Color(0xFF000000),
)

val NLight = NPalette(
    bg = Color(0xFFF5F5F5), surface = Color(0xFFFFFFFF), raised = Color(0xFFF0F0F0),
    border = Color(0xFFE8E8E8), borderStrong = Color(0xFFCCCCCC), disabled = Color(0xFF999999),
    secondary = Color(0xFF666666), primary = Color(0xFF1A1A1A), display = Color(0xFF000000),
    onDisplay = Color(0xFFFFFFFF),
)

val LocalN = staticCompositionLocalOf { NDark }

/** Dot-matrix: big numbers and the odd headline only. */
val Dot = FontFamily(
    Font(R.font.doto, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Note text. */
val Grotesk = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.space_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.space_grotesk, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Small capital labels, buttons, numbers in lists. */
val Mono = FontFamily(
    Font(R.font.space_mono, FontWeight.Normal),
    Font(R.font.space_mono_bold, FontWeight.Bold),
)

/** An ALL CAPS label like "WORK" or "[SAVED]". */
fun label(color: Color, size: Int = 11) = TextStyle(
    fontFamily = Mono, fontSize = size.sp, letterSpacing = (size * 0.08f).sp, color = color,
)

@Composable
fun DeskNotesTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val n = if (dark) NDark else NLight
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        background = n.bg, surface = n.surface, surfaceVariant = n.raised, surfaceContainer = n.surface,
        surfaceContainerHigh = n.surface, surfaceContainerHighest = n.raised,
        onBackground = n.primary, onSurface = n.primary, onSurfaceVariant = n.secondary,
        primary = n.display, onPrimary = n.onDisplay, outline = n.borderStrong, outlineVariant = n.border,
        error = n.red,
    )
    val type = MaterialTheme.typography.let { t ->
        t.copy(
            bodyLarge = t.bodyLarge.copy(fontFamily = Grotesk),
            bodyMedium = t.bodyMedium.copy(fontFamily = Grotesk),
            bodySmall = t.bodySmall.copy(fontFamily = Grotesk),
            titleLarge = t.titleLarge.copy(fontFamily = Grotesk),
            titleMedium = t.titleMedium.copy(fontFamily = Grotesk),
            headlineSmall = t.headlineSmall.copy(fontFamily = Grotesk),
            labelLarge = t.labelLarge.copy(fontFamily = Mono, letterSpacing = 0.8.sp),
            labelMedium = t.labelMedium.copy(fontFamily = Mono),
            labelSmall = t.labelSmall.copy(fontFamily = Mono),
        )
    }
    CompositionLocalProvider(LocalN provides n) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}
