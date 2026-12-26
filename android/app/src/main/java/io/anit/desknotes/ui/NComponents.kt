package io.anit.desknotes.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ------------------------------------------------------------------ icons --
// Thin line icons (1.5 stroke, round ends) on a 24 grid, like Nothing OS.

private fun lineIcon(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        )
    }.build()

object NIcons {
    val Back = lineIcon("back") { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
    val Order = lineIcon("order") {
        moveTo(8f, 19f); lineTo(8f, 5f); moveTo(4f, 9f); lineTo(8f, 5f); lineTo(12f, 9f)
        moveTo(16f, 5f); lineTo(16f, 19f); moveTo(12f, 15f); lineTo(16f, 19f); lineTo(20f, 15f)
    }
    val Down = lineIcon("down") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val Right = lineIcon("right") { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
    val Plus = lineIcon("plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Minus = lineIcon("minus") { moveTo(5f, 12f); lineTo(19f, 12f) }
    val Close = lineIcon("close") { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Check = lineIcon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Search = lineIcon("search") {
        moveTo(17.5f, 11f); arcTo(6.5f, 6.5f, 0f, true, true, 4.5f, 11f); arcTo(6.5f, 6.5f, 0f, true, true, 17.5f, 11f)
        moveTo(16f, 16f); lineTo(20f, 20f)
    }
    val Pin = lineIcon("pin") {
        moveTo(12f, 15f); lineTo(12f, 21f)
        moveTo(8f, 4f); lineTo(16f, 4f); lineTo(15f, 10f); lineTo(18f, 13f); lineTo(6f, 13f); lineTo(9f, 10f); close()
    }
    val Share = lineIcon("share") {
        moveTo(12f, 4f); lineTo(12f, 15f); moveTo(8f, 8f); lineTo(12f, 4f); lineTo(16f, 8f)
        moveTo(6f, 13f); lineTo(6f, 19f); lineTo(18f, 19f); lineTo(18f, 13f)
    }
    val Trash = lineIcon("trash") {
        moveTo(5f, 7f); lineTo(19f, 7f); moveTo(10f, 7f); lineTo(10f, 4.5f); lineTo(14f, 4.5f); lineTo(14f, 7f)
        moveTo(7f, 7f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17f, 7f)
    }
    val Swap = lineIcon("swap") {
        moveTo(5f, 9f); lineTo(19f, 9f); moveTo(15f, 5f); lineTo(19f, 9f); lineTo(15f, 13f)
        moveTo(19f, 15f); lineTo(5f, 15f); moveTo(9f, 11f); lineTo(5f, 15f); lineTo(9f, 19f)
    }
    val Edit = lineIcon("edit") {
        moveTo(5f, 19f); lineTo(5.5f, 15.5f); lineTo(15.5f, 5.5f); lineTo(18.5f, 8.5f); lineTo(8.5f, 18.5f); close()
    }
    val Bullets = lineIcon("bullets") {
        moveTo(9f, 7f); lineTo(20f, 7f); moveTo(9f, 12f); lineTo(20f, 12f); moveTo(9f, 17f); lineTo(20f, 17f)
        moveTo(4.8f, 7f); lineTo(5.2f, 7f); moveTo(4.8f, 12f); lineTo(5.2f, 12f); moveTo(4.8f, 17f); lineTo(5.2f, 17f)
    }
    val Indent = lineIcon("indent") {
        moveTo(4f, 6f); lineTo(20f, 6f); moveTo(11f, 12f); lineTo(20f, 12f); moveTo(4f, 18f); lineTo(20f, 18f)
        moveTo(4f, 9.5f); lineTo(7.5f, 12f); lineTo(4f, 14.5f)
    }
    val Outdent = lineIcon("outdent") {
        moveTo(4f, 6f); lineTo(20f, 6f); moveTo(11f, 12f); lineTo(20f, 12f); moveTo(4f, 18f); lineTo(20f, 18f)
        moveTo(7.5f, 9.5f); lineTo(4f, 12f); lineTo(7.5f, 14.5f)
    }
    val CheckBox = lineIcon("checkbox") {
        moveTo(5f, 5f); lineTo(19f, 5f); lineTo(19f, 19f); lineTo(5f, 19f); close()
        moveTo(8f, 12f); lineTo(11f, 15f); lineTo(16f, 9f)
    }
}

// ------------------------------------------------------------- components --

/** A 44dp tap target with a thin line icon. */
@Composable
fun NIconButton(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = LocalN.current.primary,
                modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = desc, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(size)) }
}

/** Round grey button, used for Back. */
@Composable
fun NCircleButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val n = LocalN.current
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(n.surface)
            .clickable(role = Role.Button, onClickLabel = desc, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = desc, tint = n.primary, modifier = Modifier.size(20.dp)) }
}

