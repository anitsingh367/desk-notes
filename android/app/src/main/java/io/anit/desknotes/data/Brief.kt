package io.anit.desknotes.data

/**
 * The "DONE" fold, a short brief of what is finished in a note, and a title
 * made from what the note is about. All only for showing: the note's text is
 * never changed. Same rules as the desktop's richtext.py / brief.py.
 */
object Brief {
    // ------------------------------------------------------ finished points --
    /** Every word of the line is struck through (bold / italic don't matter). */
    private fun allStruck(l: Markdown.Line): Boolean {
        val words = l.segs.filter { it.text.isNotBlank() }
        return words.isNotEmpty() && words.all { it.strike }
    }

    /** A ticked box, or a point (or plain line) struck through as a whole. */
    fun isFinished(l: Markdown.Line): Boolean = when (l.kind) {
        Markdown.Kind.CHECK -> l.checked
        Markdown.Kind.PLAIN -> l.heading == 0 && allStruck(l)
        else -> allStruck(l)
    }

    class Finished(val hidden: Set<Int>, val entries: List<Int>) { val count get() = entries.size }

    /** What the fold hides: finished points with their sub-points. */
    fun finished(text: String): Finished {
        val raw = text.split("\n")
        val hidden = mutableSetOf<Int>()
        val entries = mutableListOf<Int>()
        var i = 0
        while (i < raw.size) {
            val l = Markdown.parseLine(raw[i])
            if (!isFinished(l)) { i++; continue }
            entries.add(i); hidden.add(i)
            val lead = raw[i].takeWhile { it == ' ' }.length
            i++
            if (l.kind != Markdown.Kind.PLAIN) {
                while (i < raw.size && raw[i].isNotBlank() && raw[i].takeWhile { it == ' ' }.length > lead) hidden.add(i++)
            }
        }
        return Finished(hidden, entries)
    }

    // ------------------------------------------------- folding while typing --
    /** Character ranges [from, to) to leave out of the text box. A finished
     *  point the cursor is in stays visible, and if nothing else would be
     *  left, nothing is hidden. */
    fun hiddenRanges(text: String, selStart: Int, selEnd: Int): List<IntRange> {
        val fin = finished(text)
        if (fin.count == 0) return emptyList()
        val raw = text.split("\n")
        val starts = IntArray(raw.size)
        for (i in 1 until raw.size) starts[i] = starts[i - 1] + raw[i - 1].length + 1
        val hide = fin.hidden.toMutableSet()
        // whole finished points at a time
        var i = 0
        while (i < raw.size) {
            if (i !in fin.entries) { i++; continue }
            var j = i + 1
            while (j < raw.size && j in fin.hidden && j !in fin.entries) j++
            val a = starts[i]; val z = starts[j - 1] + raw[j - 1].length
            if (selStart <= z && selEnd >= a) for (k in i until j) hide.remove(k)
            i = j
        }
        if (hide.isEmpty() || hide.size == raw.size) return emptyList()
        val out = mutableListOf<IntRange>()
        i = 0
        while (i < raw.size) {
            if (i !in hide) { i++; continue }
            var j = i
            while (j < raw.size && j in hide) j++
            // [from, to): with the line break after it, or before it at the end
            val from = if (j < raw.size) starts[i] else starts[i] - 1
            val to = if (j < raw.size) starts[j] else text.length
            out.add(from until to)
            i = j
        }
        return out
    }

    /** Offset in the whole text -> offset in the text without the ranges. */
    fun toShown(ranges: List<IntRange>, offset: Int): Int {
        var cut = 0
        for (r in ranges) {
            if (offset <= r.first) break
            cut += minOf(offset, r.last + 1) - r.first
        }
        return offset - cut
    }

    /** And back. At a fold, the visible line after it wins. */
    fun toWhole(ranges: List<IntRange>, shown: Int, text: String): Int {
        var o = shown
        for (r in ranges) {
            // folded points at the very end start with the line break before them
            val atEnd = text[r.first] == '\n'
            if (o > r.first || (o == r.first && !atEnd)) o += r.last + 1 - r.first else break
        }
        return o
    }

    /** A place for the cursor that is not inside a finished point. */
    fun outOfFinished(text: String, pos: Int): Int {
        val raw = text.split("\n")
        val hidden = finished(text).hidden
        var start = 0
        var last = -1
        for ((i, line) in raw.withIndex()) {
            val end = start + line.length
            if (i !in hidden) { last = end; if (end >= pos) return end }
            start = end + 1
        }
        return if (last >= 0) last else pos.coerceIn(0, text.length)
    }

    /** True when the line at [pos] only went under the fold because it became
     *  a sub-point of a finished point (it would vanish by surprise). */
    fun slidUnder(before: String, after: String, pos: Int): Boolean {
        val n = after.take(pos.coerceIn(0, after.length)).count { it == '\n' }
        val now = finished(after)
        return n in now.hidden && n !in now.entries && n !in finished(before).hidden
    }

