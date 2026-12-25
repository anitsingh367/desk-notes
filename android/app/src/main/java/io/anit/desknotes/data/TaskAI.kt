package io.anit.desknotes.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import io.anit.desknotes.ai.Ai
import io.anit.desknotes.ai.AiService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Puts a small label (CALL, BUY, PAY...) on each task, on the phone itself.
 *
 * How: a tiny "meaning" model (Universal Sentence Encoder, ~6 MB, inside the
 * app) turns a task into a list of numbers. The label whose example tasks are
 * closest in meaning wins. A few obvious words are checked first. When you
 * change a label by hand, that task becomes a new example, so it learns.
 * Nothing is sent anywhere. Known labels are kept, and the model runs in its
 * own short-lived process (AiService), so it only uses memory for a moment.
 */
object TaskAI {
    /** The labels there are: the topics of the guide (see Topics). */
    val CATEGORIES: List<String> get() = Topics.names

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private lateinit var prefs: SharedPreferences
    private lateinit var app: Context
    private val work = Mutex()
    private var wait: Job? = null
    private var fails = 0
    /** You changed a label: look at every task again (old labels stay till then). */
    @Volatile private var again = false

    private val _labels = MutableStateFlow<Map<String, String>>(emptyMap())
    /** task text (normalised) -> label ("" = none) */
    val labels: StateFlow<Map<String, String>> = _labels

    /** Tick boxes, and top-level list points, count as tasks. */
    fun isTask(l: Markdown.Line) = l.plain.isNotBlank() && l.heading == 0 &&
        (l.kind == Markdown.Kind.CHECK || (l.kind == Markdown.Kind.BULLET && l.level == 0))

    fun key(text: String) = text.trim().lowercase().replace(Regex("\\s+"), " ")

    /** The label to show for a task: the known one, else what clear words say
     *  (the model may still be starting). */
    fun labelOf(text: String): String {
        val k = key(text)
        _labels.value[k]?.let { return it }
        if (::prefs.isInitialized) corrections()[k]?.let { return it }
        return Topics.pick(Topics.score(text), Topics.CLEAR)
    }

    /** Where a point belongs when sorting; "" = not sure. */
    fun topicOf(text: String): String = _labels.value[key(text)] ?: Topics.pick(Topics.score(text))

    fun knows(texts: List<String>) = texts.all { key(it) in _labels.value }

