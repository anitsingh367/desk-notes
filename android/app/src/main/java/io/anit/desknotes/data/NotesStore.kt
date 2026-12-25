package io.anit.desknotes.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** All notes, kept in memory and saved to notes.json (same shape as the
 *  desktop app's file). Every change notifies the widgets and the edge drawer. */
object NotesStore {
    private lateinit var file: File
    private lateinit var appContext: Context
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes
    private var ui = JSONObject().put("collapsed", JSONArray())
    private var loaded = false
    private val _collapsed = MutableStateFlow<Set<String>>(emptySet())
    /** Sections folded shut in the Notes Manager. */
    val collapsed: StateFlow<Set<String>> = _collapsed

    private val _doneOpen = MutableStateFlow<Set<String>>(emptySet())
    /** Notes whose finished points are shown (they start tucked away). */
    val doneOpen: StateFlow<Set<String>> = _doneOpen

    /** Called after every change (widgets refresh themselves here). */
    var onChanged: ((Context) -> Unit)? = null
    /** Called after a change made on this phone (starts a sync). */
    var onEdited: (() -> Unit)? = null
    /** Called when the user deletes a note here (tells other devices). */
    var onDeleted: ((Note) -> Unit)? = null

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        appContext = context.applicationContext
        file = File(appContext.filesDir, "notes.json")
        val list = mutableListOf<Note>()
        if (file.exists()) {
            try {
                val root = JSONObject(file.readText())
                ui = root.optJSONObject("ui") ?: ui
                val arr = root.optJSONArray("notes") ?: JSONArray()
                for (i in 0 until arr.length()) list.add(Note.fromJson(arr.getJSONObject(i)))
            } catch (e: Exception) {
                file.copyTo(File(appContext.filesDir, "notes.broken-${System.currentTimeMillis()}.json"), true)
            }
        }
        _notes.value = list
        _collapsed.value = readCollapsed()
        _doneOpen.value = readSet("done_open")
        loaded = true
    }

    fun get(id: String): Note? = _notes.value.firstOrNull { it.id == id }

    fun create(section: String = "work", color: String = "yellow", text: String = ""): Note {
        val note = Note(section = section, color = color, text = text)
        _notes.value = _notes.value + note
        changed()
        onEdited?.invoke()
        return note
    }

    fun update(id: String, change: (Note) -> Note) {
        var hit = false
        _notes.value = _notes.value.map {
            if (it.id == id) { hit = true; change(it).copy(updated = System.currentTimeMillis()) } else it
        }
        if (hit) { changed(); onEdited?.invoke() }
    }

    fun setText(id: String, text: String) = update(id) { it.copy(text = text) }

    fun toggleCheck(id: String, line: Int) = update(id) {
        // a finished point moves up to the other finished ones
        it.copy(text = Markdown.settleDone(it.text, Markdown.toggleCheck(it.text, line)))
    }

    fun delete(id: String) {
        val gone = get(id) ?: return
        _notes.value = _notes.value.filterNot { it.id == id }
        changed()
        onDeleted?.invoke(gone)
    }

    /** A note changed (or appeared) on another device. Keeps this phone's
     *  own settings such as pinning. */
    fun applyRemote(id: String, text: String, color: String, section: String, created: Long, updated: Long): Note {
        val old = get(id)
        val note = (old ?: Note(id = id)).copy(
            text = text, color = color, section = section, created = created, updated = updated,
        )
        _notes.value = if (old == null) _notes.value + note else _notes.value.map { if (it.id == id) note else it }
        changed()
        return note
    }

    /** A note was deleted on another device. */
    fun removeRemote(id: String) {
        if (get(id) == null) return
        _notes.value = _notes.value.filterNot { it.id == id }
        changed()
    }

    private fun readCollapsed(): Set<String> = readSet("collapsed")

    private fun readSet(name: String): Set<String> {
        val arr = ui.optJSONArray(name) ?: return emptySet()
        return (0 until arr.length()).map { arr.optString(it) }.toSet()
    }

    /** Show or tuck away a note's finished points (on this phone only). */
    fun toggleDoneOpen(id: String) {
        val now = if (id in _doneOpen.value) _doneOpen.value - id else _doneOpen.value + id
        ui.put("done_open", JSONArray(now.toList()))
        _doneOpen.value = now
        changed()
    }

    fun setCollapsed(section: String, collapsed: Boolean) {
        val now = if (collapsed) _collapsed.value + section else _collapsed.value - section
        ui.put("collapsed", JSONArray(now.toList()))
        _collapsed.value = now
        save()
    }

    private fun changed() {
        save()
        onChanged?.invoke(appContext)
    }

    private fun save() {
        val snapshot = _notes.value
        val uiCopy = JSONObject(ui.toString())
        scope.launch {
            synchronized(this@NotesStore) {
                val root = JSONObject()
                root.put("version", 3)
                root.put("ui", uiCopy)
                root.put("notes", JSONArray().apply { snapshot.forEach { put(it.toJson()) } })
                val tmp = File(file.parentFile, "notes.json.tmp")
                tmp.writeText(root.toString(2))
                tmp.renameTo(file)
            }
        }
    }
}