    // ---------------------------------------------------------------- brief --
    /** Words that say nothing about the subject; they also split phrases. */
    private val SKIP = """
        a an the this that these those some any all each every both more most much many
        i me my we our us you your he his she her it its they them their who whom which
        what when where why how is are was were be been being am do does did doing done
        have has had having will would shall should can could may might must not no yes
        and or but if then than so because as of in on at to for from with without by
        about into onto over under after before between through during up down out off
        again also just only very too there here now etc such other others another
        make makes making get gets getting check checking see look give take put go going
        need needs want wants try start finish complete add ask talk tell let keep use
        using work working good best better ready general tomorrow today yesterday new
    """.split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()

    private val WORD = Regex("""[\p{L}\p{M}\p{N}_'&+/-]+""")

    /** 'Add customer photos on the website' -> 'customer photos, website' */
    fun keyWords(text: String): String {
        val phrases = mutableListOf<List<String>>()
        var cur = mutableListOf<String>()
        var last = 0
        fun cut() { if (cur.isNotEmpty()) phrases.add(cur); cur = mutableListOf() }
        for (m in WORD.findAll(text)) {
            if (text.substring(last, m.range.first).isNotBlank()) cut()
            last = m.range.last + 1
            if (m.value.lowercase() in SKIP) cut() else cur.add(m.value)
        }
        cut()
        if (phrases.isEmpty()) return text.trim()
        val short = phrases.map { it.take(4) }
        val order = short.indices.sortedWith(compareBy({ -short[it].size }, { it }))
        val pick = mutableListOf(order[0])
        if (short[order[0]].size < 3 && order.size > 1) pick.add(order[1])
        val chosen = pick.sorted().map { short[it] }
        return chosen.joinToString(if (chosen.all { it.size == 1 }) " " else ", ") { it.joinToString(" ") }
    }

    class Group(val label: String, val words: List<String>) {
        val count get() = words.size
        /** The first few, then how many more. */
        val line get() = words.take(3).joinToString(" · ") + if (words.size > 3) " · +${words.size - 3}" else ""
    }

    /** What is finished, by label, biggest group first. A sub-point counts
     *  under its main point's label. */
    fun done(text: String, labelOf: (String) -> String): List<Group> {
        val raw = text.split("\n")
        val groups = linkedMapOf<String, MutableList<String>>()
        for (i in finished(text).entries) {
            val plain = Markdown.parseLine(raw[i]).plain.trim()
            if (plain.isEmpty()) continue
            var top = i
            while (top > 0 && raw[top].startsWith(" ")) top--
            val label = labelOf(Markdown.parseLine(raw[top]).plain.trim().ifEmpty { plain }).ifEmpty { "OTHER" }
            groups.getOrPut(label) { mutableListOf() }.add(keyWords(plain))
        }
        return groups.map { Group(it.key, it.value) }.sortedWith(compareBy({ it.label == "OTHER" }, { -it.count }))
    }

    // ---------------------------------------------------------------- title --
    private fun titleRows(text: String): List<Markdown.Line> {
        val hidden = finished(text).hidden
        val all = Markdown.lines(text)
        val open = all.filterIndexed { i, _ -> i !in hidden }.filter { it.plain.isNotBlank() }
        return open.ifEmpty { all.filter { it.plain.isNotBlank() } }
    }

    /** The first point that is still open (or the first line). */
    fun firstOpen(text: String): String = titleRows(text).firstOrNull()?.plain?.trim() ?: ""

    /** (title, line under it) for a note without a topic. Your own first line
     *  wins when it is a heading or plain text above a list. Otherwise the
     *  title says what the points are about: one topic when most agree, or
     *  the main ones. With few open points the finished ones count too. */
    fun title(text: String, labelOf: (String) -> String): Pair<String, String> {
        val rows = titleRows(text)
        if (rows.isEmpty()) return "Empty note" to ""
        val first = rows[0].plain.trim()
        fun points(l: List<Markdown.Line>) = l.filter { it.kind != Markdown.Kind.PLAIN && it.level == 0 && it.plain.isNotBlank() }.map { it.plain.trim() }
        if (rows[0].kind == Markdown.Kind.PLAIN) return first to (rows.getOrNull(1)?.plain?.trim() ?: "")
        val open = points(rows)
        val tasks = if (open.size < 3) points(Markdown.lines(text)) else open
        if (tasks.size < 2) return first to (rows.getOrNull(1)?.plain?.trim() ?: "")
        val counts = linkedMapOf<String, Int>()
        for (t in tasks) labelOf(t).let { if (it.isNotEmpty()) counts[it] = (counts[it] ?: 0) + 1 }
        val by = counts.entries.sortedBy { -it.value }
        if (by.isEmpty()) return first to (rows.getOrNull(1)?.plain?.trim() ?: "")
        val known = by.sumOf { it.value }
        val names = (if (by[0].value * 10 >= known * 7) by.take(1) else by.take(3)).map { Topics.title(it.key) }
        return (if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " & " + names.last()) to first
    }
}
