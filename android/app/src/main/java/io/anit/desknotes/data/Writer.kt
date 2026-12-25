package io.anit.desknotes.data

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import io.anit.desknotes.ai.Ai
import io.anit.desknotes.ai.AiService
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
import java.io.File
import java.security.MessageDigest

/**
 * The optional AI writer: note titles and a short brief of what is done.
 *
 * It works only after you change a note or open the app or the drawer, and
 * only for text it hasn't written yet. Answers are kept, so the model is
 * loaded for a few seconds and then gone (see AiService). Everything happens
 * on the phone; the one thing fetched is the model file itself.
 */
object Writer {
    // LFM2.5-350M by Liquid AI, a fixed version of the file, checked after download.
    private const val URL = "https://huggingface.co/litert-community/LFM2.5-350M/resolve/" +
        "3eddf61cdbeec9a2a22776039e52e86f7c637b61/LFM2.5-350M_int8_ekv2048.litertlm"
    private const val SHA256 = "7f32184dba549025e054e51eaa64661bc1b60dadc555515557ef495f90304e7d"
    private const val SIZE = 383_647_744L
    const val SIZE_MB = 384

    enum class Step { NONE, DOWNLOADING, CHECKING, READY }
    data class State(
        val step: Step = Step.NONE, val percent: Int = 0, val on: Boolean = true, val writing: Boolean = false,
        val lastMs: Long = 0, val lastMb: Int = 0, val problem: String = "",
    )

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var wait: Job? = null
    private var watch: Job? = null
    private var fails = 0

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val _version = MutableStateFlow(0)
    /** Goes up when something new is written, so screens redraw. */
    val version: StateFlow<Int> = _version

    private class Title(val points: Set<String>, val text: String)
    @Volatile private var titles: Map<String, Title> = emptyMap()
    @Volatile private var done: Map<String, Wording.Done> = emptyMap()