/** Pill button: white (primary) or outlined. Text in capitals. */
@Composable
fun NPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false,
          danger: Boolean = false, enabled: Boolean = true, small: Boolean = false) {
    val n = LocalN.current
    val fg = when { danger -> n.red; primary -> n.onDisplay; else -> n.primary }
    val shape = RoundedCornerShape(999.dp)
    var m = modifier.defaultMinSize(minHeight = if (small) 32.dp else 48.dp).clip(shape)
    m = if (primary) m.background(n.display) else m.border(1.dp, if (danger) n.red else n.borderStrong, shape)
    Box(
        m.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(if (small) PaddingValues(horizontal = 12.dp) else PaddingValues(horizontal = 20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text.uppercase(), style = label(fg.copy(alpha = if (enabled) 1f else 0.4f), if (small) 11 else 13))
    }
}

/** Square tick box: outline when open, filled white with a black tick when done. */
@Composable
fun NCheck(checked: Boolean, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    val n = LocalN.current
    if (checked) {
        Box(modifier.size(size).background(n.display), contentAlignment = Alignment.Center) {
            Icon(NIcons.Check, contentDescription = null, tint = n.onDisplay, modifier = Modifier.size(size * 0.8f))
        }
    } else {
        Box(modifier.size(size).border(1.5.dp, n.secondary))
    }
}

/** A Nothing-style dialog: flat surface, thin border, capital buttons. */
@Composable
fun NDialog(
    title: String, onDismiss: () -> Unit,
    confirm: @Composable () -> Unit, dismiss: (@Composable () -> Unit)? = null,
    body: @Composable () -> Unit,
) {
    val n = LocalN.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = n.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.border(1.dp, n.borderStrong, RoundedCornerShape(16.dp)),
        title = { Text(title, fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = n.display) },
        text = body,
        confirmButton = confirm,
        dismissButton = dismiss,
    )
}


/** A task's label (CALL, BUY...). Tap to change it; the app learns from that. */
@Composable
fun TaskLabel(taskText: String, small: Boolean = false, note: io.anit.desknotes.data.Note? = null, line: Int = -1) {
    val n = LocalN.current
    val labels by io.anit.desknotes.data.TaskAI.labels.collectAsState()
    val topic = note?.topic.orEmpty()
    // in a topic note the header already says it: only shown (to change it) in the open note
    val cur = topic.ifEmpty { labels[io.anit.desknotes.data.TaskAI.key(taskText)] ?: return }
    if (topic.isNotEmpty() && small) return
    var menu by remember { mutableStateOf(false) }
    Box {
        // the note's name already says the topic: only a small sign to move the point
        if (topic.isNotEmpty()) Box(
            Modifier.padding(start = 6.dp).size(24.dp).clip(RoundedCornerShape(999.dp))
                .clickable(onClickLabel = "Move to another topic") { menu = true },
            contentAlignment = Alignment.Center,
        ) { Icon(NIcons.Swap, contentDescription = "Move to another topic", tint = n.disabled, modifier = Modifier.size(14.dp)) }
        else Box(
            Modifier.padding(start = 8.dp).clip(RoundedCornerShape(999.dp))
                .border(1.dp, if (cur.isEmpty()) Color.Transparent else n.borderStrong, RoundedCornerShape(999.dp))
                .clickable(onClickLabel = "Change label") { menu = true }
                .padding(horizontal = if (small) 6.dp else 8.dp, vertical = 2.dp),
        ) {
            Text(if (cur.isEmpty()) "+" else cur, style = label(n.secondary, if (small) 9 else 10))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = n.surface) {
            (io.anit.desknotes.data.TaskAI.CATEGORIES + if (topic.isEmpty()) "" else io.anit.desknotes.data.Topics.OTHER).forEach { c ->
                DropdownMenuItem(
                    text = { Text(if (c.isEmpty()) "NO LABEL" else c, style = label(if (c == cur) n.display else n.secondary, 13)) },
                    onClick = {
                        menu = false
                        if (c != cur) {
                            if (c != io.anit.desknotes.data.Topics.OTHER) io.anit.desknotes.data.TaskAI.correct(taskText, c)
                            // in a topic note the point moves to where you say it belongs
                            if (note != null && topic.isNotEmpty()) io.anit.desknotes.data.NotesStore.movePoint(note.id, line, c)
                        }
                    },
                )
            }
        }
    }
}


