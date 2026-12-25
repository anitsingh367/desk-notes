package io.anit.desknotes.data

import org.json.JSONObject
import java.util.UUID

/** One sticky note. Same fields as the desktop app's notes.json, so the two
 *  can share data. `text` is the note in the desktop's Markdown-style format. */
data class Note(
    val id: String = UUID.randomUUID().toString().replace("-", "").take(12),
    val text: String = "",
    val color: String = "yellow",
    val section: String = "work",
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,      // floating on screen (Android only)
    val pinX: Int = -1,
    val pinY: Int = -1,
    val topic: String = "",           // what it collects, e.g. SHOPPING ("" = nothing special)
    val title: String = "",           // a name you gave it ("" = made from topic or text)
    val rank: Long = 0,               // place in the list, higher = nearer the top (0 = by age)
    val inbox: Boolean = false,       // just written: to be sorted once it is closed
    val extra: JSONObject = JSONObject(), // desktop-only fields, kept untouched
) {
    fun toJson(): JSONObject {
        val o = JSONObject(extra.toString())
        o.put("id", id)
        o.put("text", text)
        o.put("format", "md")
        o.put("color", color)
        o.put("section", section)
        o.put("created", created / 1000.0)
        o.put("updated", updated)
        if (topic.isNotEmpty()) o.put("topic", topic)
        if (title.isNotEmpty()) o.put("title", title)
        if (rank != 0L) o.put("rank", rank)
        if (inbox) o.put("inbox", true)
        o.put("android_pinned", pinned)
        o.put("android_pin_x", pinX)
        o.put("android_pin_y", pinY)
        return o
    }

    /** (header, line under it): your own name for it, its topic, or what the
     *  points are about; see Brief.title. */
    val heads: Pair<String, String> get() {
        if (title.isNotBlank()) return title.trim() to Brief.firstOpen(text)
        if (topic.isNotEmpty()) return Topics.title(topic) to Brief.firstOpen(text)
        return Brief.title(text, TaskAI::labelOf)
    }
    val header: String get() = heads.first
    /** Where it stands in the list. */
    val order: Long get() = if (rank != 0L) rank else created * 1000

    companion object {
        private val OWN = setOf(
            "id", "text", "format", "color", "section", "created", "updated",
            "android_pinned", "android_pin_x", "android_pin_y", "topic", "title", "rank", "inbox",
        )

        fun fromJson(o: JSONObject): Note {
            val extra = JSONObject()
            o.keys().forEach { k -> if (k !in OWN) extra.put(k, o.get(k)) }
            var text = o.optString("text", "")
            if (o.optString("format", "") != "md") text = Markdown.fromPlain(text)
            val createdRaw = o.optDouble("created", System.currentTimeMillis() / 1000.0)
            return Note(
                id = o.optString("id"),
                text = text,
                color = o.optString("color", "yellow").ifBlank { "yellow" },
                section = if (o.optString("section") == "personal") "personal" else "work",
                created = (createdRaw * 1000).toLong(),
                updated = o.optLong("updated", (createdRaw * 1000).toLong()),
                pinned = o.optBoolean("android_pinned", false),
                pinX = o.optInt("android_pin_x", -1),
                pinY = o.optInt("android_pin_y", -1),
                topic = o.optString("topic", ""),
                title = o.optString("title", ""),
                rank = o.optLong("rank", 0),
                inbox = o.optBoolean("inbox", false),
                extra = extra,
            )
        }
    }
}
