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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import io.anit.desknotes.data.Brief
import io.anit.desknotes.data.Markdown
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.data.Organizer
import io.anit.desknotes.data.Topics
import io.anit.desknotes.overlay.Edge
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.HorizontalDivider

@Composable
fun EditorScreen(noteId: String, onBack: () -> Unit, overlay: Boolean = false) {
    val context = LocalContext.current
    val n = LocalN.current
    val notes by NotesStore.notes.collectAsState()
    val note = notes.firstOrNull { it.id == noteId }
    if (note == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val doneOpen by NotesStore.doneOpen.collectAsState()
    val folded = noteId !in doneOpen
    var editing by remember(noteId) { mutableStateOf(note.text.isBlank()) }
    var value by remember(noteId) { mutableStateOf(TextFieldValue(note.text, TextRange(note.text.length))) }
    val focus = remember { FocusRequester() }

    // Outside changes (a tick from the widget, drawer, a pinned note or the
    // computer) are taken in whenever there is no unsaved typing.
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
        val atStart = note.text
        Organizer.opened(noteId)
        onDispose {
            val n0 = NotesStore.get(noteId)
            if (n0 != null && n0.text != latest) NotesStore.setText(noteId, latest)
            val rotating = activity?.isChangingConfigurations == true
            if (n0 != null && latest.isBlank() && !n0.pinned && !rotating) NotesStore.delete(noteId)
            // closed: up it goes when you changed it, and a new note gets sorted
            Organizer.closed(noteId, changed = !rotating && latest != atStart)
        }
    }
    var editStart by remember(noteId) { mutableStateOf(note.text) }
    LaunchedEffect(editing) {
        if (editing) {
            editStart = value.text
            delay(if (overlay) 300 else 50); runCatching { focus.requestFocus() }
        } else {
            // points finished by typing (~~text~~ or [x]) move up when you're done editing
            val settled = Markdown.settleDone(editStart, value.text)
            if (settled != value.text) value = TextFieldValue(settled, TextRange(settled.length))
        }
    }

    val time = remember(note.updated) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(note.updated)) }
    val state = if (value.text == note.text) "[SAVED]" else "[SAVING…]"

    val base = Modifier.fillMaxSize().background(n.bg)
    Column(if (overlay) base.imePadding() else base.statusBarsPadding().navigationBarsPadding().imePadding()) {
        // ---- top bar: back, Work/Personal, pin, share, edit
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NCircleButton(NIcons.Back, "Back to all notes", onBack)
            Spacer(Modifier.width(8.dp))
            NPill(if (note.section == "work") "Work" else "Personal", {
                NotesStore.update(noteId) { it.copy(section = if (it.section == "work") "personal" else "work") }
            }, small = true)
            Spacer(Modifier.weight(1f))
            NIconButton(NIcons.Pin, if (note.pinned) "Unpin from screen" else "Pin on screen",
                { Edge.togglePin(context, note) }, tint = if (note.pinned) n.display else n.secondary)
            NIconButton(NIcons.Share, "Share as text", {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Markdown.toShareText(value.text))
                context.startActivity(Intent.createChooser(send, "Share note").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            NIconButton(if (editing) NIcons.Check else NIcons.Edit, if (editing) "Done editing" else "Edit",
                { editing = !editing })
        }
        Text("EDITED $time · $state", style = label(n.disabled),
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))
        if (note.topic.isNotEmpty() || note.title.isNotEmpty()) HeaderField(note)
        DoneBar(value.text, open = !folded, onToggle = { NotesStore.toggleDoneOpen(noteId) },
            modifier = Modifier.padding(horizontal = 20.dp))

        if (editing) {
            BasicTextField(
                value = value,
                onValueChange = { value = smartEdit(value, it, folded) },
                textStyle = TextStyle(fontFamily = Grotesk, fontSize = 17.sp, color = n.primary, lineHeight = 26.sp),
                cursorBrush = SolidColor(n.display),
                visualTransformation = MarkdownLook(n.primary, folded, value.selection),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).focusRequester(focus)
            )
            FormatBar { action ->
                val acted = action(value)
                // a point must not slip under a tucked-away one and vanish
                val next = if (folded && Brief.slidUnder(value.text, acted.text, acted.selection.min)) value else acted
                val settled = Markdown.settleDone(value.text, next.text)
                value = if (settled == next.text) next
                        else TextFieldValue(settled, TextRange(
                            if (folded) Brief.outOfFinished(settled, next.selection.start)
                            else next.selection.start.coerceAtMost(settled.length)))
            }
        } else {
            NoteView(value.text, onToggle = { line -> NotesStore.toggleCheck(noteId, line) },
                onTapLine = { line ->
                    // everything is finished: start a new point below
                    if (line >= value.text.split("\n").size) {
                        val more = value.text.trimEnd('\n') + "\n- "
                        value = TextFieldValue(more, TextRange(more.length))
                        editing = true
                        return@NoteView
                    }
                    val start = value.text.split("\n").take(line).sumOf { it.length + 1 }
                    val end = start + (value.text.split("\n").getOrNull(line)?.length ?: 0)
                    value = value.copy(selection = TextRange(end.coerceAtMost(value.text.length)))
                    editing = true
                },
                modifier = Modifier.weight(1f), folded = folded, note = note)
        }
    }
}