/** "DONE 08": its line tucks a note's finished points away or shows them.
 *  While they are tucked away there is also a short brief of what was done;
 *  on a card ([small]) a tap there belongs to the card, in an open note it
 *  shows the brief in full. */
@Composable
fun DoneBar(text: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val n = LocalN.current
    val labels by io.anit.desknotes.data.TaskAI.labels.collectAsState()
    val count = remember(text) { io.anit.desknotes.data.Brief.finished(text).count }
    if (count == 0) return
    val written by io.anit.desknotes.data.Writer.version.collectAsState()
    // the AI writer's sentences when there are some, else key words by label
    val brief = remember(text, open, written) { if (open) null else io.anit.desknotes.data.Writer.briefFor(text) }
    val groups = remember(text, open, labels, brief) {
        if (open || brief != null) emptyList() else io.anit.desknotes.data.Brief.done(text, io.anit.desknotes.data.TaskAI::labelOf)
    }
    var full by remember(open) { mutableStateOf(false) }
    var cut by remember(brief, groups) { mutableStateOf(false) }      // something doesn't fit
    val seeCut: (androidx.compose.ui.text.TextLayoutResult) -> Unit = { if (!full && it.hasVisualOverflow) cut = true }
    val more = !small && !open && (cut || full || groups.size > 2 || groups.any { it.words.size > 3 })
    val all = Modifier.clickable(onClickLabel = if (full) "Show less" else "Show all of it") { full = !full }
    val gap = if (small) 8.dp else 12.dp
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(CircleShape).clickable(role = Role.Button,
                    onClickLabel = if (open) "Tuck finished points away" else "Show finished points", onClick = onToggle)
                    .padding(end = 14.dp, top = gap, bottom = gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (open) NIcons.Down else NIcons.Right, contentDescription = null, tint = n.secondary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text("DONE " + count.toString().padStart(2, '0'), style = label(n.secondary, if (small) 10 else 11))
            }
            Spacer(Modifier.weight(1f))
            if (more) Text(if (full) "SHOW LESS" else "SHOW ALL", style = label(n.primary, 10),
                modifier = Modifier.clip(CircleShape).then(all).padding(start = 14.dp, top = gap, bottom = gap))
        }
        if (open) return@Column
        // two lines, so the note itself has the room; in full it scrolls on its own
        Column(
            (if (more) Modifier.fillMaxWidth().then(all) else Modifier)
                .then(if (full) Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 22.dp, bottom = if (small) 6.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (small) 2.dp else 4.dp),
        ) {
            if (brief != null) Text(brief, fontFamily = Grotesk, fontSize = if (small) 12.sp else 14.sp,
                lineHeight = if (small) 16.sp else 20.sp, color = n.secondary,
                maxLines = if (full) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, onTextLayout = seeCut)
            // on a card the third line names the other topics; an open note has "Show all" for that
            (if (full) groups else groups.take(2)).forEach { g ->
                Row {
                    Text("${g.label} ${g.count}", style = label(n.disabled, if (small) 9 else 10), modifier = Modifier.alignByBaseline())
                    Spacer(Modifier.width(8.dp))
                    Text(if (full) g.words.joinToString(" · ") else g.line, fontFamily = Grotesk, fontSize = if (small) 12.sp else 14.sp, color = n.secondary,
                        maxLines = if (full) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).alignByBaseline(), onTextLayout = seeCut)
                }
            }
            val rest = groups.drop(2)
            if (small && rest.isNotEmpty()) Text(rest.joinToString(" · ") { "${it.label} ${it.count}" }, style = label(n.disabled, 9),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
