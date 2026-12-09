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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes
    private var ui = JSONObject().put("collapsed", JSONArray())
    private var loaded = false

    /** Called after every change (widgets refresh themselves here). */
    var onChanged: ((Context) -> Unit)? = null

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
        loaded = true
    }

    fun get(id: String): Note? = _notes.value.firstOrNull { it.id == id }

    fun create(section: String = "work", color: String = "yellow", text: String = ""): Note {
        val note = Note(section = section, color = color, text = text)
        _notes.value = _notes.value + note
        changed()
        return note
    }

    fun update(id: String, change: (Note) -> Note) {
        var hit = false
        _notes.value = _notes.value.map {
            if (it.id == id) { hit = true; change(it).copy(updated = System.currentTimeMillis()) } else it
        }
        if (hit) changed()
    }

    fun setText(id: String, text: String) = update(id) { it.copy(text = text) }

    fun toggleCheck(id: String, line: Int) = update(id) { it.copy(text = Markdown.toggleCheck(it.text, line)) }

    fun delete(id: String) {
        _notes.value = _notes.value.filterNot { it.id == id }
        changed()
    }

    fun isCollapsed(section: String): Boolean {
        val arr = ui.optJSONArray("collapsed") ?: return false
        for (i in 0 until arr.length()) if (arr.optString(i) == section) return true
        return false
    }

    fun setCollapsed(section: String, collapsed: Boolean) {
        val now = mutableListOf<String>()
        val arr = ui.optJSONArray("collapsed") ?: JSONArray()
        for (i in 0 until arr.length()) arr.optString(i).let { if (it != section) now.add(it) }
        if (collapsed) now.add(section)
        ui.put("collapsed", JSONArray(now))
        // re-emit so screens redraw
        _notes.value = _notes.value.toList()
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
