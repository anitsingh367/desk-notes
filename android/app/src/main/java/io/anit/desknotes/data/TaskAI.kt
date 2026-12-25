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
    /** label -> example tasks (what the label is about). */
    val CATEGORIES: Map<String, List<String>> = linkedMapOf(
        "CAREER" to listOf("apply for jobs", "update my resume", "prepare for the interview", "reply to the recruiter",
            "improve my linkedin profile", "follow up on the job application", "salary negotiation"),
        "BUSINESS" to listOf("SEO for the boutique", "get more clients for the store", "update the shopify website",
            "check customer orders", "reply to customer reviews", "marketing plan for the shop", "new stock photos"),
        "CONTENT" to listOf("make instagram reels", "edit the youtube video", "post on instagram", "write the video script",
            "record a new video", "design the thumbnail", "plan next week's posts"),
        "STUDY" to listOf("read a book", "college admission", "apply for the course", "learn machine learning",
            "watch the lecture", "study for the exam", "ask about the next intake"),
        "MONEY" to listOf("pay the electricity bill", "insurance claim", "bank transfer", "file taxes",
            "refund is stuck", "pay the rent", "check the credit card statement"),
        "PEOPLE" to listOf("call mom", "email the client", "talk to the representative", "message my friend",
            "meet the consultant", "reply to his messages", "catch up with the team"),
        "HOME" to listOf("buy groceries", "clean the room", "fix the tap", "pick up the laundry",
            "cook dinner", "book train tickets", "get the bike serviced"),
    )

    /** Clear words, checked before the model (first match wins: topic before action). */
    private val KEYWORDS = linkedMapOf(
        "CONTENT" to listOf("reel", "reels", "video", "videos", "youtube", "instagram", "insta", "thumbnail", "script", "post"),
        "BUSINESS" to listOf("seo", "shopify", "boutique", "client", "clients", "customer", "customers", "store", "shop"),
        "CAREER" to listOf("job", "jobs", "resume", "cv", "interview", "recruiter", "linkedin", "naukri"),
        "STUDY" to listOf("read", "study", "learn", "course", "college", "exam", "lecture", "book"),
        "MONEY" to listOf("pay", "bill", "bills", "insurance", "bank", "refund", "tax", "taxes", "rent", "emi", "transfer"),
        "PEOPLE" to listOf("call", "email", "mail", "message", "text", "whatsapp", "talk", "meet", "meeting", "reply", "ring"),
        "HOME" to listOf("buy", "groceries", "grocery", "clean", "laundry", "cook", "repair"),
    )

    private const val MIN_SCORE = 0.35f   // below this, no label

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

    /** The label to show for a task: the known one, else a quick guess from
     *  clear words (the model may still be starting). */
    fun labelOf(text: String): String {
        val k = key(text)
        _labels.value[k]?.let { return it }
        if (::prefs.isInitialized) corrections()[k]?.let { return it }
        return byWords(text)
    }

    private fun byWords(text: String): String {
        val words = key(text).replace(Regex("[^a-z0-9 ]"), " ").split(" ").filter { it.isNotEmpty() }.toSet()
        return KEYWORDS.entries.firstOrNull { (_, keys) -> keys.any { it in words } }?.key ?: ""
    }

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("task_ai", Context.MODE_PRIVATE)
        val kept = JSONObject(prefs.getString("labels", "{}")!!)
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

    private suspend fun labelNew() {
        val tasks = NotesStore.notes.value.flatMap { n -> Markdown.lines(n.text).filter { isTask(it) } }
            .map { it.plain }.distinctBy { key(it) }
        val fixed = corrections()
        val all = again
        again = false
        val add = mutableMapOf<String, String>()
        val ask = mutableListOf<String>()
        for (t in tasks) {
            val k = key(t)
            if (if (all) k in fixed else k in _labels.value) continue
            val quick = fixed[k] ?: byWords(t).ifEmpty { null }
            if (quick != null) add[k] = quick else ask += t
        }
        publish(add, tasks)
        if (ask.isEmpty() || fails >= 3) return
        val examples = CATEGORIES.flatMap { (l, list) -> list.map { it to l } } +
            fixed.filterValues { it.isNotEmpty() }.map { it.key to it.value }
        val r = Ai.ask(app, AiService.LABEL, Bundle().apply {
            putStringArrayList("tasks", ArrayList(ask.map { it.take(300) }))
            putStringArrayList("example_texts", ArrayList(examples.map { it.first }))
            putStringArrayList("example_labels", ArrayList(examples.map { it.second }))
            putFloat("min", MIN_SCORE)
        })
        val got = r?.getStringArrayList("labels")
        if (got == null || got.size != ask.size) { fails++; return }
        fails = 0
        // a label picked by hand meanwhile stays
        publish(ask.indices.associate { key(ask[it]) to got[it] }.filterKeys { it !in corrections() }, tasks)
    }

    private fun publish(add: Map<String, String>, tasks: List<String>) {
        if (add.isEmpty()) return
        _labels.value = _labels.value + add
        val now = tasks.map { key(it) }.toSet()
        prefs.edit().putString("labels", JSONObject(_labels.value.filterKeys { it in now }).toString()).apply()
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