    // Not in backups: it is big and can be downloaded again.
    private val model get() = File(app.noBackupFilesDir, "writer.litertlm")
    private val part get() = File(app.getExternalFilesDir(null), "writer.part")
    private val store get() = File(app.filesDir, "ai_text.json")
    private val usable get() = _state.value.let { it.step == Step.READY && it.on }

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("writer", Context.MODE_PRIVATE)
        load()
        _state.value = State(
            step = if (model.length() == SIZE) Step.READY else Step.NONE,
            on = prefs.getBoolean("on", true),
            lastMs = prefs.getLong("ms", 0), lastMb = prefs.getInt("mb", 0),
        )
        if (_state.value.step == Step.NONE && prefs.getLong("download", -1) >= 0) watchDownload()
    }

    // ----------------------------------------------------------- for screens --
    /** The written title, if there is one that still fits the note. */
    fun titleFor(note: Note): String? {
        if (!::app.isInitialized || !usable) return null
        val t = titles[note.id] ?: return null
        if (t.text.isEmpty()) return null
        val points = Wording.titleTasks(note.text) ?: return null
        return t.text.takeIf { Wording.fits(t.points, points) }
    }

    fun briefFor(text: String): String? =
        if (!::app.isInitialized || !usable) null else Wording.brief(text) { done[it] }

    fun setOn(on: Boolean) {
        prefs.edit().putBoolean("on", on).apply()
        _state.value = _state.value.copy(on = on, problem = "")
        fails = 0
        redraw()
        if (on) nudge(500)
    }

    // --------------------------------------------------------------- writing --
    /** Something changed or was opened: write what's missing once it's quiet. */
    fun nudge(after: Long = 6_000) {
        if (!::app.isInitialized || !usable) return
        wait?.cancel()
        wait = scope.launch {
            delay(after)
            scope.launch { lock.withLock { write() } }   // a later nudge doesn't stop work under way
        }
    }

    private class Work(val note: String, val title: Boolean, val items: List<String>)

    private fun missing(): List<Work> = NotesStore.notes.value.sortedByDescending { it.updated }.flatMap { n ->
        val out = mutableListOf<Work>()
        Wording.titleTasks(n.text)?.let { t ->
            val old = titles[n.id]
            if (old == null || Wording.stale(old.points, t)) out += Work(n.id, true, t)
        }
        Wording.doneGroups(n.text).filter { Wording.groupKey(it) !in done }.forEach { out += Work(n.id, false, it) }
        out
    }

    private suspend fun write() {
        if (!usable || fails >= 2) return
        val work = missing().take(30)
        if (work.isEmpty()) return
        // not when the phone is saving battery or short of memory
        if (app.getSystemService(PowerManager::class.java).isPowerSaveMode) return
        val mem = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        if (mem.lowMemory || mem.availMem < 900L * 1024 * 1024) return

        _state.value = _state.value.copy(writing = true, problem = "")
        val jobs = JSONArray()
        work.forEach { jobs.put(JSONObject().put("kind", if (it.title) "title" else "done").put("items", JSONArray(it.items))) }
        var got = 0
        val end = Ai.ask(app, AiService.WRITE, Bundle().apply {
            putString("jobs", jobs.toString()); putString("model", model.path)
        }) { r ->
            val w = work[r.getInt("job")]
            val text = r.getString("text").orEmpty()
            if (w.title) titles = titles + (w.note to Title(w.items.map { it.lowercase() }.toSet(), text))
            else done = done + (Wording.groupKey(w.items) to Wording.Done(text, r.getStringArrayList("also").orEmpty()))
            got++
            _version.value++
        }
        if (end == null) {
            fails++
            Log.w("Writer", "stopped after $got of ${work.size}")
            // skip the one it stopped on, so it isn't tried for ever
            work.getOrNull(got)?.let { w ->
                if (w.title) titles = titles + (w.note to Title(w.items.map { it.lowercase() }.toSet(), ""))
                else done = done + (Wording.groupKey(w.items) to Wording.Done("", w.items))
            }
        } else {
            fails = 0
            prefs.edit().putLong("ms", end.getLong("ms")).putInt("mb", end.getInt("mb")).apply()
        }
        save()
        _state.value = _state.value.copy(
            writing = false,
            lastMs = end?.getLong("ms") ?: _state.value.lastMs, lastMb = end?.getInt("mb") ?: _state.value.lastMb,
            problem = if (fails >= 2) "It stopped twice, so it's resting until you turn it off and on." else "",
        )
        redraw()
        if (missing().isNotEmpty() && fails < 2) nudge()
    }

    private fun redraw() {
        _version.value++
        NotesStore.onChanged?.invoke(app)   // widgets show titles too
    }

    // ------------------------------------------------------- kept on the phone --
    private fun load() = runCatching {
        if (!store.exists()) return@runCatching
        val o = JSONObject(store.readText())
        fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        o.getJSONObject("titles").let { t ->
            titles = t.keys().asSequence().associateWith { k -> t.getJSONObject(k).let { Title(strings(it.getJSONArray("points")).toSet(), it.getString("text")) } }
        }
        o.getJSONObject("done").let { d ->
            done = d.keys().asSequence().associateWith { k -> d.getJSONObject(k).let { Wording.Done(it.getString("text"), strings(it.getJSONArray("also"))) } }
        }
    }

    /** Keeps only what belongs to notes that still exist. */
    private fun save() = runCatching {
        val notes = NotesStore.notes.value
        val ids = notes.map { it.id }.toSet()
        val keys = notes.flatMap { n -> Wording.doneGroups(n.text).map { Wording.groupKey(it) } }.toSet()
        titles = titles.filterKeys { it in ids }
        done = done.filterKeys { it in keys }
        val t = JSONObject(); val d = JSONObject()
        titles.forEach { (k, v) -> t.put(k, JSONObject().put("points", JSONArray(v.points.toList())).put("text", v.text)) }
        done.forEach { (k, v) -> d.put(k, JSONObject().put("text", v.text).put("also", JSONArray(v.also))) }
        store.writeText(JSONObject().put("titles", t).put("done", d).toString())
    }

    // -------------------------------------------------------- the model file --
    private val downloads get() = app.getSystemService(DownloadManager::class.java)

    fun download() {
        if (_state.value.step != Step.NONE) return
        if (app.filesDir.usableSpace < SIZE * 5 / 2) {
            _state.value = _state.value.copy(problem = "Free up about 1 GB on the phone first.")
            return
        }
        part.delete()
        val id = downloads.enqueue(
            DownloadManager.Request(Uri.parse(URL))
                .setTitle("Desk Notes AI writer")
                .setDestinationInExternalFilesDir(app, null, part.name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        )
        prefs.edit().putLong("download", id).apply()
        watchDownload()
    }

    /** The phone's own downloader does the work, even with the app closed. */
    private fun watchDownload() {
        val id = prefs.getLong("download", -1)
        _state.value = _state.value.copy(step = Step.DOWNLOADING, problem = "")
        watch?.cancel()
        watch = scope.launch(Dispatchers.IO) {
            while (true) {
                var status = DownloadManager.STATUS_FAILED
                downloads.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                    if (c.moveToFirst()) {
                        status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val n = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        _state.value = _state.value.copy(percent = (n * 100 / SIZE).toInt().coerceIn(0, 100))
                    }
                }
                if (status == DownloadManager.STATUS_FAILED) { drop("The download didn't finish. Try again."); return@launch }
                if (status == DownloadManager.STATUS_SUCCESSFUL) break
                delay(1_000)
            }
            _state.value = _state.value.copy(step = Step.CHECKING)
            val ok = runCatching { takeIn() }.getOrDefault(false)
            if (!ok) { drop("The file didn't arrive intact. Try again."); return@launch }
            downloads.remove(id); part.delete()
            prefs.edit().remove("download").apply()
            _state.value = _state.value.copy(step = Step.READY)
            nudge(500)
        }
    }

    /** Copies the file into the app and makes sure it is exactly the right one. */
    private fun takeIn(): Boolean {
        val tmp = File(app.noBackupFilesDir, "writer.tmp")
        val sum = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { i -> tmp.outputStream().use { o ->
            val buf = ByteArray(1 shl 20)
            while (true) { val n = i.read(buf); if (n < 0) break; sum.update(buf, 0, n); o.write(buf, 0, n) }
        } }
        val good = sum.digest().joinToString("") { "%02x".format(it) } == SHA256 && tmp.renameTo(model)
        if (!good) tmp.delete()
        return good
    }

    private fun drop(why: String) {
        prefs.getLong("download", -1).let { if (it >= 0) downloads.remove(it) }
        prefs.edit().remove("download").apply()
        part.delete()
        _state.value = _state.value.copy(step = Step.NONE, percent = 0, problem = why)
    }

    fun cancelDownload() { watch?.cancel(); drop("") }

    /** Removes the model and everything it wrote. */
    fun remove() {
        wait?.cancel()
        scope.launch {
            lock.withLock {
                model.delete(); store.delete(); File(app.cacheDir, "ai").deleteRecursively()
                titles = emptyMap(); done = emptyMap()
                prefs.edit().remove("ms").remove("mb").apply()
                _state.value = State(on = _state.value.on)
                redraw()
            }
        }
    }
}
