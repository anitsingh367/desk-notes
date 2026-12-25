package io.anit.desknotes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sorts what you wrote into topic notes. You write into a new note and close
 * it; its points move to the notes they belong to (see Organize), a topic that
 * has no note yet gets one, and points nobody is sure about go to "Other".
 * The last sorting can be undone.
 */
object Organizer {
    data class State(
        val on: Boolean = true, val working: Boolean = false,
        /** "SORTED 5 POINTS", while it can still be undone. */
        val message: String = "",
    )

    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lock = Mutex()
    private var wait: Job? = null
    private val openNotes = mutableMapOf<String, Int>()      // being looked at right now

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    val on get() = _state.value.on

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("organizer", Context.MODE_PRIVATE)
        _state.value = State(on = prefs.getBoolean("on", true), message = if (undoable() != null) prefs.getString("message", "")!! else "")
        nudge(4_000)
        // the undo is only offered while those notes are as the sorting left them
        scope.launch { NotesStore.notes.collect { if (_state.value.message.isNotEmpty() && !_state.value.working && undoable() == null) forget() } }
    }

    fun setOn(on: Boolean) {
        prefs.edit().putBoolean("on", on).apply()
        _state.value = _state.value.copy(on = on)
        if (on) nudge()
    }

    fun opened(id: String) { openNotes[id] = (openNotes[id] ?: 0) + 1 }

    /** You left a note. */
    fun closed(id: String, changed: Boolean) {
        val n = (openNotes[id] ?: 1) - 1
        if (n <= 0) openNotes.remove(id) else openNotes[id] = n
        if (changed && NotesStore.get(id) != null) NotesStore.toTop(id)
        nudge(300)
    }

    /** Looks for new notes that are closed, and sorts them. */
    fun nudge(after: Long = 1_000) {
        if (!::prefs.isInitialized || !on) return
        if (waiting().isEmpty()) return
        wait?.cancel()
        wait = scope.launch { delay(after); scope.launch { sort(waiting()) } }
    }

    private fun waiting() = NotesStore.notes.value
        .filter { it.inbox && !it.pinned && it.id !in openNotes && it.text.isNotBlank() }.map { it.id }

    /** Notes from before that mix several things. */
    fun old(): List<String> = NotesStore.notes.value
        .filter { it.topic.isEmpty() && !it.inbox && !it.pinned && it.id !in openNotes && !Organize.points(it).isNullOrEmpty() }.map { it.id }

    fun sortOld() { scope.launch { sort(old()) } }

    private suspend fun sort(ids: List<String>) = lock.withLock {
        if (ids.isEmpty()) return@withLock
        _state.value = _state.value.copy(working = true)
        try {
            Sync.now()      // start from the newest version of every note
            repeat(3) {
                val now = ids.filter { id -> NotesStore.get(id) != null && id !in openNotes }
                val points = now.flatMap { Organize.points(NotesStore.get(it)!!).orEmpty() }.map { Organize.plain(it) }
                TaskAI.know(points)
                // from here on nothing waits, so no typing can get in between
                val notes = NotesStore.notes.value
                val still = now.filter { id -> id !in openNotes && notes.any { it.id == id } }
                val again = still.flatMap { Organize.points(notes.first { n -> n.id == it }).orEmpty() }.map { Organize.plain(it) }
                if (!TaskAI.knows(again)) return@repeat        // changed meanwhile: look again
                if (still.isEmpty()) return@withLock
                val plan = Organize.plan(notes, still, System.currentTimeMillis(), TaskAI::topicOf)
                val touched = plan.notes.filter { it.id in plan.before }
                val gone = plan.before.keys.filter { id -> plan.notes.none { it.id == id } }
                if (touched.isEmpty() && gone.isEmpty()) return@withLock
                if (plan.points > 0) remember(plan, touched)
                NotesStore.apply(touched, gone)
                Writer.nudge()
                return@withLock
            }
        } finally {
            _state.value = _state.value.copy(working = false)
        }
    }

    // ----------------------------------------------------------------- undo --
    private fun remember(plan: Organize.Plan, touched: List<Note>) {
        val o = JSONObject()
        o.put("before", JSONArray().apply { plan.before.values.filterNotNull().forEach { put(it.toJson()) } })
        o.put("new", JSONArray(plan.before.filterValues { it == null }.keys.toList()))
        o.put("after", JSONObject().apply { touched.forEach { put(it.id, it.text) } })
        val names = plan.moved.entries.sortedByDescending { it.value }.mapNotNull { (id, n) ->
            plan.notes.firstOrNull { it.id == id }?.let { "${it.header} $n" } }
        val message = "SORTED ${plan.points} ${if (plan.points == 1) "POINT" else "POINTS"} · " +
            names.take(3).joinToString(" · ") + if (names.size > 3) " · +${names.size - 3}" else ""
        prefs.edit().putString("undo", o.toString()).putString("message", message).apply()
        _state.value = _state.value.copy(message = message)
    }

    private fun undoable(): JSONObject? {
        val o = runCatching { JSONObject(prefs.getString("undo", null) ?: return null) }.getOrNull() ?: return null
        val after = o.getJSONObject("after")
        return o.takeIf { after.keys().asSequence().all { NotesStore.get(it)?.text == after.getString(it) } }
    }

    private fun forget() {
        prefs.edit().remove("undo").remove("message").apply()
        _state.value = _state.value.copy(message = "")
    }

    /** Puts every note back as it was before the last sorting. */
    fun undo() {
        val o = undoable()
        if (o != null) {
            val arr = o.getJSONArray("before")
            val back = (0 until arr.length()).map { Note.fromJson(arr.getJSONObject(it)).copy(inbox = false) }
            val new = o.getJSONArray("new").let { a -> (0 until a.length()).map { a.getString(it) } }
            back.forEach { Sync.undelete(it.id) }
            NotesStore.apply(back, new)
        }
        forget()
    }
}
