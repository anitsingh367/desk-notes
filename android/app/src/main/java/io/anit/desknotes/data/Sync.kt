package io.anit.desknotes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cloud sync with the desktop app (Supabase). Same rules as the desktop's
 * sync.py: only text, colour, section and creation time travel; the newest
 * edit wins; deleted notes leave a small "deleted" marker on the server.
 */
object Sync {
    private const val URL_BASE = "https://wvykmlwcicikdizwujit.supabase.co"
    private const val KEY = "sb_publishable_Lp9T_szMXq1vcgunu6A7nQ_rhvpKC3Y"

    /** The tab order travels as one more row among the labels. */
    private const val TAB_KEY = "::first tab::"

    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val mutex = Mutex()
    private var started = false
    private var editJob: Job? = null

    private var token: String? = null
    private var tokenUntil = 0L

    private val _status = MutableStateFlow("Not signed in")
    val status: StateFlow<String> = _status
    private val _email = MutableStateFlow<String?>(null)
    /** The signed-in email, or null. */
    val email: StateFlow<String?> = _email

    /** True while the app is on screen: sync more often. */
    @Volatile var visible = false

    private val signedIn get() = prefs.getString("refresh", null) != null

    fun init(context: Context) {
        if (started) return
        started = true
        val power = context.applicationContext.getSystemService(android.os.PowerManager::class.java)
        prefs = context.applicationContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
        if (signedIn) {
            _email.value = prefs.getString("email", null)
            _status.value = "Signed in"
        }
        NotesStore.onEdited = {
            editJob?.cancel()
            editJob = scope.launch { delay(1500); kick() }
            Writer.nudge()
        }
        NotesStore.onDeleted = { note -> noteDeleted(note) }
        scope.launch {
            while (true) {
                if (signedIn) runOnce()
                Organizer.nudge()   // the computer may have sent a new note to sort
                // rarely with the screen off; turning it on checks at once
                val pause = when { visible -> 8_000L; power.isInteractive -> 60_000L; else -> 15 * 60_000L }
                withTimeoutOrNull(pause) { kicks.receive() }
            }
        }
        context.applicationContext.registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) = kick()
        }, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON))
    }

    fun kick() { kicks.trySend(Unit) }

    /** Syncs right now and waits for it (not for ever). */
    suspend fun now() { if (signedIn) withTimeoutOrNull(8_000) { withContext(Dispatchers.Main) { runOnce() } } }

    /** A deleted note is back (undo): don't tell the server it's gone. */
    fun undelete(id: String) {
        val d = deletes()
        if (d.has(id)) { d.remove(id); prefs.edit().putString("deletes", d.toString()).apply() }
    }

    // ------------------------------------------------------------ state --
    private fun synced(): JSONObject = JSONObject(prefs.getString("synced", "{}")!!)
    private fun deletes(): JSONObject = JSONObject(prefs.getString("deletes", "{}")!!)

    private fun noteDeleted(note: Note) {
        if (!signedIn) return
        if (!synced().has(note.id) && note.text.isBlank()) return
        val d = deletes().put(note.id, System.currentTimeMillis())
        prefs.edit().putString("deletes", d.toString()).apply()
        kick()
    }

    private fun shared(n: Note): JSONObject = JSONObject()
        .put("text", n.text).put("color", n.color).put("section", n.section)
        .put("created", n.created / 1000.0)
        .put("v", 2)   // this version also sends the four below; left out = not set
        .apply {
            if (n.topic.isNotEmpty()) put("topic", n.topic)
            if (n.title.isNotEmpty()) put("title", n.title)
            if (n.rank != 0L) put("rank", n.rank)
            if (n.inbox) put("inbox", true)
        }

    private fun fingerprint(n: Note): String {
        var s = "${n.text}\u0000${n.color}\u0000${n.section}\u0000${n.created}"
        if (n.topic.isNotEmpty() || n.title.isNotEmpty() || n.rank != 0L || n.inbox)
            s += "\u0000${n.topic}\u0000${n.title}\u0000${n.rank}\u0000${n.inbox}"
        return MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------- sign in/out --
    /** Returns null when signed in, or a message to show. */
    suspend fun signIn(email: String, password: String, create: Boolean): String? {
        val body = JSONObject().put("email", email).put("password", password)
        return try {
            val r = withContext(Dispatchers.IO) {
                if (create) {
                    val s = request("POST", "/auth/v1/signup", body.toString(), null) as JSONObject
                    if (!s.has("access_token")) return@withContext null
                }
                request("POST", "/auth/v1/token?grant_type=password", body.toString(), null) as JSONObject
            } ?: return "Account made. Open the email from Supabase, tap the link, then sign in here."
            entered(r, email)
            null
        } catch (e: SyncError) {
            e.message
        }
    }

    // ---------------------------------------- forgotten or new password --
    /** What a pasted password email link holds: [token] from the link itself,
     *  or [access, refresh] from the page it opens; empty = not that link. */
    fun readLink(text: String): List<String> {
        fun part(name: String) = Regex("(?:^|[?&#\\s])$name=([^&#\\s\"'<>]+)").find(text.replace("&amp;", "&"))
            ?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") } ?: ""
        val access = part("access_token"); val refresh = part("refresh_token")
        if (access.isNotEmpty() && refresh.isNotEmpty()) return listOf(access, refresh)
        return listOf(part("token_hash").ifEmpty { part("token") }).filter { it.isNotEmpty() }
    }

    private fun setPassword(password: String, token: String) {
        try {
            request("PUT", "/auth/v1/user", JSONObject().put("password", password).toString(), token)
        } catch (e: SyncError) {
            if (e.message?.contains("different from the old") != true) throw e   // it already is the password: fine
        }
    }

    /** Sends the email with the reset link. Null when sent, or a message. */
    suspend fun forgot(email: String): String? = try {
        withContext(Dispatchers.IO) { request("POST", "/auth/v1/recover", JSONObject().put("email", email).toString(), null) }
        null
    } catch (e: SyncError) { e.message }

    private var recovered: JSONObject? = null      // the link works once: kept for a second try

    /** Sets a new password with the link from that email, and signs in. */
    suspend fun reset(link: String, password: String): String? = try {
        val got = readLink(link)
        if (recovered == null && got.isEmpty()) "That isn't the link. Copy the whole link from the email."
        else {
            val r = withContext(Dispatchers.IO) {
                val s = recovered ?: if (got.size == 1)
                    request("POST", "/auth/v1/verify", JSONObject().put("type", "recovery").put("token_hash", got[0]).toString(), null) as JSONObject
                else JSONObject().put("access_token", got[0]).put("refresh_token", got[1])
                    .put("user", request("GET", "/auth/v1/user", null, got[0]) as JSONObject)
                recovered = s
                setPassword(password, s.getString("access_token"))
                recovered = null
                s
            }
            entered(r, r.getJSONObject("user").getString("email"))
            null
        }
    } catch (e: SyncError) { e.message }

    /** A new password while signed in. */
    suspend fun changePassword(password: String): String? {
        runOnce()       // makes sure the sign-in is fresh
        val t = token?.takeIf { System.currentTimeMillis() < tokenUntil } ?: return "No connection. Try again."
        return try {
            withContext(Dispatchers.IO) { setPassword(password, t) }
            null
        } catch (e: SyncError) { e.message }
    }

    private fun entered(r: JSONObject, email: String) {
        token = r.getString("access_token")
        tokenUntil = System.currentTimeMillis() + (r.optLong("expires_in", 3600) - 60) * 1000
        prefs.edit()
            .putString("email", email)
            .putString("user_id", r.getJSONObject("user").getString("id"))
            .putString("refresh", r.getString("refresh_token"))
            .remove("cursor").remove("labels_cursor").putString("synced", "{}").putString("deletes", "{}")
            .apply()
        TaskAI.resetPushed()
        _email.value = email
        _status.value = "Signed in"
        kick()
    }

    fun signOut() {
        prefs.edit().clear().apply()
        token = null
        _email.value = null
        _status.value = "Not signed in"
    }

    // ------------------------------------------------------------- sync --
    private class Push(val id: String, val updated: Long, val deleted: Boolean, val data: JSONObject, val fp: String?)

    private suspend fun runOnce(): Unit = mutex.withLock {
        val refresh = prefs.getString("refresh", null) ?: return@withLock
        val userId = prefs.getString("user_id", null) ?: return@withLock
        val cursor = prefs.getString("cursor", null)

        // what to send (read on the main thread)
        val synced0 = synced()
        val push = mutableListOf<Push>()
        for (n in NotesStore.notes.value) {
            val fp = fingerprint(n)
            if (synced0.optString(n.id, "") == fp) continue
            if (n.text.isBlank() && !synced0.has(n.id)) continue // new empty note: wait for text
            push.add(Push(n.id, n.updated, false, shared(n), fp))
        }
        val dels = deletes()
        dels.keys().forEach { push.add(Push(it, dels.getLong(it), true, JSONObject(), null)) }

        var rows = JSONArray()
        val accepted = mutableSetOf<String>()
        val labelCursor = prefs.getString("labels_cursor", null)
        var pushedLabels: List<TaskAI.Shared> = emptyList()
        var labelRows = JSONArray()
        val firstTab = NotesStore.tabToSend
        var newRefresh: String? = null
        try {
            withContext(Dispatchers.IO) {
                val tok = token?.takeIf { System.currentTimeMillis() < tokenUntil } ?: run {
                    val r = request("POST", "/auth/v1/token?grant_type=refresh_token",
                        JSONObject().put("refresh_token", refresh).toString(), null) as JSONObject
                    token = r.getString("access_token")
                    tokenUntil = System.currentTimeMillis() + (r.optLong("expires_in", 3600) - 60) * 1000
                    newRefresh = r.getString("refresh_token")
                    token!!
                }
                var q = "/rest/v1/notes?select=id,updated,deleted,data,changed_at&order=changed_at.asc"
                if (cursor != null) q += "&changed_at=gt." + URLEncoder.encode(cursor, "UTF-8")
                rows = request("GET", q, null, tok) as JSONArray
                if (push.isNotEmpty()) {
                    val body = JSONArray()
                    push.forEach {
                        body.put(JSONObject().put("user_id", userId).put("id", it.id)
                            .put("updated", it.updated).put("deleted", it.deleted).put("data", it.data))
                    }
                    val back = request("POST", "/rest/v1/notes?on_conflict=user_id,id", body.toString(), tok,
                        "resolution=merge-duplicates,return=representation") as JSONArray
                    for (i in 0 until back.length()) accepted.add(back.getJSONObject(i).getString("id"))
                    val refused = push.map { it.id }.filter { it !in accepted }
                    if (refused.isNotEmpty()) {
                        val ids = refused.joinToString(",") { "\"$it\"" }
                        val more = request("GET",
                            "/rest/v1/notes?select=id,updated,deleted,data,changed_at&id=in.(" +
                                URLEncoder.encode(ids, "UTF-8") + ")", null, tok) as JSONArray
                        for (i in 0 until more.length()) rows.put(more.get(i))
                    }
                }
                // task labels: send ours, take the ones picked by hand on the computer
                val lp = TaskAI.pendingPush()
                val rowsUp = lp + listOfNotNull(firstTab?.let { TaskAI.Shared(TAB_KEY, it, true) })
                if (rowsUp.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    val body = JSONArray()
                    rowsUp.forEach {
                        body.put(JSONObject().put("user_id", userId).put("key", it.key).put("label", it.label)
                            .put("fixed", it.fixed).put("updated", now))
                    }
                    request("POST", "/rest/v1/task_labels?on_conflict=user_id,key", body.toString(), tok,
                        "resolution=merge-duplicates,return=minimal")
                    pushedLabels = lp
                }
                var lq = "/rest/v1/task_labels?select=key,label,fixed,changed_at&fixed=eq.true&order=changed_at.asc"
                if (labelCursor != null) lq += "&changed_at=gt." + URLEncoder.encode(labelCursor, "UTF-8")
                labelRows = request("GET", lq, null, tok) as JSONArray
            }
        } catch (e: SyncError) {
            newRefresh?.let { prefs.edit().putString("refresh", it).apply() }
            if (e.auth) {
                signOut()
                _status.value = "Signed out - please sign in again"
            } else {
                _status.value = "Offline - will retry"
            }
            return@withLock
        } catch (e: Exception) {
            _status.value = "Sync problem: ${e.message}"
            return@withLock
        }
        if (prefs.getString("refresh", null) != refresh) return@withLock // signed out meanwhile

        // apply (main thread). Server rows first, using the old "synced" marks.
        val synced = synced()
        val deletes = deletes()
        var newCursor = cursor
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val id = row.getString("id")
            val updated = row.getLong("updated")
            val at = row.optString("changed_at", "")
            if (at.isNotEmpty() && (newCursor == null || at > newCursor!!)) newCursor = at
            val local = NotesStore.get(id)
            val dirty = local != null && synced.optString(id, "") != fingerprint(local)
            if (row.getBoolean("deleted")) {
                if (local != null && (!dirty || local.updated <= updated)) NotesStore.removeRemote(id)
                synced.remove(id)
                if (deletes.has(id) && deletes.getLong(id) <= updated) deletes.remove(id)
                continue
            }
            if (deletes.has(id)) {
                if (deletes.getLong(id) >= updated) continue
                deletes.remove(id) // edited elsewhere after we deleted it
            }
            if (local != null && dirty && local.updated > updated) continue // ours is newer
            val d = row.optJSONObject("data") ?: JSONObject()
            val n = NotesStore.applyRemote(
                id = id,
                text = d.optString("text", local?.text ?: ""),
                color = d.optString("color", local?.color ?: "yellow").ifBlank { "yellow" },
                section = if (d.optString("section", local?.section ?: "work") == "personal") "personal" else "work",
                created = if (d.has("created")) (d.getDouble("created") * 1000).toLong() else (local?.created ?: System.currentTimeMillis()),
                updated = updated,
                // an older app doesn't know these and leaves them out: keep ours
                topic = if (d.has("v")) d.optString("topic", "") else local?.topic ?: "",
                title = if (d.has("v")) d.optString("title", "") else local?.title ?: "",
                rank = if (d.has("v")) d.optLong("rank", 0) else local?.rank ?: 0,
                inbox = if (d.has("v")) d.optBoolean("inbox", false) else local?.inbox ?: false,
            )
            synced.put(id, fingerprint(n))
        }
        for (p in push) {
            if (p.id !in accepted) continue
            if (p.deleted) {
                if (deletes.optLong(p.id, -1) == p.updated) deletes.remove(p.id)
                synced.remove(p.id)
            } else {
                synced.put(p.id, p.fp)
            }
        }
        // labels
        TaskAI.markPushed(pushedLabels)
        var newLabelCursor = labelCursor
        val shared = (0 until labelRows.length()).map { i ->
            val o = labelRows.getJSONObject(i)
            val at = o.optString("changed_at", "")
            if (at.isNotEmpty() && (newLabelCursor == null || at > newLabelCursor!!)) newLabelCursor = at
            TaskAI.Shared(o.getString("key"), o.optString("label", ""), o.optBoolean("fixed", false))
        }
        firstTab?.let { NotesStore.tabSent(it) }
        shared.firstOrNull { it.key == TAB_KEY }?.let { NotesStore.tabFromSync(it.label) }
        TaskAI.applyRemote(shared.filter { it.key != TAB_KEY })
        if (newLabelCursor != null) prefs.edit().putString("labels_cursor", newLabelCursor).apply()

        prefs.edit().apply {
            putString("synced", synced.toString())
            putString("deletes", deletes.toString())
            if (newCursor != null) putString("cursor", newCursor)
            newRefresh?.let { putString("refresh", it) }
        }.apply()
        _status.value = "Synced " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }

    // ------------------------------------------------------------- http --
    private class SyncError(msg: String, val auth: Boolean = false) : Exception(msg)

    private fun request(method: String, path: String, body: String?, auth: String?, prefer: String? = null): Any {
        val c = try {
            URL(URL_BASE + path).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw SyncError("No connection")
        }
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("apikey", KEY)
            c.setRequestProperty("Authorization", "Bearer " + (auth ?: KEY))
            c.setRequestProperty("Content-Type", "application/json")
            if (prefer != null) c.setRequestProperty("Prefer", prefer)
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try {
                    val o = JSONObject(text)
                    o.optString("msg").ifBlank { o.optString("error_description") }
                        .ifBlank { o.optString("message") }.ifBlank { o.optString("error") }
                } catch (e: Exception) { "" }.ifBlank { "Server said $code" }
                val authProblem = path.contains("grant_type=refresh_token") && code in 400..401
                throw SyncError(msg, authProblem)
            }
            val t = text.trim()
            return when {
                t.startsWith("[") -> JSONArray(t)
                t.startsWith("{") -> JSONObject(t)
                else -> JSONArray()
            }
        } catch (e: IOException) {
            throw SyncError("No connection")
        } finally {
            c.disconnect()
        }
    }
}
