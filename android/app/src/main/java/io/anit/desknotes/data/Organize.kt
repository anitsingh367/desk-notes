package io.anit.desknotes.data

/**
 * Moves points between notes. Pure rules, no screens and no AI: it is told
 * which topic each point belongs to. Nothing is ever dropped: every point
 * with its sub-points ends up in exactly one note.
 */
object Organize {
    private fun kindOf(raw: String) = Markdown.parseLine(raw)

    /** A header you wrote yourself at the top of the note, or "". */
    fun ownHeader(note: Note): String {
        if (note.title.isNotBlank()) return note.title.trim()
        val rows = Markdown.lines(note.text).filter { it.plain.isNotBlank() }
        val first = rows.firstOrNull() ?: return ""
        if (first.heading > 0) return first.plain.trim()
        if (first.kind != Markdown.Kind.PLAIN || rows.size < 2 || Brief.isFinished(first)) return ""
        val t = first.plain.trim()
        val listBelow = rows.drop(1).any { it.kind != Markdown.Kind.PLAIN }
        return if (t.length <= 60 && (listBelow || t.endsWith(":") || Topics.named(t).isNotEmpty())) t.trimEnd(':') else ""
    }

    /** The note as separate points, or null when it should stay as it is
     *  (it has your own header, or it is running text). */
    fun points(note: Note): List<List<String>>? {
        if (ownHeader(note).isNotEmpty()) return null
        val raw = note.text.split("\n")
        val lines = raw.map { kindOf(it) }
        if (lines.all { it.plain.isBlank() } || lines.any { it.heading > 0 }) return null
        if (lines.all { it.kind == Markdown.Kind.PLAIN } && (raw.any { it.length > 140 } || raw.count { it.isNotBlank() } > 30)) return null
        val out = mutableListOf<MutableList<String>>()
        for ((i, l) in lines.withIndex()) {
            val r = raw[i]
            when {
                l.plain.isBlank() && l.kind == Markdown.Kind.PLAIN -> {}
                // an indented line of text belongs to the point above it
                l.kind == Markdown.Kind.PLAIN && r.startsWith("  ") && out.isNotEmpty() -> out.last().add("  - " + r.trim())
                l.kind == Markdown.Kind.PLAIN -> out.add(mutableListOf("- " + r.trim()))
                l.level > 0 && out.isNotEmpty() -> out.last().add(r)
                else -> out.add(mutableListOf(topLine(r.trimStart(), l)))
            }
        }
        // empty points with nothing under them are only leftovers of typing
        return out.filter { b -> b.any { kindOf(it).plain.isNotBlank() } }
    }

    private fun topLine(r: String, l: Markdown.Line) = if (l.kind == Markdown.Kind.NUM) "- " + r.substringAfter(". ") else r

    fun plain(block: List<String>): String =
        block.map { kindOf(it).plain.trim() }.firstOrNull { it.isNotEmpty() } ?: ""

    private fun isTop(raw: String) = kindOf(raw).let { it.kind != Markdown.Kind.PLAIN && !raw.startsWith(" ") }
    private fun done(block: List<String>) = Markdown.itemDone(block[0])

    /** Puts points into a note: open ones at the end, finished ones with the
     *  other finished ones at the top. New open points get tick boxes or dots
     *  like the rest of the note. */
    fun add(text: String, blocks: List<List<String>>): String {
        val lines = text.split("\n").toMutableList()
        while (lines.isNotEmpty() && kindOf(lines.last()).let { it.plain.isBlank() }) lines.removeAt(lines.size - 1)
        val open = lines.filter { isTop(it) && !Markdown.itemDone(it) && kindOf(it).plain.isNotBlank() }
        val ticks = open.count { kindOf(it).kind == Markdown.Kind.CHECK }
        val style = when { open.isEmpty() -> null; ticks * 2 > open.size -> true; ticks == 0 -> false; else -> null }
        val (fin, todo) = blocks.partition { done(it) }
        if (fin.isNotEmpty()) {
            var at = lines.indexOfFirst { isTop(it) }
            if (at < 0) at = lines.size
            else while (at < lines.size && isTop(lines[at]) && Markdown.itemDone(lines[at])) {
                at++
                while (at < lines.size && lines[at].isNotBlank() && lines[at].startsWith("  ")) at++
            }
            lines.addAll(at, fin.flatten())
        }
        for (b in todo) lines.addAll(listOf(if (style == null) b[0] else restyle(b[0], style)) + b.drop(1))
        return lines.joinToString("\n")
    }

    private fun restyle(line: String, tick: Boolean): String = when {
        tick && line.startsWith("- ") && !line.startsWith("- [") -> "- [ ] " + line.drop(2)
        !tick && line.startsWith("- [ ] ") -> "- " + line.drop(6)
        else -> line
    }

