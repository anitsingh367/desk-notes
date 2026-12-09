package io.anit.desknotes.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.anit.desknotes.data.Markdown
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.overlay.Edge
import kotlinx.coroutines.delay

@Composable
fun EditorScreen(noteId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val notes by NotesStore.notes.collectAsState()
    val note = notes.firstOrNull { it.id == noteId }
    if (note == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val colors = noteColor(note.color)
    var editing by remember(noteId) { mutableStateOf(note.text.isBlank()) }
    var value by remember(noteId) { mutableStateOf(TextFieldValue(note.text, TextRange(note.text.length))) }
    var palette by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    // Outside changes (a tick from the widget, drawer or a pinned note) are
    // taken in whenever there is no unsaved typing.
    var saved by remember(noteId) { mutableStateOf(note.text) }
    LaunchedEffect(note.text) {
        if (note.text != saved && value.text == saved) {
            value = value.copy(
                text = note.text,
                selection = TextRange(value.selection.start.coerceAtMost(note.text.length))
            )
        }
        saved = note.text
    }
    // Save a moment after typing stops, and always when leaving.
    LaunchedEffect(value.text) {
        delay(400)
        if (value.text != NotesStore.get(noteId)?.text) NotesStore.setText(noteId, value.text)
    }
    val latest by rememberUpdatedState(value.text)
    val activity = context as? Activity
    DisposableEffect(noteId) {
        onDispose {
            val n = NotesStore.get(noteId)
            if (n != null && n.text != latest) NotesStore.setText(noteId, latest)
            val rotating = activity?.isChangingConfigurations == true
            if (n != null && latest.isBlank() && !n.pinned && !rotating) NotesStore.delete(noteId)
        }
    }
    LaunchedEffect(editing) { if (editing) { delay(50); runCatching { focus.requestFocus() } } }

    Column(Modifier.fillMaxSize().background(colors.paper).statusBarsPadding().navigationBarsPadding().imePadding()) {
        // ---- top strip
        Row(
            Modifier.fillMaxWidth().background(colors.strip).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to all notes", tint = colors.ink)
            }
            TextButton(onClick = {
                NotesStore.update(noteId) { it.copy(section = if (it.section == "work") "personal" else "work") }
            }) { Text(if (note.section == "work") "Work" else "Personal", color = colors.ink) }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(onClick = { palette = true }) { Icon(Icons.Outlined.Palette, "Change colour", tint = colors.ink) }
                DropdownMenu(expanded = palette, onDismissRequest = { palette = false }) {
                    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NOTE_COLORS.forEach { c ->
                            Box(
                                Modifier.size(30.dp).clip(CircleShape).background(c.paper)
                                    .border(1.dp, Color(0x40000000), CircleShape)
                                    .clickable { NotesStore.update(noteId) { it.copy(color = c.name) }; palette = false }
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { Edge.togglePin(context, note) }) {
                Icon(Icons.Outlined.PushPin, if (note.pinned) "Unpin from screen" else "Pin on screen",
                    tint = colors.ink.copy(alpha = if (note.pinned) 1f else 0.5f))
            }
            IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Markdown.toShareText(value.text))
                context.startActivity(Intent.createChooser(send, "Share note"))
            }) { Icon(Icons.Outlined.Share, "Share as text", tint = colors.ink) }
            IconButton(onClick = { editing = !editing }) {
                Icon(if (editing) Icons.Outlined.Check else Icons.Outlined.Edit,
                    if (editing) "Done editing" else "Edit", tint = colors.ink)
            }
        }

        if (editing) {
            BasicTextField(
                value = value,
                onValueChange = { value = smartEdit(value, it) },
                textStyle = TextStyle(fontSize = 17.sp, color = colors.ink, lineHeight = 26.sp),
                cursorBrush = SolidColor(colors.ink),
                visualTransformation = MarkdownLook(colors.ink),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp).focusRequester(focus)
            )
            FormatBar(colors.strip, colors.ink) { action -> value = action(value) }
        } else {
            NoteView(value.text, colors.ink, onToggle = { line -> NotesStore.toggleCheck(noteId, line) },
                onTapLine = { line ->
                    val start = value.text.split("\n").take(line).sumOf { it.length + 1 }
                    val end = start + (value.text.split("\n").getOrNull(line)?.length ?: 0)
                    value = value.copy(selection = TextRange(end.coerceAtMost(value.text.length)))
                    editing = true
                },
                modifier = Modifier.weight(1f))
        }
    }
}