/** The note's header; tap it to give the note another name. */
@Composable
private fun HeaderField(note: io.anit.desknotes.data.Note) {
    val n = LocalN.current
    var name by remember(note.id) { mutableStateOf(note.header) }
    val latest by rememberUpdatedState(name)
    fun keep(s: String) {
        val now = NotesStore.get(note.id) ?: return
        // the topic's own name needs no keeping; an empty name goes back to it
        val t = s.trim().let { if (it == Topics.title(now.topic) && now.topic.isNotEmpty()) "" else it }
        if (t != now.title) NotesStore.update(note.id) { it.copy(title = t) }
    }
    LaunchedEffect(name) { delay(500); keep(name) }
    DisposableEffect(note.id) { onDispose { keep(latest) } }
    BasicTextField(
        name, { name = it }, singleLine = true,
        textStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 28.sp, color = n.display),
        cursorBrush = SolidColor(n.display),
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
    )
}

/** The note shown formatted, with tickable square boxes. */
@Composable
fun NoteView(text: String, onToggle: (Int) -> Unit, onTapLine: (Int) -> Unit, modifier: Modifier = Modifier, folded: Boolean = false,
             note: io.anit.desknotes.data.Note? = null) {
    val n = LocalN.current
    val ink = n.primary
    val faded = n.disabled
    val lines = Markdown.lines(text)
    val counters = IntArray(6)
    val hidden = if (folded) Brief.finished(text).hidden else emptySet()
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        lines.forEachIndexed { i, l ->
            if (l.kind == Markdown.Kind.NUM) {
                counters[l.level]++
                for (k in l.level + 1 until counters.size) counters[k] = 0
            } else if (l.kind == Markdown.Kind.PLAIN) counters.fill(0)
            val number = counters[l.level.coerceIn(0, 5)]
            if (i in hidden) return@forEachIndexed   // tucked away under "DONE"
            val size = when (l.heading) { 1 -> 28.sp; 2 -> 21.sp; else -> 17.sp }
            Row(
                Modifier.fillMaxWidth().padding(start = (l.level * 18).dp, top = if (l.heading > 0) 10.dp else 3.dp, bottom = 3.dp)
                    .clickable { onTapLine(i) },
                verticalAlignment = Alignment.Top
            ) {
                when (l.kind) {
                    Markdown.Kind.CHECK -> Box(
                        Modifier.padding(end = 12.dp).size(26.dp).clickable(
                            onClickLabel = if (l.checked) "Untick" else "Tick") { onToggle(i) },
                        contentAlignment = Alignment.Center,
                    ) { NCheck(l.checked) }
                    Markdown.Kind.BULLET -> Text(bulletFor(l.level), color = n.secondary, fontFamily = Grotesk, fontSize = 17.sp,
                        modifier = Modifier.width(26.dp))
                    Markdown.Kind.NUM -> Text(Markdown.prefixFor(l, number), color = n.secondary, fontFamily = Mono,
                        fontSize = 14.sp, modifier = Modifier.width(26.dp).padding(top = 3.dp))
                    Markdown.Kind.PLAIN -> {}
                }
                if (l.plain.isEmpty()) Spacer(Modifier.height(18.dp))
                else Text(
                    Markdown.styled(l, if (l.heading > 0) n.display else ink, faded),
                    fontFamily = Grotesk, fontWeight = if (l.heading > 0) FontWeight.Medium else FontWeight.Normal,
                    fontSize = size, lineHeight = (size.value * 1.4f).sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (io.anit.desknotes.data.TaskAI.isTask(l)) {
                    Box(Modifier.padding(top = 3.dp)) { TaskLabel(l.plain, note = note, line = i) }
                }
            }
        }
        if (text.isBlank() || hidden.size == lines.size) Text("Tap to write…", color = faded, fontFamily = Grotesk, fontSize = 17.sp,
            modifier = Modifier.clickable { onTapLine(if (text.isBlank()) 0 else lines.size) })
    }
}

