package io.anit.desknotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.anit.desknotes.data.Markdown
import io.anit.desknotes.data.Note
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.data.Organizer
import io.anit.desknotes.data.Sync
import io.anit.desknotes.data.Writer
import io.anit.desknotes.overlay.Edge
import kotlinx.coroutines.launch

/** (done, total) tick boxes in a note. */
fun taskCount(text: String): Pair<Int, Int> {
    val checks = Markdown.lines(text).filter { it.kind == Markdown.Kind.CHECK }
    return checks.count { it.checked } to checks.size
}

@Composable
fun ManagerScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val n = LocalN.current
    val notes by NotesStore.notes.collectAsState()
    val collapsed by NotesStore.collapsed.collectAsState()
    val tabs by NotesStore.tabs.collectAsState()
    val syncStatus by Sync.status.collectAsState()
    var query by remember { mutableStateOf("") }
    var newMenu by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Note?>(null) }
    var edgeOn by remember { mutableStateOf(Edge.isEnabled(context)) }
    var syncOpen by remember { mutableStateOf(false) }
    var writerOpen by remember { mutableStateOf(false) }
    val writer by Writer.state.collectAsState()
    val sorting by Organizer.state.collectAsState()

    val listState = rememberLazyListState()
    val dragScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val reorder = remember { Reorder(listState, dragScope, haptic) { ids, moved -> NotesStore.arrange(ids, moved) } }

    fun newNote(section: String) {
        val note = NotesStore.create(section = section)
        onOpen(note.id)
    }

    val open = notes.sumOf { taskCount(it.text).let { (d, t) -> t - d } }

    Column(Modifier.fillMaxSize().background(n.bg).statusBarsPadding().navigationBarsPadding()) {
        // ---- top line: name and sync state (tap to open sync)
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("DESK NOTES", style = label(n.secondary), modifier = Modifier.weight(1f))
            Text(
                "[" + when {
                    sorting.working -> "AI SORTING"
                    writer.step == Writer.Step.DOWNLOADING -> "AI ${writer.percent}%"
                    writer.writing -> "AI WRITING"
                    sorting.on || (writer.step == Writer.Step.READY && writer.on) -> "AI ON"
                    else -> "AI OFF"
                } + "]", style = label(n.secondary), maxLines = 1,
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "AI writer settings") { writerOpen = true }
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            )
            Text(
                "[" + syncStatus.uppercase() + "]", style = label(n.secondary), maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Sync settings") { syncOpen = true }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            )
        }

        // ---- big dotted count
        Row(Modifier.padding(start = 20.dp, top = 12.dp), verticalAlignment = Alignment.Bottom) {
            Text(notes.size.toString().padStart(2, '0'), fontFamily = Dot, fontWeight = FontWeight.Bold,
                fontSize = 72.sp, lineHeight = 72.sp, color = n.display)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("NOTES", style = label(n.secondary))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (open > 0) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(n.red))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (open == 1) "1 OPEN TASK" else "$open OPEN TASKS", style = label(n.primary))
                }
            }
        }

        // ---- search, underlined
        Row(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(NIcons.Search, contentDescription = null, tint = n.secondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (query.isEmpty()) Text("SEARCH", style = label(n.disabled, 13))
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = TextStyle(fontFamily = Grotesk, fontSize = 16.sp, color = n.primary),
                    cursorBrush = SolidColor(n.primary), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) NIconButton(NIcons.Close, "Clear search", { query = "" }, n.secondary, size = 18.dp)
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = n.borderStrong)

        SortedLine(Modifier.padding(horizontal = 20.dp))

        val q = query.trim().lowercase()
        LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(horizontal = 20.dp)) {
            for (key in tabs) {
                val name = key.uppercase()
                val list = notes.filter { it.section == key && (q.isEmpty() || it.text.lowercase().contains(q)) }
                if (q.isNotEmpty() && list.isEmpty()) continue
                val isOpen = q.isNotEmpty() || key !in collapsed
                item(key = "sec-$key") {
                    SectionRow(name, list.size, isOpen,
                        onToggle = { if (q.isEmpty()) NotesStore.setCollapsed(key, isOpen) },
                        onAdd = { newNote(key) },
                        other = tabs[1].takeIf { key == tabs[0] && q.isEmpty() },
                        // to the top, or the list would stay with the one that moved down
                        onSwap = { listState.requestScrollToItem(0); NotesStore.setFirstTab(tabs[1]) })
                }
                if (isOpen) {
                    items(reorder.sorted(list) { it.id }, key = { it.id }) { note ->
                        NoteRow(
                            note,
                            lift = reorder.lift(this, note.id),
                            hold = { onHold -> reorder.hold(note.id, list.map { it.id }, q.isEmpty(), onHold) },
                            onOpen = { onOpen(note.id) },
                            onPin = { Edge.togglePin(context, note) },
                            onMove = { NotesStore.update(note.id) { it.copy(section = if (it.section == "work") "personal" else "work") } },
                            onDelete = { if (note.text.isBlank()) NotesStore.delete(note.id) else toDelete = note },
                        )
                    }
                    if (list.isNotEmpty()) item(key = "end-$key") { HorizontalDivider(color = n.border) }
                }
            }
            if (q.isNotEmpty() && notes.none { it.text.lowercase().contains(q) }) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Nothing found.", fontFamily = Grotesk, fontSize = 18.sp, color = n.secondary)
                        Spacer(Modifier.height(6.dp))
                        Text("[NO NOTE HAS \"${query.trim().uppercase()}\"]", style = label(n.disabled))
                    }
                }
            }
        }

        // ---- bottom buttons
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                NPill("+ New note", { newMenu = true }, Modifier.fillMaxWidth(), primary = true)
                DropdownMenu(expanded = newMenu, onDismissRequest = { newMenu = false }, containerColor = n.surface) {
                    for (key in tabs) DropdownMenuItem(text = { Text("${key.uppercase()} NOTE", style = label(n.primary, 13)) },
                        onClick = { newMenu = false; newNote(key) })
                }
            }
            NPill(if (edgeOn) "Edge: on" else "Edge: off", { edgeOn = Edge.toggle(context) }, Modifier.weight(1f))
        }
    }

    if (syncOpen) SyncDialog(onClose = { syncOpen = false })
    if (writerOpen) WriterDialog(onClose = { writerOpen = false })

    toDelete?.let { note ->
        NDialog(
            title = "Delete this note?",
            onDismiss = { toDelete = null },
            confirm = { NPill("Delete", { NotesStore.delete(note.id); toDelete = null }, danger = true, small = true) },
            dismiss = { NPill("Cancel", { toDelete = null }, small = true) },
        ) { Text("It goes from your phone and your computer. This can't be undone.", fontFamily = Grotesk, color = n.secondary) }
    }
}

