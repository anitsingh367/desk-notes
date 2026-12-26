package io.anit.desknotes.data

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The topics a point can belong to, and what the words in a point say about
 * it. The guide is assets/topics.txt, shared with the laptop (topics.py has
 * the same rules; keep the two alike).
 */
object Topics {
    const val OTHER = "OTHER"
    /** How far ahead the best topic must be before it counts. */
    const val SURE = 0.6
    /** Far enough ahead on words alone: no need to start the AI. */
    const val CLEAR = 2.0
    private const val MEANING = 0.8

    /** topic -> example points, for comparing by meaning. */
    var examples: Map<String, List<String>> = emptyMap(); private set
    val names: List<String> get() = examples.keys.toList()
    private var words: Map<String, Map<String, Double>> = emptyMap()
    private var phrases: Map<String, Map<String, Double>> = emptyMap()
    private var also: Map<String, String> = emptyMap()

    private val STOP = ("a an the to of on in for and my new get with from about all is it at i we do how what why who our your " +
        "his her their this that these as or be old some up out off one two three more so few me you by he she they not no can").split(" ").toSet()
    private val GENERIC = ("list lists note notes todo plan plans thing things idea ideas stuff work personal important today " +
        "tomorrow weekly daily week month misc other others task tasks point points next setup general").split(" ").toSet()

    fun load(text: String) {
        val ex = linkedMapOf<String, List<String>>()
        val w = hashMapOf<String, MutableMap<String, Double>>()
        val p = hashMapOf<String, MutableMap<String, Double>>()
        val a = hashMapOf<String, String>()
        var cur = ""
        for (raw in text.lines()) {
            val l = raw.trim()
            if (l.isEmpty() || l.startsWith("#")) continue
            if (l.startsWith("[")) {
                cur = l.trim('[', ']'); ex[cur] = emptyList(); a[key(cur)] = cur
                continue
            }
            val kind = l.substringBefore(':'); val rest = l.substringAfter(':').trim()
            when (kind) {
                // a word in both lines keeps the stronger mark
                "words", "strong" -> for (t in tokens(rest)) w.getOrPut(stem(t)) { linkedMapOf() }
                    .merge(cur, if (kind == "strong") 2.2 else 1.0) { x, y -> max(x, y) }
                "phrases" -> rest.split(",").forEach { p.getOrPut(tokens(it).joinToString(" ") { t -> stem(t) }) { linkedMapOf() }[cur] = 2.6 }
                "like" -> ex[cur] = rest.split(";").map { it.trim() }
                "also" -> rest.split(",").forEach { a[key(it)] = cur }
            }
        }
        examples = ex; words = w; phrases = p; also = a
    }