/** Formatting buttons above the keyboard. */
@Composable
private fun FormatBar(onAction: ((TextFieldValue) -> TextFieldValue) -> Unit) {
    val n = LocalN.current
    Column {
        HorizontalDivider(color = n.border)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            @Composable
            fun t(label: String, desc: String, style: SpanStyle, act: (TextFieldValue) -> TextFieldValue) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = desc) { onAction(act) },
                    contentAlignment = Alignment.Center,
                ) { Text(AnnotatedString(label, style), color = n.primary, fontFamily = Mono, fontSize = 15.sp) }
            }
            t("B", "Bold", SpanStyle(fontWeight = FontWeight.Bold)) { wrap(it, "**") }
            t("I", "Italic", SpanStyle(fontStyle = FontStyle.Italic)) { wrap(it, "*") }
            t("S", "Strikethrough", SpanStyle(textDecoration = TextDecoration.LineThrough)) { wrap(it, "~~") }
            t("H", "Heading", SpanStyle()) { cycleHeading(it) }
            NIconButton(NIcons.Outdent, "Move out a level", { onAction { indent(it, -1) } })
            NIconButton(NIcons.Indent, "Make it a sub point", { onAction { indent(it, 1) } })
            NIconButton(NIcons.Bullets, "Bullet list", { onAction { toggleList(it, "- ") } })
            NIconButton(NIcons.CheckBox, "Tick box", { onAction { toggleList(it, "- [ ] ") } })
            t("1.", "Numbered list", SpanStyle()) { toggleList(it, "1. ") }
        }
    }
}

// ------------------------------------------------------------- editing rules

private val LIST_MARK = Regex("""^( *)(- \[[ xX]\] |[-*] |(\d+)\. )""")

/** Typing helpers: -> becomes →, <- becomes ←, Enter continues a list,
 *  Enter on an empty list item ends the list. */