/** The note shown formatted, with tickable checkboxes. */
@Composable
fun NoteView(text: String, ink: Color, onToggle: (Int) -> Unit, onTapLine: (Int) -> Unit, modifier: Modifier = Modifier) {
    val faded = ink.copy(alpha = 0.45f)
    val lines = Markdown.lines(text)
    val counters = IntArray(6)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        lines.forEachIndexed { i, l ->
            if (l.kind == Markdown.Kind.NUM) {
                counters[l.level]++
                for (k in l.level + 1 until counters.size) counters[k] = 0
            } else if (l.kind == Markdown.Kind.PLAIN) counters.fill(0)
            val number = counters[l.level.coerceIn(0, 5)]
            Row(
                Modifier.fillMaxWidth().padding(start = (l.level * 18).dp, top = 2.dp, bottom = 2.dp)
                    .clickable { onTapLine(i) },
                verticalAlignment = Alignment.Top
            ) {
                when (l.kind) {
                    Markdown.Kind.CHECK -> Icon(
                        if (l.checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        contentDescription = if (l.checked) "Done, tap to untick" else "Tap to tick",
                        tint = if (l.checked) faded else ink,
                        modifier = Modifier.padding(end = 8.dp, top = 2.dp).size(22.dp).clickable { onToggle(i) }
                    )
                    Markdown.Kind.BULLET, Markdown.Kind.NUM -> Text(
                        Markdown.prefixFor(l, number), color = ink, fontSize = 17.sp,
                        modifier = Modifier.width(22.dp)
                    )
                    Markdown.Kind.PLAIN -> {}
                }
                val size = when (l.heading) { 1 -> 25.sp; 2 -> 20.sp; else -> 17.sp }
                if (l.plain.isEmpty()) Spacer(Modifier.height(18.dp))
                else Text(Markdown.styled(l, ink, faded), fontSize = size, lineHeight = (size.value * 1.45f).sp)
            }
        }
        if (text.isBlank()) Text("Tap to write…", color = faded, fontSize = 17.sp, modifier = Modifier.clickable { onTapLine(0) })
    }
}

/** Formatting buttons above the keyboard. */
@Composable
private fun FormatBar(bg: Color, ink: Color, apply: ((TextFieldValue) -> TextFieldValue) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        @Composable
        fun b(label: String, desc: String, style: SpanStyle = SpanStyle(), act: (TextFieldValue) -> TextFieldValue) {
            TextButton(onClick = { apply(act) }) {
                Text(AnnotatedString(label, style), color = ink, fontSize = 17.sp,
                    modifier = Modifier.padding(0.dp))
            }
        }
        b("B", "Bold", SpanStyle(fontWeight = FontWeight.Bold)) { wrap(it, "**") }
        b("I", "Italic", SpanStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)) { wrap(it, "*") }
        b("S", "Strikethrough", SpanStyle(textDecoration = TextDecoration.LineThrough)) { wrap(it, "~~") }
        b("H", "Heading", SpanStyle(fontWeight = FontWeight.Bold)) { cycleHeading(it) }
        b("•", "Bullet list") { toggleList(it, "- ") }
        b("☐", "Checkbox") { toggleList(it, "- [ ] ") }
        b("1.", "Numbered list") { toggleList(it, "1. ") }
    }
}

// ------------------------------------------------------------- editing rules

private val LIST_MARK = Regex("""^( *)(- \[[ xX]\] |[-*] |(\d+)\. )""")

/** Typing helpers: -> becomes →, <- becomes ←, Enter continues a list,
 *  Enter on an empty list item ends the list. */
fun smartEdit(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    val t = new.text
    val p = new.selection.start
    if (t.length == old.text.length + 1 && new.selection.collapsed && p >= 2) {
        val typed = t[p - 1]
        val before = t[p - 2]
        if ((typed == '>' && before == '-') || (typed == '-' && before == '<')) {
            val arrow = if (typed == '>') "→" else "←"
            return TextFieldValue(t.substring(0, p - 2) + arrow + t.substring(p), TextRange(p - 1))
        }
        if (typed == '\n') {
            val lineStart = t.lastIndexOf('\n', p - 2) + 1
            val prev = t.substring(lineStart, p - 1)
            val m = LIST_MARK.find(prev) ?: return new
            if (prev.length == m.value.length) { // empty item: end the list
                val out = t.substring(0, lineStart) + t.substring(p)
                return TextFieldValue(out, TextRange(lineStart))
            }
            val indent = m.groupValues[1]
            val mark = when {
                m.groupValues[2].startsWith("- [") -> "- [ ] "
                m.groupValues[3].isNotEmpty() -> "${m.groupValues[3].toInt() + 1}. "
                else -> m.groupValues[2]
            }
            val ins = indent + mark
            return TextFieldValue(t.substring(0, p) + ins + t.substring(p), TextRange(p + ins.length))
        }
    }
    return new
}

