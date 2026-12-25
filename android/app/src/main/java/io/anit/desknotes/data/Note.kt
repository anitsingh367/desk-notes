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
        o.put("android_pinned", pinned)
        o.put("android_pin_x", pinX)
        o.put("android_pin_y", pinY)
        return o
    }

    /** (title, line under it), made from what is still open; see Brief.title.
     *  The AI writer's title is used when there is one. */
    val heads: Pair<String, String> get() {
        val made = Brief.title(text, TaskAI::labelOf)
        return Writer.titleFor(this)?.let { it to made.second } ?: made
    }
    val title: String get() = heads.first

    companion object {
        private val OWN = setOf(
            "id", "text", "format", "color", "section", "created", "updated",
            "android_pinned", "android_pin_x", "android_pin_y",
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
                extra = extra,
            )
        }
    }
}
