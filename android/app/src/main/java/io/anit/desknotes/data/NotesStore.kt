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

    private val _tabs = MutableStateFlow(listOf("personal", "work"))
    /** Personal and Work, in the order to show them. */
    val tabs: StateFlow<List<String>> = _tabs
    /** The order you chose here and that wasn't sent to your other devices yet. */
    val tabToSend: String? get() = _tabs.value[0].takeIf { ui.optBoolean("tab_unsent") }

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
        put(list)
        _collapsed.value = readCollapsed()
        _doneOpen.value = readSet("done_open")
        showTabs(ui.optString("first_tab"))
        loaded = true
    }

    /** The list always stands in order: newest activity, or your own order, first. */
    private fun put(list: List<Note>) { _notes.value = list.sortedByDescending { it.order } }

    fun get(id: String): Note? = _notes.value.firstOrNull { it.id == id }

    fun create(section: String = "work", color: String = "yellow", text: String = ""): Note {
        // rank: on top until something else changes; inbox: sorted when you close it
        val note = Note(section = section, color = color, text = text, rank = System.currentTimeMillis() * 1000, inbox = Organizer.on)
        put(_notes.value + note)
        changed()
        onEdited?.invoke()
        return note
    }

    fun update(id: String, change: (Note) -> Note) {
        var hit = false
        put(_notes.value.map {
            if (it.id == id) { hit = true; change(it).copy(updated = System.currentTimeMillis()) } else it
        })
        if (hit) { changed(); onEdited?.invoke() }
    }

    fun setText(id: String, text: String) = update(id) { it.copy(text = text) }

    /** You just worked on it: up it goes. */
    fun toTop(id: String) = update(id) { it.copy(rank = System.currentTimeMillis() * 1000) }

    /** You dragged [moved] to its place in [ids] (one section, top to bottom). */
    fun arrange(ids: List<String>, moved: String) {
        val i = ids.indexOf(moved)
        if (i < 0) return
        val above = ids.getOrNull(i - 1)?.let { get(it)?.order }
        val below = ids.getOrNull(i + 1)?.let { get(it)?.order }
        val rank = when {
            above == null -> maxOf(System.currentTimeMillis() * 1000, (below ?: 0) + 1000)
            below == null -> above - 1000
            else -> below + (above - below) / 2
        }
        if ((above == null || rank < above) && (below == null || rank > below)) { update(moved) { it.copy(rank = rank) }; return }
        // no room between the two: number the whole section again
        val top = System.currentTimeMillis() * 1000
        apply(ids.mapIndexedNotNull { k, id -> get(id)?.copy(rank = top - k * 1000L) }, emptyList())
    }

    /** Several notes changed (or were added or removed) together. */
    fun apply(changed: List<Note>, removed: List<String>) {
        val now = System.currentTimeMillis()
        val new = changed.associate { it.id to it.copy(updated = now) }
        val gone = _notes.value.filter { it.id in removed }
        val known = _notes.value.map { it.id }.toSet()
        put(_notes.value.filter { it.id !in removed }.map { new[it.id] ?: it } + new.values.filter { it.id !in known })
        changed()
        gone.forEach { onDeleted?.invoke(it) }
        onEdited?.invoke()
    }

    /** Moves one point to the note for [topic] (made if there is none). */
    fun movePoint(id: String, line: Int, topic: String) {
        val from = get(id) ?: return
        val (rest, block) = Organize.take(from.text, line) ?: return
        val to = Organize.home(_notes.value.filter { it.id != id }, from.section, topic)
            ?: Note(section = from.section, color = from.color, topic = topic)
        val changed = to.copy(text = Organize.add(to.text, listOf(block)), rank = System.currentTimeMillis() * 1000)
        if (rest.isBlank() && !from.pinned) apply(listOf(changed), listOf(id))
        else apply(listOf(changed, from.copy(text = rest)), emptyList())
    }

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
    fun applyRemote(id: String, text: String, color: String, section: String, created: Long, updated: Long,
                    topic: String, title: String, rank: Long, inbox: Boolean): Note {
        val old = get(id)
        val note = (old ?: Note(id = id)).copy(
            text = text, color = color, section = section, created = created, updated = updated,
            topic = topic, title = title, rank = rank, inbox = inbox,
        )
        put(if (old == null) _notes.value + note else _notes.value.map { if (it.id == id) note else it })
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

    private fun showTabs(first: String) { _tabs.value = if (first == "work") listOf("work", "personal") else listOf("personal", "work") }

    fun setFirstTab(first: String) {
        ui.put("first_tab", first).put("tab_unsent", true)
        showTabs(first); save()
        onEdited?.invoke()
    }

    fun tabSent(first: String) { if (tabToSend == first) { ui.put("tab_unsent", false); save() } }

    /** Chosen on another device. */
    fun tabFromSync(first: String) {
        if (tabToSend != null || first !in _tabs.value || first == _tabs.value[0]) return
        ui.put("first_tab", first); showTabs(first); save()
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