private fun wrap(v: TextFieldValue, mark: String): TextFieldValue {
    val s = v.selection.min; val e = v.selection.max
    val t = v.text
    if (s == e) {
        return TextFieldValue(t.substring(0, s) + mark + mark + t.substring(s), TextRange(s + mark.length))
    }
    val inner = t.substring(s, e)
    if (inner.startsWith(mark) && inner.endsWith(mark) && inner.length >= mark.length * 2) {
        val un = inner.substring(mark.length, inner.length - mark.length)
        return TextFieldValue(t.substring(0, s) + un + t.substring(e), TextRange(s, s + un.length))
    }
    return TextFieldValue(t.substring(0, s) + mark + inner + mark + t.substring(e), TextRange(s, e + mark.length * 2))
}

private fun lineRange(v: TextFieldValue): IntRange {
    val t = v.text
    val first = t.substring(0, v.selection.min).count { it == '\n' }
    val last = t.substring(0, v.selection.max).count { it == '\n' }
    return first..last
}

private fun rewriteLines(v: TextFieldValue, f: (List<String>, IntRange) -> List<String>): TextFieldValue {
    val lines = v.text.split("\n")
    val r = lineRange(v)
    val out = f(lines, r).joinToString("\n")
    val endOfLast = out.split("\n").take(r.last + 1).sumOf { it.length + 1 } - 1
    return TextFieldValue(out, TextRange(endOfLast.coerceIn(0, out.length)))
}

private fun toggleList(v: TextFieldValue, mark: String): TextFieldValue = rewriteLines(v) { lines, r ->
    val kindOf = { s: String ->
        LIST_MARK.find(s)?.groupValues?.get(2)?.let { if (it.startsWith("- [")) "- [ ] " else if (it[0].isDigit()) "1. " else "- " }
    }
    val all = r.all { kindOf(lines[it]) == mark }
    var n = 0
    lines.mapIndexed { i, s ->
        if (i !in r) s else {
            val m = LIST_MARK.find(s)
            val indent = m?.groupValues?.get(1) ?: ""
            val body = (if (m != null) s.substring(m.value.length) else s).removePrefix("## ").removePrefix("# ")
            if (all) indent + body
            else { n++; indent + (if (mark == "1. ") "$n. " else mark) + body }
        }
    }
}

private fun cycleHeading(v: TextFieldValue): TextFieldValue = rewriteLines(v) { lines, r ->
    lines.mapIndexed { i, s ->
        if (i !in r) s else {
            val body = (LIST_MARK.find(s)?.let { s.substring(it.value.length) } ?: s)
            when {
                body.startsWith("## ") -> body.removePrefix("## ")
                body.startsWith("# ") -> "## " + body.removePrefix("# ")
                else -> "# $body"
            }
        }
    }
}

/** While typing: formatting marks are shown faded, and bold / italic /
 *  struck text looks the part. The text itself is never changed. */
private class MarkdownLook(private val ink: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val faded = SpanStyle(color = ink.copy(alpha = 0.35f))
        val b = AnnotatedString.Builder(s)
        var lineStart = 0
        for (line in s.split("\n")) {
            val m = LIST_MARK.find(line) ?: Regex("^#{1,2} ").find(line)
            if (m != null) b.addStyle(faded, lineStart, lineStart + m.value.length)
            if (line.startsWith("#")) b.addStyle(SpanStyle(fontWeight = FontWeight.Bold), lineStart, lineStart + line.length)
            if (Regex("""^ *- \[[xX]\] """).containsMatchIn(line))
                b.addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = ink.copy(alpha = 0.5f)),
                    lineStart, lineStart + line.length)
            for ((re, style) in listOf(
                Regex("""\*\*(.+?)\*\*""") to SpanStyle(fontWeight = FontWeight.Bold),
                Regex("""~~(.+?)~~""") to SpanStyle(textDecoration = TextDecoration.LineThrough),
                Regex("""(?<![*\\])\*(?!\*)(.+?)(?<![*\\])\*(?!\*)""") to SpanStyle(fontStyle = FontStyle.Italic),
            )) {
                re.findAll(line).forEach { mm ->
                    val a = lineStart + mm.range.first
                    val z = lineStart + mm.range.last + 1
                    val markLen = (mm.value.length - mm.groupValues[1].length) / 2
                    b.addStyle(style, a, z)
                    b.addStyle(faded, a, a + markLen)
                    b.addStyle(faded, z - markLen, z)
                }
            }
            lineStart += line.length + 1
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
}
