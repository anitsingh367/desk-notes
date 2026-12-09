package io.anit.desknotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.anit.desknotes.data.Note
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.data.Sync
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch
import io.anit.desknotes.overlay.Edge

private val SECTIONS = listOf(
    Triple("work", "Work", Icons.Outlined.WorkOutline),
    Triple("personal", "Personal", Icons.Outlined.Home),
)

@Composable
fun ManagerScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val notes by NotesStore.notes.collectAsState()
    val collapsed by NotesStore.collapsed.collectAsState()
    var query by remember { mutableStateOf("") }
    var newMenu by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Note?>(null) }
    var edgeOn by remember { mutableStateOf(Edge.isEnabled(context)) }
    var syncOpen by remember { mutableStateOf(false) }
    val syncStatus by Sync.status.collectAsState()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    fun newNote(section: String) {
        val n = NotesStore.create(section = section)
        onOpen(n.id)
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding()
    ) {
        Text(
            "Desk Notes", fontSize = 22.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp)
        )
        Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { newMenu = true }, modifier = Modifier.fillMaxWidth()) { Text("New note") }
                DropdownMenu(expanded = newMenu, onDismissRequest = { newMenu = false }) {
                    DropdownMenuItem(text = { Text("Work note") }, onClick = { newMenu = false; newNote("work") })
                    DropdownMenuItem(text = { Text("Personal note") }, onClick = { newMenu = false; newNote("personal") })
                }
            }
            OutlinedButton(
                onClick = { edgeOn = Edge.toggle(context) },
                modifier = Modifier.weight(1f)
            ) { Text(if (edgeOn) "Edge drawer: on" else "Edge drawer: off") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Search notes") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().padding(14.dp)
        )

        val q = query.trim().lowercase()
        LazyColumn(Modifier.weight(1f)) {
            for ((key, name, icon) in SECTIONS) {
                val list = notes.filter { it.section == key && (q.isEmpty() || it.text.lowercase().contains(q)) }
                if (q.isNotEmpty() && list.isEmpty()) continue
                val open = q.isNotEmpty() || key !in collapsed
                item(key = "sec-$key") {
                    SectionRow(name, icon, list.size, open,
                        onToggle = { if (q.isEmpty()) NotesStore.setCollapsed(key, open) },
                        onAdd = { newNote(key) })
                }
                if (open) items(list, key = { it.id }) { note ->
                    NoteRow(
                        note,
                        onOpen = { onOpen(note.id) },
                        onPin = { Edge.togglePin(context, note) },
                        onMove = { NotesStore.update(note.id) { it.copy(section = if (it.section == "work") "personal" else "work") } },
                        onDelete = { if (note.text.isBlank()) NotesStore.delete(note.id) else toDelete = note },
                    )
                }
            }
            if (q.isNotEmpty() && notes.none { it.text.lowercase().contains(q) }) {
                item { Text("No notes match your search.", color = muted, modifier = Modifier.padding(30.dp)) }
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { syncOpen = true }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Sync: $syncStatus", color = muted, fontSize = 13.sp, modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Sync…", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
        }
    }

    if (syncOpen) SyncDialog(onClose = { syncOpen = false })

    toDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this note?") },
            text = { Text("This can't be undone.") },
            confirmButton = { TextButton(onClick = { NotesStore.delete(n.id); toDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionRow(name: String, icon: ImageVector, count: Int, open: Boolean, onToggle: () -> Unit, onAdd: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (open) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, contentDescription = null,
            tint = muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, fontWeight = FontWeight.Medium, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text("$count note" + if (count == 1) "" else "s", color = muted, fontSize = 12.sp)
        IconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, contentDescription = "New ${name.lowercase()} note", tint = muted) }
    }
}

@Composable
private fun NoteRow(note: Note, onOpen: () -> Unit, onPin: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 46.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(noteColor(note.color).strip))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(note.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            if (note.subtitle.isNotEmpty()) {
                Text(note.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = muted)
            }
        }
        IconButton(onClick = onPin, modifier = Modifier.alpha(if (note.pinned) 1f else 0.55f)) {
            Icon(Icons.Outlined.PushPin, contentDescription = if (note.pinned) "Unpin from screen" else "Pin on screen")
        }
        IconButton(onClick = onMove, modifier = Modifier.alpha(0.55f)) {
            Icon(Icons.Outlined.SwapHoriz,
                contentDescription = if (note.section == "work") "Move to Personal" else "Move to Work")
        }
        IconButton(onClick = onDelete, modifier = Modifier.alpha(0.55f)) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete this note")
        }
    }
}


@Composable
private fun SyncDialog(onClose: () -> Unit) {
    val signedIn by Sync.email.collectAsState()
    val status by Sync.status.collectAsState()
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }

    if (signedIn != null) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Sync") },
            text = { Column { Text("Signed in as $signedIn"); Spacer(Modifier.height(6.dp)); Text(status, fontSize = 13.sp) } },
            confirmButton = { TextButton(onClick = { Sync.kick(); onClose() }) { Text("Sync now") } },
            dismissButton = { TextButton(onClick = { Sync.signOut(); onClose() }) { Text("Sign out") } },
        )
        return
    }

    fun go(create: Boolean) {
        if (email.isBlank() || password.length < 6) {
            message = "Type your email and a password of 6 or more characters."
            return
        }
        working = true
        message = "Working…"
        scope.launch {
            val err = Sync.signIn(email.trim(), password, create)
            working = false
            if (err == null) { onClose() } else { message = err }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Sync with your computer") },
        text = {
            Column {
                Text("Use the same email and password on your computer. First time? Type them and tap Create account.", fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (message.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(message, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(enabled = !working, onClick = { go(false) }) { Text("Sign in") } },
        dismissButton = { TextButton(enabled = !working, onClick = { go(true) }) { Text("Create account") } },
    )
}
