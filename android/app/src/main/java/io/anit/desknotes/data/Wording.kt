package io.anit.desknotes.data

/**
 * What the on-phone writing AI is asked, and the checks its answers must pass
 * before they are shown. A small model sometimes adds or drops things, so a
 * brief may only use words from your own points; anything that fails is shown
 * in your own words instead.
 */
object Wording {
    const val PER_JOB = 3            // finished points per question: short lists come out best

    const val TITLE_ASK = "You name to-do lists. Reply with one short title of 2 to 4 words that covers the whole list. No commas, no quotes."
    val TITLE_SHOW = listOf(
        "- Water the plants\n- Trim the hedge\n- Buy fertiliser" to "Garden care",
        "- Book flights to Goa\n- Reserve the hotel\n- Pack sunscreen" to "Goa trip planning",
        "- Email Sara the report\n- Fix the printer\n- Order a birthday cake" to "Office and errands",
        "- Paint the bedroom\n- Call the plumber\n- Order curtains" to "Home repairs",
    )
    const val DONE_ASK = "You report finished tasks. Rewrite the list as one or two short sentences in past tense. Mention every task. Use only words from the list."
    val DONE_SHOW = listOf(
        "- Water the plants\n- Trim the hedge\n- Buy fertiliser" to "Watered the plants, trimmed the hedge and bought fertiliser.",
        "- Book flights to Goa\n- Email Sara the report\n- Fix the printer" to "Booked flights to Goa. Emailed Sara the report and fixed the printer.",
        "- Paint the bedroom" to "Painted the bedroom.",
    )

    fun list(items: List<String>) = items.joinToString("\n") { "- " + it.take(160) }

    // --------------------------------------------------------------- checks --
    private fun set(s: String) = s.split(" ").toSet()
    private val SKIP = set("the a an to of on in for and my new get with two from about all is it at i have was were by also then his her our their your its this that these as or be been has had out up so")
    /** Past forms that don't look like the word in the task (pay -> paid),
     *  and plain verbs that change nothing (get -> obtained). */
    private val PAST = set("paid bought got made took taken told wrote written sent set went gone put found read met done did had kept left spoke sold chose ran began built held gave given drew drove taught brought cut let created obtained received purchased responded requested")
    private val SAME_IN_PAST = set("read put set cut let")
    private val HINDI = set("hai hain hoga karna karo karne karni kar ka ki ko ke jana mein nahi kya bhi aur wala wali lena dena raha rahi")
    private val NUMBERS = "one two three four five six seven eight nine ten".split(" ").withIndex().associate { it.value to "${it.index + 1}" }
    private val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")

    private fun all(s: String) = WORD.findAll(s.lowercase()).map { it.value }.toList()
    private fun words(s: String) = all(s).filter { it !in SKIP }.map { NUMBERS[it] ?: it }

    /** Same word in another form: order / ordered, fixing / fixed. */
    private fun like(a: String, b: String): Boolean {
        val n = minOf(a.length, b.length)
        val k = if (n >= 5) 4 else 3
        return a == b || (n >= 3 && a.take(k) == b.take(k))
    }

    /** The model only writes English well; other lines keep your own words. */
    fun english(s: String) = s.all { !it.isLetter() || it.code < 0x250 } && all(s).none { it in HINDI }

    /** "" when the sentence is fair to the points, else what is wrong. */
    fun problem(items: List<String>, out: String): String {
        val src = items.flatMap { words(it) }
        val got = words(out)
        got.firstOrNull { w -> w !in PAST && src.none { like(w, it) } }?.let { return "new word: $it" }
        for (i in items) {
            val w = words(i).let { it.drop(1).ifEmpty { it } }
            val need = minOf(3, (w.size + 1) / 2)
            if (w.count { x -> got.any { like(x, it) } } < need) return "missing: $i"
        }
        // every point needs its own finished verb
        val said = all(out)
        if (said.count { it in PAST || it.endsWith("ed") } < items.size) return "not every point is told as done"
        val firsts = items.mapNotNull { all(it).firstOrNull() }.toSet() - SAME_IN_PAST
        for (part in out.lowercase().split(Regex("""[.!?;]\s+|,\s+|\band\b"""))) {
            if ((all(part).firstOrNull() ?: continue) in firsts) return "not told as done"
        }
        return ""
    }

    fun tidySentence(s: String): String {
        val t = s.replace(Regex("\\s+"), " ").trim().trim('"')
        return if (t.isEmpty() || t.last() in ".!?") t else "$t."
    }

    /** The title cleaned up, or "" when it isn't usable. */
    fun tidyTitle(s: String): String {
        val t = s.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().trim('"', '.', '*', ' ')
        val n = all(t).size
        if (n !in 1..5 || t.length > 36 || ',' in t || ':' in t) return ""
        if (all(t).all { it in GENERIC }) return ""
        return t.replaceFirstChar { it.uppercase() }
    }
    private val GENERIC = set("tasks task completed list to do title my the untitled note notes todo and")

    // ---------------------------------------------------------- what to ask --
    /** The points a title should be made from; null when the note already has
     *  its own title, is too short, or isn't in English. */
    fun titleTasks(text: String): List<String>? {
        val t = Brief.titleTasks(text) ?: return null
        return if (t.count { english(it) } * 3 < t.size * 2) null else t.filter { english(it) }.take(16)
    }

    private fun donePoints(text: String): List<String> {
        val raw = text.split("\n")
        return Brief.finished(text).entries.map { Markdown.parseLine(raw[it]).plain.trim() }.filter { it.isNotEmpty() }
    }

    /** Finished points in small groups; new ones only touch the last group. */
    fun doneGroups(text: String): List<List<String>> = donePoints(text).filter { english(it) }.chunked(PER_JOB)

    fun groupKey(items: List<String>) = items.joinToString("\n") { it.lowercase() }

    /** A written group: the sentences, and points told in your own words. */
    class Done(val text: String, val also: List<String>)

    /** The whole brief, newest first; null when nothing is written yet. */
    fun brief(text: String, written: (String) -> Done?): String? {
        val also = mutableListOf<String>()
        val said = mutableListOf<String>()
        for (g in doneGroups(text).reversed()) {
            val d = written(groupKey(g))
            if (d == null) also += g else { if (d.text.isNotEmpty()) said += d.text; also += d.also }
        }
        if (said.isEmpty()) return null
        also += donePoints(text).filter { !english(it) }
        return said.joinToString(" ") + if (also.isEmpty()) "" else " Also done: " + also.joinToString("; ") { it.take(60) } + "."
    }

    /** Is a title written for [old] points still right for [now]? */
    fun fits(old: Set<String>, now: List<String>) = overlap(old, now) >= 0.5
    /** ...or has the note moved on enough to write a new one? */
    fun stale(old: Set<String>, now: List<String>) = overlap(old, now) < 0.7
    private fun overlap(old: Set<String>, now: List<String>): Double {
        val n = now.map { it.lowercase() }.toSet()
        return n.count { it in old }.toDouble() / maxOf(old.size, n.size, 1)
    }
}