    /** Works out these points now and waits for it. */
    suspend fun know(texts: List<String>) = kotlinx.coroutines.withContext(scope.coroutineContext) { work.withLock { labelNew(texts) } }

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("task_ai", Context.MODE_PRIVATE)
        Topics.load(app.assets.open("topics.txt").bufferedReader().use { it.readText() })
        // another guide than last time: work the labels out again
        val guide = Topics.examples.hashCode()
        val kept = JSONObject(if (prefs.getInt("guide", 0) == guide) prefs.getString("labels", "{}")!! else "{}")
        prefs.edit().putInt("guide", guide).apply()
        _labels.value = kept.keys().asSequence().associateWith { kept.getString(it) }
            .filterValues { it.isEmpty() || it in CATEGORIES } + corrections()
        request(NotesStore.notes.value)
    }

    /** Labels any tasks in these notes that don't have one yet, once typing pauses. */
    fun request(@Suppress("UNUSED_PARAMETER") notes: List<Note>) {
        if (!::prefs.isInitialized) return
        wait?.cancel()
        wait = scope.launch {
            delay(1_500)
            scope.launch { work.withLock { labelNew() } }   // a later request doesn't stop this one
        }
    }

    private suspend fun labelNew(more: List<String> = emptyList()) {
        val fixed = corrections()
        val known = _labels.value
        val add = mutableMapOf<String, String>()
        val settled = mutableSetOf<String>()       // nothing to work out for these
        val tasks = mutableListOf<String>()
        for (n in NotesStore.notes.value) for (l in Markdown.lines(n.text)) if (isTask(l)) {
            val k = key(l.plain)
            tasks += l.plain
            // in a topic note every point has that topic
            val sure = fixed[k] ?: n.topic.ifEmpty { null } ?: continue
            settled += k
            if (known[k] != sure) add[k] = sure
        }
        val all = again
        again = false
        val learned = Topics.learned(fixed)
        val ask = mutableListOf<Pair<String, DoubleArray>>()
        for (t in (tasks + more).distinctBy { key(it) }) {
            val k = key(t)
            if (k in settled || (!all && k in known)) continue
            fixed[k]?.let { add[k] = it }
            if (k in fixed) continue
            val score = Topics.score(t, learned)
            val clear = Topics.pick(score, Topics.CLEAR)
            if (clear.isNotEmpty()) add[k] = clear else ask += t to score
        }
        publish(add, tasks + more)
        if (ask.isEmpty()) return
        // by meaning: compared with the guide's examples and with your own picks
        val examples = Topics.examples.flatMap { (l, list) -> list.map { it to l } } +
            fixed.filterValues { it.isNotEmpty() }.map { it.key to it.value }
        val r = if (fails >= 3) null else Ai.ask(app, AiService.LABEL, Bundle().apply {
            putStringArrayList("tasks", ArrayList(ask.map { it.first.take(300) }))
            putStringArrayList("example_texts", ArrayList(examples.map { it.first }))
            putStringArrayList("example_labels", ArrayList(examples.map { it.second }))
            putStringArrayList("names", ArrayList(Topics.names))
        })
        val n = Topics.names.size
        val close = r?.getFloatArray("close")?.takeIf { it.size == ask.size * n }
        if (close == null) fails++ else fails = 0
        // without the AI (it failed) the words decide alone
        publish(ask.withIndex().associate { (i, a) ->
            key(a.first) to Topics.pick(if (close == null) a.second else Topics.withMeaning(a.second, close.copyOfRange(i * n, (i + 1) * n)))
        }.filterKeys { it !in corrections() }, tasks + more)
    }

    private fun publish(add: Map<String, String>, tasks: List<String>) {
        if (add.isEmpty()) return
        _labels.value = _labels.value + add
        val now = tasks.map { key(it) }.toSet()
        _labels.value = _labels.value.filterKeys { it in now || it in corrections() }
        prefs.edit().putString("labels", JSONObject(_labels.value).toString()).apply()
        Sync.kick()   // the computer shows the same labels
    }

    // ------------------------------------------------ shared with the computer --
    class Shared(val key: String, val label: String, val fixed: Boolean)

    /** Labels the computer hasn't been sent yet. */
    fun pendingPush(): List<Shared> {
        if (!::prefs.isInitialized) return emptyList()
        val pushed = JSONObject(prefs.getString("pushed", "{}")!!)
        val fixed = corrections()
        return _labels.value.map { (k, v) -> Shared(k, v, k in fixed) }
            .filter { pushed.optString(it.key, "\u0000") != "${it.label}|${it.fixed}" }
    }

    fun markPushed(items: List<Shared>) {
        val pushed = JSONObject(prefs.getString("pushed", "{}")!!)
        items.forEach { pushed.put(it.key, "${it.label}|${it.fixed}") }
        prefs.edit().putString("pushed", pushed.toString()).apply()
    }

    /** New account: send everything again. */
    fun resetPushed() {
        if (::prefs.isInitialized) prefs.edit().remove("pushed").apply()
    }

    /** Labels picked by hand on the computer: take them as your own picks. */
    fun applyRemote(rows: List<Shared>) {
        if (rows.isEmpty() || !::prefs.isInitialized) return
        val c = JSONObject(prefs.getString("corrections", "{}")!!)
        val pushed = JSONObject(prefs.getString("pushed", "{}")!!)
        var changed = false
        for (r in rows) {
            if (!r.fixed) continue
            if (c.optString(r.key, "\u0000") != r.label) { c.put(r.key, r.label); changed = true }
            pushed.put(r.key, "${r.label}|true")
        }
        prefs.edit().putString("corrections", c.toString()).putString("pushed", pushed.toString()).apply()
        if (!changed) return
        scope.launch {
            val fixed = corrections()
            _labels.value = _labels.value + fixed
            again = true
            request(NotesStore.notes.value)
        }
    }

    /** You picked a label by hand: remember it and learn from it. */
    fun correct(text: String, label: String) {
        val k = key(text)
        val c = JSONObject(prefs.getString("corrections", "{}")!!).put(k, label)
        prefs.edit().putString("corrections", c.toString()).apply()
        _labels.value = _labels.value + (k to label)
        Sync.kick()   // tell the computer
        scope.launch {
            // other tasks may now fit better: label them all again
            again = true
            request(NotesStore.notes.value)
        }
    }

    private fun corrections(): Map<String, String> {
        val o = JSONObject(prefs.getString("corrections", "{}")!!)
        return o.keys().asSequence().associateWith { o.getString(it) }
            .filterValues { it.isEmpty() || it in CATEGORIES }   // labels from an older version are dropped
    }
}
