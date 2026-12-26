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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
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
import io.anit.desknotes.ui.Grotesk
import io.anit.desknotes.ui.LocalN
import io.anit.desknotes.ui.Mono
import io.anit.desknotes.ui.NCheck
import io.anit.desknotes.ui.NIconButton
import io.anit.desknotes.ui.NIcons
import io.anit.desknotes.ui.label
import io.anit.desknotes.ui.taskCount
import io.anit.desknotes.ui.EditorScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.border

/** The drawer that slides in from the right edge over any app. */
@Composable
fun DrawerPanel(
    onClose: () -> Unit, onPin: (Note) -> Unit,
    startEditing: String? = null, onEditing: (Boolean) -> Unit = {},
) {
    val n = LocalN.current
    val notes by NotesStore.notes.collectAsState()
    val tabs by NotesStore.tabs.collectAsState()
    // opens on the first tab (on the other one when only that has notes)
    var tab by remember { mutableStateOf(tabs.firstOrNull { t -> notes.any { it.section == t } } ?: tabs[0]) }
    // finished points start tucked away every time the drawer opens
    var doneOpen by remember { mutableStateOf(emptySet<String>()) }
    // The note being edited right here in the drawer (null = the list).
    var editing by remember { mutableStateOf(startEditing) }
    LaunchedEffect(editing) { onEditing(editing != null) }
    val onOpenNote: (String) -> Unit = { editing = it }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val dragScope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val reorder = remember { io.anit.desknotes.ui.Reorder(listState, dragScope, haptic) { ids, moved -> NotesStore.arrange(ids, moved) } }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val none = remember { MutableInteractionSource() }

    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000))
            .clickable(interactionSource = none, indication = null, onClick = onClose)
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { it },
            exit = slideOutHorizontally(tween(160)) { it },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            if (editing != null) {
                val shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
                Box(
                    Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f).clip(shape).background(n.bg)
                        .border(1.dp, n.borderStrong, shape)
                        .clickable(interactionSource = none, indication = null) {}
                        .onPreviewKeyEvent { e ->
                            if (e.key == Key.Back && e.type == KeyEventType.KeyUp) { editing = null; true } else false
                        }
                        .padding(top = 6.dp)
                ) {
                    key(editing) {
                        EditorScreen(noteId = editing!!, onBack = { editing = null }, overlay = true)
                    }
                }
                return@AnimatedVisibility
            }
            Column(
                Modifier.width(310.dp).fillMaxHeight(0.86f)
                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                    .background(n.bg)
                    .border(1.dp, n.borderStrong, RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                    .clickable(interactionSource = none, indication = null) {}
                    .pointerInput(Unit) {
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = { if (total > 80f) onClose() },
                        ) { _, dx -> total += dx }
                    }
                    .padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("DESK NOTES", style = label(n.secondary), modifier = Modifier.weight(1f))
                    NIconButton(NIcons.Plus, "New note", {
                        val note = NotesStore.create(section = tab)
                        onOpenNote(note.id)
                    }, size = 18.dp)
                }
                // Personal / Work switch
                Row(
                    Modifier.padding(end = 10.dp, top = 6.dp, bottom = 8.dp).fillMaxWidth()
                        .border(1.dp, n.borderStrong, RoundedCornerShape(999.dp)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (key in tabs) {
                        val name = key.uppercase()
                        val count = notes.count { it.section == key }
                        val on = tab == key
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(999.dp))
                                .background(if (on) n.display else Color.Transparent)
                                .clickable { tab = key },
                            contentAlignment = Alignment.Center
                        ) { Text("$name $count", style = label(if (on) n.onDisplay else n.secondary)) }
                    }
                }
                val inTab = notes.filter { it.section == tab }
                LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    items(reorder.sorted(inTab) { it.id }, key = { it.id }) { note ->
                        // each note is its own tile, so it's clear where one ends
                        NoteCard(note, maxLines = 5, onOpen = { onOpenNote(note.id) },
                            hold = reorder.hold(note.id, inTab.map { it.id }), trailing = {
                            NIconButton(NIcons.Pin, if (note.pinned) "Unpin from screen" else "Pin on screen",
                                { onPin(note) }, tint = if (note.pinned) n.display else n.disabled, size = 18.dp)
                        },
                            doneOpen = note.id in doneOpen,
                            onDone = { doneOpen = if (note.id in doneOpen) doneOpen - note.id else doneOpen + note.id },
                            modifier = reorder.lift(this, note.id).padding(bottom = 10.dp).clip(RoundedCornerShape(16.dp))
                                .background(n.surface).border(1.dp, n.border, RoundedCornerShape(16.dp)),
                            inner = PaddingValues(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
                        )
                    }
                }
                val sorting by io.anit.desknotes.data.Organizer.state.collectAsState()
                if (sorting.working || sorting.message.isNotEmpty()) io.anit.desknotes.ui.SortedLine()
                else Text("SWIPE RIGHT TO CLOSE", style = label(n.disabled),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

/** A note: title, then lines with tickable square boxes. */
@Composable
fun NoteCard(
    note: Note, maxLines: Int, onOpen: () -> Unit, trailing: @Composable () -> Unit = {}, modifier: Modifier = Modifier,
    inner: PaddingValues = PaddingValues(vertical = 8.dp), hold: Modifier = Modifier,
    doneOpen: Boolean, onDone: () -> Unit,
) {
    val n = LocalN.current
    val labels by io.anit.desknotes.data.TaskAI.labels.collectAsState()
    val written by io.anit.desknotes.data.Writer.version.collectAsState()
    val title = remember(note, labels, written) { note.header }
    val lines = Markdown.lines(note.text)
    val hidden = if (doneOpen) emptySet() else io.anit.desknotes.data.Brief.finished(note.text).hidden
    // the title line isn't repeated below (a made-up title isn't a line of the note)
    val titleLine = lines.indexOfFirst { it.plain.trim() == title }
    val (done, total) = taskCount(note.text)
    Column(modifier.fillMaxWidth().clickable(onClick = onOpen).then(hold).padding(inner)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontFamily = Grotesk, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = n.display,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (total > 0) Text("$done/$total", fontFamily = Mono, fontSize = 12.sp, color = n.secondary,
                modifier = Modifier.padding(start = 8.dp))
            trailing()
        }
        io.anit.desknotes.ui.DoneBar(note.text, doneOpen, onDone,
            Modifier.padding(end = 10.dp), small = true)
        var shown = 0
        lines.forEachIndexed { i, l ->
            if (i == titleLine || i in hidden || l.plain.isBlank() || shown >= maxLines) return@forEachIndexed
            shown++
            Row(Modifier.padding(start = (l.level * 12).dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                when (l.kind) {
                    Markdown.Kind.CHECK -> Box(
                        Modifier.size(24.dp).clickable(onClickLabel = if (l.checked) "Untick" else "Tick") {
                            NotesStore.toggleCheck(note.id, i)
                        },
                        contentAlignment = Alignment.CenterStart,
                    ) { NCheck(l.checked, 15.dp) }
                    Markdown.Kind.BULLET -> Text(io.anit.desknotes.ui.bulletFor(l.level), color = n.secondary, fontSize = 13.sp, modifier = Modifier.width(20.dp))
                    Markdown.Kind.NUM -> Text("${l.num}.", color = n.secondary, fontFamily = Mono, fontSize = 12.sp,
                        modifier = Modifier.width(20.dp))
                    Markdown.Kind.PLAIN -> {}
                }
                if (l.kind != Markdown.Kind.PLAIN) Spacer(Modifier.width(4.dp))
                Text(Markdown.styled(l, n.primary, n.disabled), fontFamily = Grotesk, fontSize = 14.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (io.anit.desknotes.data.TaskAI.isTask(l)) io.anit.desknotes.ui.TaskLabel(l.plain, small = true, note = note, line = i)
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

/** A note floating over other apps; drag the top line to move it. */
@Composable
fun PinnedNote(
    noteId: String, onDragStart: () -> Unit, onDrag: (Float, Float) -> Unit, onDragEnd: () -> Unit,
    onOpen: () -> Unit, onUnpin: () -> Unit,
) {
    val n = LocalN.current
    val notes by NotesStore.notes.collectAsState()
    val note = notes.firstOrNull { it.id == noteId } ?: return
    var small by remember { mutableStateOf(false) }
    val doneOpen by NotesStore.doneOpen.collectAsState()

    if (small) {
        Box(
            Modifier.padding(6.dp).size(46.dp).clip(CircleShape).background(n.bg).border(1.dp, n.borderStrong, CircleShape)
                .screenDrag(onDragStart, onDrag, onDragEnd, onTap = { small = false }),
            contentAlignment = Alignment.Center
        ) {
            val (done, total) = taskCount(note.text)
            if (total > done) Box(Modifier.size(8.dp).clip(CircleShape).background(n.red))
            else Text(note.header.take(1).uppercase(), fontFamily = Mono, fontSize = 16.sp, color = n.display)
        }
        return
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.padding(10.dp).width(220.dp).clip(shape).background(n.bg).border(1.dp, n.borderStrong, shape)
            .padding(start = 14.dp, end = 4.dp, bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).height(40.dp).screenDrag(onDragStart, onDrag, onDragEnd),
                contentAlignment = Alignment.CenterStart
            ) { Text("PINNED", style = label(n.secondary)) }
            NIconButton(NIcons.Minus, "Shrink to a small dot", { small = true }, n.secondary, size = 16.dp)
            NIconButton(NIcons.Close, "Unpin from screen", onUnpin, n.secondary, size = 16.dp)
        }
        NoteCard(note, maxLines = 8, onOpen = onOpen, modifier = Modifier.padding(end = 10.dp),
            doneOpen = noteId in doneOpen, onDone = { NotesStore.toggleDoneOpen(noteId) })
    }
}