    fun key(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")

    /** "WATCH LIST" -> "Watch list" */
    fun title(topic: String) = topic.lowercase().replaceFirstChar { it.uppercase() }

    /** The topic a header stands for by name ("Groceries" -> SHOPPING), or "". */
    fun named(header: String): String = also[key(header).trimEnd(':', '.', ' ')] ?: ""

    private val TOKEN = Regex("[a-z0-9]+")
    fun tokens(s: String) = TOKEN.findAll(s.lowercase().replace("'", "")).map { it.value }.toList()

    fun stem(w: String): String {
        for ((end, to) in listOf("ies" to "y", "sses" to "ss", "ing" to "", "es" to "e", "ed" to "", "s" to ""))
            if (w.endsWith(end) && w.length - end.length >= 3 && !w.endsWith("ss")) return w.dropLast(end.length) + to
        return w
    }

    /** One wrong, missing or extra letter, or two swapped ("insuarance"). */
    private fun near(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < min(a.length, b.length) && a[i] == b[i]) i++
        val x = a.substring(i); val y = b.substring(i)
        if (x.length == y.length) return x.drop(1) == y.drop(1) ||
            (x.length >= 2 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2))
        return if (x.length > y.length) x.drop(1) == y else x == y.drop(1)
    }

    private fun lookup(w: String): Map<String, Double>? {
        words[w]?.let { return it }
        if (w.length < 6 || w.any { it.isDigit() }) return null
        // a typing mistake: only when it points one way
        val hits = words.filterKeys { it.length >= 6 && it[0] == w[0] && near(w, it) }.values.distinct()
        return hits.singleOrNull()
    }

    /** Words the guide doesn't know, from points you labelled by hand. */
    fun learned(corrections: Map<String, String>): Map<String, String> {
        val out = hashMapOf<String, String>()
        for ((task, label) in corrections) {
            if (label.isEmpty()) continue
            val t = tokens(task)
            if (t.size <= 6) for (x in t) {
                val s = stem(x)
                if (x !in STOP && s.length >= 3 && !s.all { it.isDigit() } && words[s] == null) {
                    out[s] = if (out[s] != null && out[s] != label) "" else label   // said two ways: no help
                }
            }
        }
        return out.filterValues { it.isNotEmpty() }
    }

    /** How much the words of a point speak for each topic. */
    fun score(text: String, learned: Map<String, String> = emptyMap()): DoubleArray {
        val list = names
        val at = list.withIndex().associate { it.value to it.index }
        val out = DoubleArray(list.size)
        val ws = tokens(text).map { it to stem(it) }
        for ((w, s) in ws) {
            if (w in STOP || s in STOP) continue
            learned[s]?.let { t -> at[t]?.let { out[it] += 1.5 } }
            val hit = lookup(s) ?: continue
            for ((t, v) in hit) out[at[t]!!] += v / (1 + 0.35 * (hit.size - 1))
        }
        for (n in 2..4) for (i in 0..ws.size - n) {
            phrases[ws.subList(i, i + n).joinToString(" ") { it.second }]?.forEach { (t, v) -> out[at[t]!!] += v }
        }
        return out
    }

    /** Adds how close the point is in meaning to each topic's examples. */
    fun withMeaning(score: DoubleArray, close: FloatArray): DoubleArray {
        val mean = close.average()
        val sd = sqrt(close.sumOf { (it - mean) * (it - mean) } / close.size)
        if (sd == 0.0) return score
        return DoubleArray(score.size) { score[it] + MEANING * (close[it] - mean) / sd }
    }

    /** The best topic, or "" when it isn't [ahead] of the next one. */
    fun pick(score: DoubleArray, ahead: Double = SURE): String {
        if (score.isEmpty()) return ""
        val order = score.indices.sortedByDescending { score[it] }
        val gap = score[order[0]] - (order.getOrNull(1)?.let { score[it] } ?: 0.0)
        return if (score[order[0]] > 0 && gap >= ahead) names[order[0]] else ""
    }

    /** The topic that at least half of [total] is about, ahead of every other
     *  one, or "". */
    fun main(counts: Map<String, Int>, total: Int): String {
        val by = counts.entries.sortedByDescending { it.value }
        val best = by.firstOrNull() ?: return ""
        return if (best.value * 2 >= total && best.value > (by.getOrNull(1)?.value ?: 0)) best.key else ""
    }

    /** What a point is about, with its sub-points as a hint: they count half,
     *  and never more than a clear word in the point itself. */
    fun scoreAll(text: String, subs: String, learned: Map<String, String> = emptyMap()): DoubleArray {
        val own = score(text, learned)
        if (subs.isBlank()) return own
        val more = score(subs, learned)
        val scale = min(0.5, CLEAR / max(more.maxOrNull() ?: 0.0, 0.01))
        return DoubleArray(own.size) { own[it] + more[it] * scale }
    }

    /** The words that make a header of your own special ("Goa trip" -> goa). */
    fun headerWords(header: String): Set<String> = tokens(header).filter { it !in STOP && it !in GENERIC && it.length >= 3 }.map { stem(it) }.toSet()
}
