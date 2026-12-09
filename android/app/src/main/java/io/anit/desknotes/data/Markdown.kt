package io.anit.desknotes.data

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

/** The note format shared with the desktop app:
 *    # Big heading      ## Small heading
 *    - bullet           1. numbered      - [ ] to do     - [x] done
 *    **bold**  *italic*  ~~strike~~      two spaces = one indent level
 */
object Markdown {
    enum class Kind { PLAIN, BULLET, CHECK, NUM }

    data class Seg(val text: String, val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false)

    data class Line(
        val kind: Kind = Kind.PLAIN,
        val level: Int = 0,
        val checked: Boolean = false,
        val num: Int = 1,
        val heading: Int = 0,
        val segs: List<Seg> = emptyList(),
        val markerLength: Int = 0,   // characters of the raw line taken by the marker
    ) {
        val plain: String get() = segs.joinToString("") { it.text }
    }

    private val reList = Regex("""^( *)(?:(- \[( |x|X)\] )|([-*] )|(\d+)\. )""")
    private val reHead = Regex("""^(#{1,2}) """)
    private val reLooksLikeMarker = Regex("""^\s*([-*] |\d+\. |#{1,2} |- \[)""")

    fun parseLine(raw: String): Line {
        val m = reList.find(raw)
        if (m != null) {
            val level = minOf(m.groupValues[1].length / 2, 4)
            val rest = raw.substring(m.range.last + 1)
            return when {
                m.groups[2] != null -> Line(Kind.CHECK, level, m.groupValues[3].lowercase() == "x",
                    segs = parseInline(rest), markerLength = m.range.last + 1)
                m.groups[4] != null -> Line(Kind.BULLET, level, segs = parseInline(rest), markerLength = m.range.last + 1)
                else -> Line(Kind.NUM, level, num = m.groupValues[5].toIntOrNull() ?: 1,
                    segs = parseInline(rest), markerLength = m.range.last + 1)
            }
        }
        val h = reHead.find(raw)
        if (h != null) {
            return Line(heading = h.groupValues[1].length, segs = parseInline(raw.substring(h.range.last + 1)),
                markerLength = h.range.last + 1)
        }
        return Line(segs = parseInline(raw))
    }

    fun parseInline(s: String): List<Seg> {
        val out = mutableListOf<Seg>()
        val cur = StringBuilder()
        var bold = false; var italic = false; var strike = false
        fun flush() { if (cur.isNotEmpty()) { out.add(Seg(cur.toString(), bold, italic, strike)); cur.clear() } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> { cur.append(s[i + 1]); i += 2 }
                s.startsWith("**", i) -> { flush(); bold = !bold; i += 2 }
                s.startsWith("~~", i) -> { flush(); strike = !strike; i += 2 }
                c == '*' -> { flush(); italic = !italic; i += 1 }
                else -> { cur.append(c); i += 1 }
            }
        }
        flush()
        return out
    }

    fun lines(text: String): List<Line> = text.split("\n").map { parseLine(it) }

    /** The note as plain lines without any formatting marks. */
    fun plainLines(text: String): List<String> = lines(text).map { it.plain }

    /** Older plain-text notes: keep every character exactly as typed. */
    fun fromPlain(text: String): String = text.split("\n").joinToString("\n") { line ->
        val esc = line.replace("\\", "\\\\").replace("*", "\\*").replace("~", "\\~")
        if (reLooksLikeMarker.containsMatchIn(esc)) "\\" + esc else esc
    }

    fun toggleCheck(text: String, lineIndex: Int): String {
        val ls = text.split("\n").toMutableList()
        if (lineIndex !in ls.indices) return text
        val raw = ls[lineIndex]
        ls[lineIndex] = when {
            Regex("""^( *)- \[ \] """).containsMatchIn(raw) -> raw.replaceFirst("- [ ] ", "- [x] ")
            Regex("""^( *)- \[[xX]\] """).containsMatchIn(raw) -> raw.replaceFirst(Regex("""- \[[xX]\] """), "- [ ] ")
            else -> raw
        }
        return ls.joinToString("\n")
    }

    fun prefixFor(line: Line, index: Int = line.num): String = when (line.kind) {
        Kind.BULLET -> listOf("•", "◦", "▪", "•", "◦")[line.level]
        Kind.CHECK -> if (line.checked) "☑" else "☐"
        Kind.NUM -> "$index."
        Kind.PLAIN -> ""
    }

    /** The visible content of a line, formatted (bold, italic, strike). */
    fun styled(line: Line, ink: Color, faded: Color): AnnotatedString = buildAnnotatedString {
        val done = line.kind == Kind.CHECK && line.checked
        for (s in line.segs) {
            withStyle(
                SpanStyle(
                    fontWeight = if (s.bold || line.heading > 0) FontWeight.Bold else null,
                    fontStyle = if (s.italic) FontStyle.Italic else null,
                    textDecoration = if (s.strike || done) TextDecoration.LineThrough else null,
                    color = if (done) faded else ink,
                )
            ) { append(s.text) }
        }
    }

    /** Plain text for sharing (WhatsApp-style formatting kept). */
    fun toShareText(text: String): String = lines(text).joinToString("\n") { l ->
        val body = l.segs.joinToString("") { s ->
            var w = s.text
            if (s.bold) w = "*$w*"
            if (s.italic) w = "_${w}_"
            if (s.strike) w = "~$w~"
            w
        }
        when {
            l.kind != Kind.PLAIN -> "    ".repeat(l.level) + prefixFor(l) + " " + body
            l.heading > 0 && body.isNotBlank() -> "*${l.plain}*"
            else -> body
        }
    }
}