@Composable
private fun SectionRow(name: String, count: Int, open: Boolean, onToggle: () -> Unit, onAdd: () -> Unit, other: String?, onSwap: () -> Unit) {
    val n = LocalN.current
    Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(CircleShape).clickable(onClickLabel = if (open) "Fold $name" else "Open $name", onClick = onToggle)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (open) NIcons.Down else NIcons.Right, contentDescription = null, tint = n.primary,
                modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(name, style = label(n.primary))
            Spacer(Modifier.width(8.dp))
            Text(count.toString().padStart(2, '0'), style = label(n.disabled))
        }
        // on the top one: swap the two, here, in the drawer and on the computer
        if (other != null) NIconButton(NIcons.Order, "Put $other first", onSwap, n.secondary, size = 18.dp)
        NIconButton(NIcons.Plus, "New ${name.lowercase()} note", onAdd, size = 18.dp)
    }
}

/** "SORTED 5 POINTS · ..." with an undo, after notes were sorted. */
@Composable
fun SortedLine(modifier: Modifier = Modifier) {
    val n = LocalN.current
    val s by Organizer.state.collectAsState()
    if (!s.working && s.message.isEmpty()) return
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("[" + (if (s.working) "SORTING…" else s.message.uppercase()) + "]", style = label(n.secondary), maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        if (!s.working) Text("UNDO", style = label(n.display),
            modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Undo the sorting") { Organizer.undo() }
                .padding(horizontal = 12.dp, vertical = 14.dp))
    }
}

