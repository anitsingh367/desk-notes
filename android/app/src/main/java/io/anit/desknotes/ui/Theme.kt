package io.anit.desknotes.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Note colours, the same as the desktop app: paper, header strip, ink. */
data class NoteColor(val name: String, val paper: Color, val strip: Color, val ink: Color, val fold: Color)

val NOTE_COLORS = listOf(
    NoteColor("yellow", Color(0xFFFFF59A), Color(0xFFF5E57A), Color(0xFF2B2A26), Color(0xFFE3CC52)),
    NoteColor("pink", Color(0xFFFFD6E5), Color(0xFFF7B3CC), Color(0xFF3A2A30), Color(0xFFE9A3BD)),
    NoteColor("green", Color(0xFFD6F5D6), Color(0xFFB0E3B0), Color(0xFF1F3320), Color(0xFF9CD29C)),
    NoteColor("blue", Color(0xFFD6E9FF), Color(0xFFB0D0F5), Color(0xFF1F2B3A), Color(0xFF9DC0EA)),
    NoteColor("purple", Color(0xFFE8DCFF), Color(0xFFCFBDF5), Color(0xFF2C2340), Color(0xFFBCA7EC)),
    NoteColor("orange", Color(0xFFFFE2C2), Color(0xFFF7C795), Color(0xFF3A2A1A), Color(0xFFEDB780)),
    NoteColor("white", Color(0xFFFAFAFA), Color(0xFFE3E3E3), Color(0xFF222222), Color(0xFFD5D5D5)),
)

fun noteColor(name: String): NoteColor = NOTE_COLORS.firstOrNull { it.name == name } ?: NOTE_COLORS[0]

/** The calm Notes Manager palette (the look Anit picked for the desktop). */
object Calm {
    val darkBg = Color(0xFF262624)
    val darkField = Color(0xFF1F1E1D)
    val lightBg = Color(0xFFFAF9F5)
}

@Composable
fun DeskNotesTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(
        background = Calm.darkBg, surface = Calm.darkBg, surfaceVariant = Color(0xFF30302E),
        onBackground = Color(0xFFF5F4EF), onSurface = Color(0xFFF5F4EF), onSurfaceVariant = Color(0xFFA3A29C),
        primary = Color(0xFFF5E57A), onPrimary = Color(0xFF2B2A26), outline = Color(0x38FFFFFF),
    ) else lightColorScheme(
        background = Calm.lightBg, surface = Calm.lightBg, surfaceVariant = Color(0xFFF0EEE6),
        onBackground = Color(0xFF1F1E1D), onSurface = Color(0xFF1F1E1D), onSurfaceVariant = Color(0xFF73726C),
        primary = Color(0xFF2B2A26), onPrimary = Color(0xFFFFF59A), outline = Color(0x38000000),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
