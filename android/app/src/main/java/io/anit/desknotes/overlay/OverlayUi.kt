package io.anit.desknotes.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInteropFilter
import android.view.MotionEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.anit.desknotes.data.Markdown
import io.anit.desknotes.data.Note
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.ui.noteColor

private val PANEL = Color(0xFF262624)
private val PANEL_TEXT = Color(0xFFF5F4EF)
private val PANEL_MUTED = Color(0xFFA3A29C)

/** The drawer that slides in from the right edge over any app. */
@Composable
fun DrawerPanel(onClose: () -> Unit, onOpenNote: (String) -> Unit, onPin: (Note) -> Unit) {
    val notes by NotesStore.notes.collectAsState()
    var tab by remember { mutableStateOf("work") }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val none = remember { MutableInteractionSource() }

    Box(
        Modifier.fillMaxSize().background(Color(0x59000000))
            .clickable(interactionSource = none, indication = null, onClick = onClose)
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            Column(
                Modifier.width(300.dp).fillMaxHeight(0.86f)
                    .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
                    .background(PANEL)
                    .clickable(interactionSource = none, indication = null) {}
                    .pointerInput(Unit) {
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = { if (total > 80f) onClose() },
                        ) { _, dx -> total += dx }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Desk Notes", color = PANEL_TEXT, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        val n = NotesStore.create(section = tab)
                        onOpenNote(n.id)
                    }) { Icon(Icons.Outlined.Add, contentDescription = "New note", tint = PANEL_TEXT) }
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C1C1B)).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for ((key, label) in listOf("work" to "Work", "personal" to "Personal")) {
                        val count = notes.count { it.section == key }
                        val on = tab == key
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (on) Color(0xFF3A3936) else Color.Transparent)
                                .clickable { tab = key },
                            contentAlignment = Alignment.Center
                        ) { Text("$label · $count", color = if (on) PANEL_TEXT else PANEL_MUTED, fontSize = 13.sp) }
                    }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                    items(notes.filter { it.section == tab }, key = { it.id }) { note ->
                        NoteCard(note, maxLines = 6, onOpen = { onOpenNote(note.id) }, trailing = {
                            IconButton(onClick = { onPin(note) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.PushPin,
                                    contentDescription = if (note.pinned) "Unpin from screen" else "Pin on screen",
                                    tint = noteColor(note.color).ink.copy(alpha = if (note.pinned) 1f else 0.45f),
                                    modifier = Modifier.size(18.dp))
                            }
                        })
                    }
                }
                Text("Swipe right to close · Pin a note to keep it on screen", color = PANEL_MUTED, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
    }
}

/** A paper note card: title in handwriting, then lines with tickable boxes. */
@Composable
fun NoteCard(note: Note, maxLines: Int, onOpen: () -> Unit, trailing: @Composable () -> Unit = {}, modifier: Modifier = Modifier) {
    val c = noteColor(note.color)
    val lines = Markdown.lines(note.text)
    val firstReal = lines.indexOfFirst { it.plain.isNotBlank() }
    Column(
        modifier.fillMaxWidth().shadow(4.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
            .background(c.paper).clickable(onClick = onOpen).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(note.title, fontFamily = FontFamily.Cursive, fontSize = 21.sp, color = c.ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing()
        }
        var shown = 0
        lines.forEachIndexed { i, l ->
            if (i == firstReal || l.plain.isBlank() || shown >= maxLines) return@forEachIndexed
            shown++
            Row(Modifier.padding(start = (l.level * 12).dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                when (l.kind) {
                    Markdown.Kind.CHECK -> Icon(
                        if (l.checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        contentDescription = if (l.checked) "Done, tap to untick" else "Tap to tick",
                        tint = c.ink.copy(alpha = if (l.checked) 0.45f else 1f),
                        modifier = Modifier.size(20.dp).clickable { NotesStore.toggleCheck(note.id, i) }
                    )
                    Markdown.Kind.BULLET -> Text("•", color = c.ink, fontSize = 13.sp)
                    Markdown.Kind.NUM -> Text("${l.num}.", color = c.ink, fontSize = 13.sp)
                    Markdown.Kind.PLAIN -> {}
                }
                if (l.kind != Markdown.Kind.PLAIN) Spacer(Modifier.width(6.dp))
                Text(Markdown.styled(l, c.ink, c.ink.copy(alpha = 0.45f)), fontSize = 13.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Drag using the finger's position on the whole screen (the window itself
 *  moves under the finger, so its own coordinates can't be used). A touch
 *  that doesn't move counts as a tap. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.screenDrag(
    onStart: () -> Unit, onMove: (Float, Float) -> Unit, onEnd: () -> Unit, onTap: () -> Unit = {},
): Modifier = composed {
    val st = remember { FloatArray(2) }
    var moved by remember { mutableStateOf(false) }
    pointerInteropFilter { e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { st[0] = e.rawX; st[1] = e.rawY; moved = false; onStart() }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - st[0]; val dy = e.rawY - st[1]
                if (!moved && dx * dx + dy * dy > 144f) moved = true
                if (moved) onMove(dx, dy)
            }
            MotionEvent.ACTION_UP -> if (moved) onEnd() else onTap()
            MotionEvent.ACTION_CANCEL -> if (moved) onEnd()
        }
        true
    }
}

/** A note floating over other apps; drag the top strip to move it. */
@Composable
fun PinnedNote(
    noteId: String, onDragStart: () -> Unit, onDrag: (Float, Float) -> Unit, onDragEnd: () -> Unit,
    onOpen: () -> Unit, onUnpin: () -> Unit,
) {
    val notes by NotesStore.notes.collectAsState()
    val note = notes.firstOrNull { it.id == noteId } ?: return
    val c = noteColor(note.color)
    var small by remember { mutableStateOf(false) }

    if (small) {
        Box(
            Modifier.padding(6.dp).size(46.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(c.paper)
                .screenDrag(onDragStart, onDrag, onDragEnd, onTap = { small = false }),
            contentAlignment = Alignment.Center
        ) { Text(note.title.take(1).uppercase(), color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        return
    }
    Column(Modifier.padding(10.dp).width(220.dp).rotate(-1.5f)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(c.strip),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.weight(1f).height(36.dp).screenDrag(onDragStart, onDrag, onDragEnd).padding(start = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.ink.copy(alpha = 0.25f)))
            }
            IconButton(onClick = { small = true }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Remove, contentDescription = "Shrink to a small dot", tint = c.ink, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onUnpin, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Unpin from screen", tint = c.ink, modifier = Modifier.size(18.dp))
            }
        }
        NoteCard(note, maxLines = 8, onOpen = onOpen,
            modifier = Modifier.clip(RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)))
    }
}