@Composable
private fun NoteRow(note: Note, lift: Modifier, hold: (onHold: () -> Unit) -> Modifier, onOpen: () -> Unit, onPin: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    val n = LocalN.current
    var menu by remember { mutableStateOf(false) }
    val (done, total) = taskCount(note.text)
    val labels by io.anit.desknotes.data.TaskAI.labels.collectAsState()
    val written by Writer.version.collectAsState()
    val (title, subtitle) = remember(note, labels, written) { note.heads }
    // hold and let go: menu; hold and drag: arrange
    Column(lift.background(n.bg)) {
        HorizontalDivider(color = n.border)
        Box {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(onClick = onOpen).then(hold { menu = true })
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontFamily = Grotesk, fontSize = 16.sp, color = n.display,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, fontFamily = Grotesk, fontSize = 14.sp, color = n.secondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                if (total > 0) {
                    Spacer(Modifier.width(12.dp))
                    Text("$done/$total", fontFamily = Mono, fontSize = 12.sp, color = n.secondary)
                }
                if (note.pinned) {
                    Spacer(Modifier.width(10.dp))
                    Icon(NIcons.Pin, contentDescription = "Pinned on screen", tint = n.primary, modifier = Modifier.size(16.dp))
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = n.surface) {
                DropdownMenuItem(
                    text = { Text(if (note.pinned) "UNPIN FROM SCREEN" else "PIN ON SCREEN", style = label(n.primary, 13)) },
                    leadingIcon = { Icon(NIcons.Pin, null, tint = n.primary, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onPin() })
                DropdownMenuItem(
                    text = { Text(if (note.section == "work") "MOVE TO PERSONAL" else "MOVE TO WORK", style = label(n.primary, 13)) },
                    leadingIcon = { Icon(NIcons.Swap, null, tint = n.primary, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onMove() })
                DropdownMenuItem(
                    text = { Text("DELETE", style = label(n.red, 13)) },
                    leadingIcon = { Icon(NIcons.Trash, null, tint = n.red, modifier = Modifier.size(18.dp)) },
                    onClick = { menu = false; onDelete() })
            }
        }
    }
}

/** An underlined text box with a small capital label above it. */
@Composable
private fun NField(title: String, value: String, onChange: (String) -> Unit, password: Boolean = false, email: Boolean = false) {
    val n = LocalN.current
    Column(Modifier.fillMaxWidth()) {
        Text(title.uppercase(), style = label(n.secondary))
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(fontFamily = Grotesk, fontSize = 16.sp, color = n.primary),
            cursorBrush = SolidColor(n.primary),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = when {
                password -> KeyboardType.Password; email -> KeyboardType.Email; else -> KeyboardType.Text
            }),
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        )
        HorizontalDivider(color = n.borderStrong)
    }
}

/** The optional AI writer: download, turn on or off, delete. */
@Composable
private fun WriterDialog(onClose: () -> Unit) {
    val n = LocalN.current
    val s by Writer.state.collectAsState()
    val ready = s.step == Writer.Step.READY
    NDialog(
        title = "AI",
        onDismiss = onClose,
        confirm = {
            when {
                ready -> NPill(if (s.on) "Writer off" else "Writer on", { Writer.setOn(!s.on) }, primary = !s.on, small = true)
                s.step == Writer.Step.NONE -> NPill("Download ${Writer.SIZE_MB} MB", { Writer.download() }, primary = true, small = true)
                else -> NPill("Hide", onClose, small = true)
            }
        },
        dismiss = {
            when {
                ready -> NPill("Delete writer", { Writer.remove() }, danger = true, small = true, enabled = !s.writing)
                s.step == Writer.Step.DOWNLOADING -> NPill("Cancel", { Writer.cancelDownload() }, small = true)
                else -> NPill("Not now", onClose, small = true)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val sorting by Organizer.state.collectAsState()
            val notes by NotesStore.notes.collectAsState()
            val old = remember(notes) { Organizer.old().size }
            Text("Sorting: when you close a new note, its points move to the notes they belong to. Not sure means \"Other\".",
                fontFamily = Grotesk, fontSize = 14.sp, color = n.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NPill(if (sorting.on) "Sorting: on" else "Sorting: off", { Organizer.setOn(!sorting.on) }, small = true, primary = sorting.on)
                if (old > 0) NPill(if (sorting.working) "Sorting…" else "Sort $old old", { Organizer.sortOld(); onClose() }, small = true, enabled = !sorting.working)
            }
            HorizontalDivider(color = n.border)
            Text("Writer: a short brief of what's done in a note. Both run only on this phone, so your notes aren't sent anywhere for it.",
                fontFamily = Grotesk, fontSize = 14.sp, color = n.primary)
            Text("The writer starts after you change a note, works for a few seconds, then closes and gives its memory back. It takes about 750 MB of storage.",
                fontFamily = Grotesk, fontSize = 14.sp, color = n.secondary)
            val line = when {
                s.step == Writer.Step.DOWNLOADING -> "[DOWNLOADING ${s.percent}%]"
                s.step == Writer.Step.CHECKING -> "[CHECKING THE FILE]"
                s.writing -> "[WRITING]"
                ready && s.lastMs > 0 -> "[LAST RUN ${"%.1f".format(s.lastMs / 1000.0)} S · PEAK ${s.lastMb} MB]"
                ready -> if (s.on) "[ON · NOT USED YET]" else "[OFF]"
                else -> ""
            }
            if (line.isNotEmpty()) Text(line, style = label(n.secondary))
            if (s.problem.isNotEmpty()) Text(s.problem, fontFamily = Grotesk, fontSize = 14.sp, color = n.primary)
        }
    }
}

@Composable
private fun SyncDialog(onClose: () -> Unit) {
    val n = LocalN.current
    val signedIn by Sync.email.collectAsState()
    val status by Sync.status.collectAsState()
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }

    var newPassword by remember { mutableStateOf(false) }
    if (newPassword) { PasswordDialog(signedIn, email, onClose); return }

    if (signedIn != null) {
        NDialog(
            title = "Sync",
            onDismiss = onClose,
            confirm = { NPill("Sync now", { Sync.kick(); onClose() }, primary = true, small = true) },
            dismiss = { NPill("Sign out", { Sync.signOut(); onClose() }, small = true) },
        ) {
            Column {
                Text("Signed in as $signedIn", fontFamily = Grotesk, color = n.primary)
                Spacer(Modifier.height(8.dp))
                Text("[" + status.uppercase() + "]", style = label(n.secondary))
                Text("NEW PASSWORD", style = label(n.display),
                    modifier = Modifier.padding(top = 8.dp).clip(CircleShape).clickable { newPassword = true }.padding(vertical = 14.dp))
            }
        }
        return
    }

    fun go(create: Boolean) {
        if (email.isBlank() || password.length < 6) {
            message = "Type your email and a password of 6 or more characters."
            return
        }
        working = true
        message = "[WORKING…]"
        scope.launch {
            val err = Sync.signIn(email.trim(), password, create)
            working = false
            if (err == null) { onClose() } else { message = err }
        }
    }

    NDialog(
        title = "Sync with your computer",
        onDismiss = onClose,
        confirm = { NPill("Sign in", { go(false) }, primary = true, small = true, enabled = !working) },
        dismiss = { NPill("Create account", { go(true) }, small = true, enabled = !working) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Use the same email and password on your computer. First time? Type them and tap Create account.",
                fontFamily = Grotesk, fontSize = 14.sp, color = n.secondary)
            NField("Email", email, { email = it }, email = true)
            NField("Password", password, { password = it }, password = true)
            Text("FORGOT PASSWORD?", style = label(n.display),
                modifier = Modifier.clip(CircleShape).clickable { newPassword = true }.padding(vertical = 8.dp))
            if (message.isNotEmpty()) Text(message, fontFamily = Grotesk, fontSize = 14.sp, color = n.primary)
        }
    }
}

