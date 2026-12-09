package io.anit.desknotes.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.mediapipe.tasks.components.containers.Embedding
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Puts a small label (CALL, BUY, PAY...) on each task, on the phone itself.
 *
 * How: a tiny "meaning" model (Universal Sentence Encoder, ~6 MB, inside the
 * app) turns a task into a list of numbers. The label whose example tasks are
 * closest in meaning wins. A few obvious words are checked first. When you
 * change a label by hand, that task becomes a new example, so it learns.
 * Nothing is sent anywhere.
 */
object TaskAI {
    /** label -> example tasks */
    val CATEGORIES: Map<String, List<String>> = linkedMapOf(
        "CALL" to listOf("call mom", "phone the bank", "ring the plumber", "call back about the order",
            "give him a call", "video call with the team"),
        "MESSAGE" to listOf("reply to the email", "text her the address", "send the invoice by mail",
            "message the group", "whatsapp the photos", "write to the landlord"),
        "BUY" to listOf("buy milk", "get groceries", "order hangers online", "pick up bread",
            "shopping list", "purchase a new charger"),
        "PAY" to listOf("pay the rent", "pay electricity bill", "transfer money", "renew the subscription",
            "file taxes", "pay the invoice"),
        "MEET" to listOf("meeting with the manager", "lunch with friends", "doctor appointment",
            "interview at 3 pm", "visit the shop", "catch up with the team"),
        "FIX" to listOf("fix the bug", "close the ticket", "repair the tap", "debug the login",
            "update the website", "deploy the app"),
        "READ" to listOf("read the article", "watch the course video", "study for the exam",
            "learn about AI", "review the document", "go through the notes"),
    )

    /** Obvious first words, checked before the model. */
    private val KEYWORDS = mapOf(
        "CALL" to listOf("call", "ring", "phone"),
        "MESSAGE" to listOf("email", "mail", "reply", "text", "message", "whatsapp", "dm", "send"),
        "BUY" to listOf("buy", "order", "get", "pick up", "purchase", "shop"),
        "PAY" to listOf("pay", "transfer", "renew", "recharge"),
        "MEET" to listOf("meet", "meeting", "visit", "lunch", "dinner", "appointment", "interview"),
        "FIX" to listOf("fix", "debug", "repair", "close the ticket", "deploy"),
        "READ" to listOf("read", "watch", "study", "learn", "review"),
    )

    private const val MIN_SCORE = 0.30f   // below this, no label

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private lateinit var prefs: SharedPreferences
    private var embedder: TextEmbedder? = null
    private var broken = false
    private val examples = mutableListOf<Pair<String, Embedding>>()

    private val _labels = MutableStateFlow<Map<String, String>>(emptyMap())
    /** task text (normalised) -> label ("" = none) */
    val labels: StateFlow<Map<String, String>> = _labels

    /** Tick boxes, and top-level list points, count as tasks. */
    fun isTask(l: Markdown.Line) = l.plain.isNotBlank() && l.heading == 0 &&
        (l.kind == Markdown.Kind.CHECK || (l.kind == Markdown.Kind.BULLET && l.level == 0))

    fun key(text: String) = text.trim().lowercase().replace(Regex("\\s+"), " ")

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("task_ai", Context.MODE_PRIVATE)
        val app = context.applicationContext
        scope.launch {
            try {
                embedder = TextEmbedder.createFromOptions(
                    app,
                    TextEmbedder.TextEmbedderOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath("sentence_encoder.tflite").build())
                        .build()
                )
                for ((label, list) in CATEGORIES) list.forEach { examples.add(label to embed(it)) }
                corrections().forEach { (t, label) -> if (label.isNotEmpty()) examples.add(label to embed(t)) }
            } catch (e: Throwable) {
                Log.w("TaskAI", "model not available, using keywords only", e)
                broken = true
            }
            // label what's already there
            _labels.value = emptyMap()
            request(NotesStore.notes.value)
        }
    }

    /** Labels any tasks in these notes that don't have one yet. */
    fun request(notes: List<Note>) {
        if (!::prefs.isInitialized) return
        val tasks = notes.flatMap { n -> Markdown.lines(n.text).filter { isTask(it) } }
            .map { it.plain }
        scope.launch {
            val known = _labels.value
            val fixed = corrections()
            val add = mutableMapOf<String, String>()
            for (t in tasks) {
                val k = key(t)
                if (k in known || k in add) continue
                add[k] = fixed[k] ?: classify(t)
            }
            if (add.isNotEmpty()) _labels.value = known + add
        }
    }

    /** You picked a label by hand: remember it and learn from it. */
    fun correct(text: String, label: String) {
        val k = key(text)
        val c = JSONObject(prefs.getString("corrections", "{}")!!).put(k, label)
        prefs.edit().putString("corrections", c.toString()).apply()
        _labels.value = _labels.value + (k to label)
        scope.launch {
            if (label.isNotEmpty() && embedder != null && !broken) examples.add(label to embed(text))
            // other tasks may now fit better: label them all again
            val fixed = corrections()
            _labels.value = _labels.value.filterKeys { it in fixed }
            request(NotesStore.notes.value)
        }
    }

    private fun corrections(): Map<String, String> {
        val o = JSONObject(prefs.getString("corrections", "{}")!!)
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    private fun embed(text: String): Embedding =
        embedder!!.embed(text).embeddingResult().embeddings().first()

    private fun classify(text: String): String {
        val words = " " + key(text).replace(Regex("[^a-z0-9 ]"), " ") + " "
        for ((label, keys) in KEYWORDS) {
            if (keys.any { words.startsWith(" $it ") }) return label
        }
        if (embedder == null || broken) return ""
        return try {
            val v = embed(text)
            var best = ""; var bestScore = MIN_SCORE
            for ((label, ex) in examples) {
                val s = TextEmbedder.cosineSimilarity(v, ex).toFloat()
                if (s > bestScore) { best = label; bestScore = s }
            }
            best
        } catch (t: Throwable) { "" }
    }
}