    /** Takes one point (with its sub-points) out of a note. */
    fun take(text: String, line: Int): Pair<String, List<String>>? {
        val lines = text.split("\n").toMutableList()
        if (line !in lines.indices || !isTop(lines[line])) return null
        var end = line + 1
        while (end < lines.size && lines[end].isNotBlank() && lines[end].startsWith("  ")) end++
        val block = lines.subList(line, end).toList()
        for (i in line until end) lines.removeAt(line)
        return lines.joinToString("\n") to block
    }

    class Plan(
        val notes: List<Note>,
        /** note id -> points that arrived there */
        val moved: Map<String, Int>,
        /** how each touched note was before; null = it is new */
        val before: Map<String, Note?>,
    ) { val points get() = moved.values.sum() }

    /** The note that already collects this topic in a section. */
    fun home(notes: List<Note>, section: String, topic: String): Note? =
        notes.firstOrNull { it.section == section && it.topic == topic }
            ?: notes.firstOrNull { it.section == section && it.topic.isEmpty() && Topics.named(ownHeader(it)) == topic }

    /** A note with your own header that shares a telling word with the point. */
    private fun ownHome(notes: List<Note>, section: String, words: Set<String>): Note? =
        notes.firstOrNull { n ->
            n.section == section && n.topic.isEmpty() && Topics.headerWords(ownHeader(n)).any { it in words }
        }

    /**
     * Sorts the points of [sources] into topic notes. [topicOf] says where a
     * point belongs ("" = not sure). [now] is the time in ms; notes that got
     * points go on top, the one that got the most first.
     */
    fun plan(notes: List<Note>, sources: List<String>, now: Long, topicOf: (String) -> String): Plan {
        val list = notes.toMutableList()
        val before = linkedMapOf<String, Note?>()
        val moved = linkedMapOf<String, Int>()
        fun put(n: Note) {
            val i = list.indexOfFirst { it.id == n.id }
            if (n.id !in before) before[n.id] = list.getOrNull(i)
            if (i >= 0) list[i] = n else list.add(n)
        }
        for (id in sources) {
            val src = list.firstOrNull { it.id == id } ?: continue
            val blocks = points(src)
            if (blocks.isNullOrEmpty()) { if (src.inbox) put(src.copy(inbox = false)); continue }
            val others = list.filter { it.id != id && it.id !in sources || it.id in moved }
            // where each point goes: a note that is there already, or a topic without one yet
            val there = linkedMapOf<String, MutableList<List<String>>>()
            val fresh = linkedMapOf<String, MutableList<List<String>>>()
            for (b in blocks) {
                val p = plain(b)
                val words = Topics.tokens(p).map { Topics.stem(it) }.toSet()
                val own = ownHome(others, src.section, words)
                val topic = topicOf(p).ifEmpty { Topics.OTHER }
                val to = own ?: home(others.filter { it.id != id }, src.section, topic)
                if (to != null) there.getOrPut(to.id) { mutableListOf() }.add(b)
                else fresh.getOrPut(topic) { mutableListOf() }.add(b)
            }
            // finished points alone don't start a topic: they wait under DONE in "Other"
            val idle = fresh.filter { (t, bs) -> t != Topics.OTHER && bs.all { done(it) } }
            if (idle.isNotEmpty()) {
                val rest = idle.values.flatten()
                idle.keys.forEach { fresh.remove(it) }
                val other = home(others, src.section, Topics.OTHER)
                if (other != null) there.getOrPut(other.id) { mutableListOf() }.addAll(rest)
                else fresh.getOrPut(Topics.OTHER) { mutableListOf() }.addAll(rest)
            }
            for ((to, bs) in there) {
                val n = list.first { it.id == to }
                put(n.copy(text = add(n.text, bs)))
                moved[to] = (moved[to] ?: 0) + bs.size
            }
            // the biggest new topic keeps this note, so widgets and windows stay valid
            val keeps = fresh.entries.maxByOrNull { it.value.size }?.key
            for ((topic, bs) in fresh) {
                val base = if (topic == keeps) src.copy(inbox = false) else Note(section = src.section, color = src.color)
                put(base.copy(text = add("", bs), topic = topic))
                moved[base.id] = (moved[base.id] ?: 0) + bs.size
            }
            if (keeps == null) {
                if (id !in before) before[id] = src
                list.removeAll { it.id == id }
            }
        }
        val ranked = list.map { n -> moved[n.id]?.let { n.copy(rank = now * 1000 + minOf(it, 999)) } ?: n }
        return Plan(ranked, moved, before)
    }
}