/** A new password: at once while signed in, else with an emailed link. */
@Composable
private fun PasswordDialog(signedIn: String?, startEmail: String, onClose: () -> Unit) {
    val n = LocalN.current
    val scope = rememberCoroutineScope()
    // signing in happens inside this dialog, so it keeps the way it was opened
    val known = remember { signedIn }
    var email by remember { mutableStateOf(startEmail) }
    var link by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }

    fun run(busy: String, ok: String?, work: suspend () -> String?) {
        working = true; message = busy
        scope.launch {
            val err = work()
            working = false
            if (err == null && ok == null) onClose() else message = err ?: ok!!
        }
    }
    NDialog(
        title = "New password",
        onDismiss = { if (!working) onClose() },
        confirm = {
            NPill("Save password", {
                if (password.length < 6) message = "The new password needs 6 or more characters."
                else run("[WORKING…]", null) { if (known != null) Sync.changePassword(password) else Sync.reset(link, password) }
            }, primary = true, small = true, enabled = !working)
        },
        dismiss = { NPill("Cancel", onClose, small = true, enabled = !working) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (known != null) Text("For $known. Your other devices then need the new password too.",
                fontFamily = Grotesk, fontSize = 14.sp, color = n.secondary)
            else {
                Text("1. Get an email with a link.\n2. Don't open the link: hold it, copy it and paste it below.\n3. Choose a new password.",
                    fontFamily = Grotesk, fontSize = 14.sp, color = n.secondary)
                NField("Email", email, { email = it }, email = true)
                NPill("Send email", {
                    if ('@' !in email) message = "Type your email first."
                    else run("[SENDING…]", "If that email has an account, the link is on its way. Check spam too.") { Sync.forgot(email.trim()) }
                }, small = true, enabled = !working)
                NField("Link from the email", link, { link = it })
            }
            NField("New password", password, { password = it })
            if (message.isNotEmpty()) Text(message, fontFamily = Grotesk, fontSize = 14.sp, color = n.primary)
        }
    }
}