fun smartEdit(old: TextFieldValue, new: TextFieldValue, folded: Boolean = false): TextFieldValue {
    val t = new.text
    val p = new.selection.start
    // Backspace right below tucked-away points would glue this line onto one
    // of them, so it does nothing there.
    if (folded && t.length == old.text.length - 1 && old.selection.collapsed && old.selection.start == p + 1 &&
        old.text[p] == '\n' && Brief.hiddenRanges(old.text, p + 1, p + 1).any { it.last == p }) return old
    // Backspace on the space of an indented list mark: move the point out a
    // level instead of removing its bullet.
    if (t.length == old.text.length - 1 && new.selection.collapsed && old.selection.collapsed &&
        old.selection.start == p + 1) {
        val o = old.text
        val lineStart = o.lastIndexOf('\n', p - 1) + 1
        val m = LIST_MARK.find(o.substring(lineStart))
        if (m != null && m.groupValues[1].length >= 2 && p + 1 == lineStart + m.value.length) {
            val out = o.substring(0, lineStart) + o.substring(lineStart + 2)
            return TextFieldValue(out, TextRange(p + 1 - 2))
        }
    }
    if (t.length == old.text.length + 1 && new.selection.collapsed && p >= 2) {
        val typed = t[p - 1]
        val before = t[p - 2]
        if ((typed == '>' && before == '-') || (typed == '-' && before == '<')) {
            val arrow = if (typed == '>') "→" else "←"
            return TextFieldValue(t.substring(0, p - 2) + arrow + t.substring(p), TextRange(p - 1))
        }
        // A space typed on an empty list point makes it a sub point.
        if (typed == ' ') {
            val lineStart = t.lastIndexOf('\n', p - 2) + 1
            val before = t.substring(lineStart, p - 1)
            val lineEnd = t.indexOf('\n', p).let { if (it < 0) t.length else it }
            val m = LIST_MARK.find(before)
            if (m != null && before.length == m.value.length && p == lineEnd && m.groupValues[1].length < 8) {
                val out = t.substring(0, lineStart) + "  " + before + t.substring(p)
                if (folded && Brief.slidUnder(old.text, out, p + 1)) return old
                return TextFieldValue(out, TextRange(p - 1 + 2))
            }
        }
        if (typed == '\n') {
            val lineStart = t.lastIndexOf('\n', p - 2) + 1
            val prev = t.substring(lineStart, p - 1)
            val m = LIST_MARK.find(prev) ?: return new
            if (prev.length == m.value.length) {
                if (m.groupValues[1].length >= 2) { // empty sub point: move it out a level
                    val out = t.substring(0, lineStart) + prev.substring(2) + t.substring(p)
                    return TextFieldValue(out, TextRange(lineStart + prev.length - 2))
                }
                // empty item: end the list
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

/** The dot for a list point at this level (same as the desktop app). */
fun bulletFor(level: Int): String = listOf("•", "◦", "▪", "•", "◦")[level.coerceIn(0, 4)]

/** Moves the selected lines in (+1) or out (-1) one level (two spaces). */
private fun indent(v: TextFieldValue, delta: Int): TextFieldValue {
    val lines = v.text.split("\n").toMutableList()
    val r = lineRange(v)
    var shiftStart = 0; var shiftEnd = 0
    val firstLine = r.first
    for (i in r) {
        val s = lines[i]
        if (delta > 0) {
            if (LIST_MARK.find(s) == null && s.isNotBlank()) lines[i] = "  - $s".also { if (i == firstLine) shiftStart = 4; shiftEnd += 4 }
            else { lines[i] = "  $s"; if (i == firstLine) shiftStart = 2; shiftEnd += 2 }
        } else if (s.startsWith("  ")) {
            lines[i] = s.substring(2); if (i == firstLine) shiftStart = -2; shiftEnd -= 2
        }
    }
    val out = lines.joinToString("\n")
    val a = (v.selection.min + shiftStart).coerceIn(0, out.length)
    val b = (v.selection.max + shiftEnd).coerceIn(0, out.length)
    return TextFieldValue(out, TextRange(a, maxOf(a, b)))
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
private class MarkdownLook(
    private val ink: Color, private val folded: Boolean, private val sel: TextRange,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val faded = SpanStyle(color = ink.copy(alpha = 0.35f))
        // "- " shows as a dot (same length, so the cursor maps 1:1)
        val shown = s.split("\n").joinToString("\n") { line ->
            val m = Regex("""^( *)[-*] (?!\[[ xX]\] )""").find(line)
            if (m == null) line else {
                val lvl = m.groupValues[1].length / 2
                line.substring(0, m.groupValues[1].length) + bulletFor(lvl) + line.substring(m.groupValues[1].length + 1)
            }
        }
        val b = AnnotatedString.Builder(shown)
        var lineStart = 0
        for (line in s.split("\n")) {
            val m = LIST_MARK.find(line) ?: Regex("^#{1,2} ").find(line)
            if (m != null) {
                val isDot = Regex("""^ *[-*] (?!\[[ xX]\] )""").containsMatchIn(line)
                b.addStyle(if (isDot) SpanStyle(color = ink.copy(alpha = 0.7f)) else faded, lineStart, lineStart + m.value.length)
            }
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
        val full = b.toAnnotatedString()
        val cut = if (folded) Brief.hiddenRanges(s, sel.min.coerceAtMost(s.length), sel.max.coerceAtMost(s.length)) else emptyList()
        if (cut.isEmpty()) return TransformedText(full, OffsetMapping.Identity)
        // finished points are left out of the box (never out of the text)
        val out = AnnotatedString.Builder()
        var from = 0
        for (r in cut) { out.append(full.subSequence(from, r.first)); from = r.last + 1 }
        out.append(full.subSequence(from, full.length))
        return TransformedText(out.toAnnotatedString(), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = Brief.toShown(cut, offset)
            override fun transformedToOriginal(offset: Int) = Brief.toWhole(cut, offset, s)
        })
    }
}
