package io.anit.desknotes.ai

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import io.anit.desknotes.data.Wording
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import com.google.ai.edge.litertlm.Message as AiMessage

/**
 * Both AI models run here, in a process of their own (":ai" in the manifest).
 * It starts when there is something to label or write, answers, and then the
 * whole process ends, so every bit of its memory goes back to the phone. The
 * notes, the edge tab and the widgets never load a model themselves.
 */
class AiService : Service() {
    private val thread = HandlerThread("ai").apply { start() }
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        messenger = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(m: Message) {
                val to = m.replyTo ?: return
                val send = { what: Int, b: Bundle -> runCatching { to.send(Message.obtain(null, what).apply { data = b }) }; Unit }
                try {
                    when (m.what) {
                        LABEL -> label(m.data, send)
                        WRITE -> write(m.data, send)
                    }
                } catch (t: Throwable) {
                    Log.w("DeskNotesAI", "failed", t)
                    send(FAILED, Bundle().apply { putString("error", t.toString()) })
                }
            }
        })
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        super.onDestroy()
        // Closing a model leaves part of its memory behind; ending the process doesn't.
        Process.killProcess(Process.myPid())
    }

    // --------------------------------------------------------------- labels --
    private fun label(b: Bundle, send: (Int, Bundle) -> Unit) {
        val tasks = b.getStringArrayList("tasks")!!
        val texts = b.getStringArrayList("example_texts")!!
        val labels = b.getStringArrayList("example_labels")!!
        val names = b.getStringArrayList("names")!!
        val model = TextEmbedder.createFromOptions(
            this,
            TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("sentence_encoder.tflite").build())
                .setL2Normalize(true)
                .build()
        )
        fun embed(s: String): FloatArray = model.embed(s).embeddingResult().embeddings().first().floatEmbedding()
        // The examples stay the same, so what the model makes of them is kept.
        val kept = File(cacheDir, "examples.json")
        val known = runCatching { JSONObject(kept.readText()) }.getOrDefault(JSONObject())
        var new = false
        val examples = texts.map { t ->
            known.optJSONArray(t)?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } } ?: embed(t).also { v ->
                known.put(t, JSONArray(v.map { it.toDouble() })); new = true
            }
        }
        if (new) runCatching { kept.writeText(JSONObject().apply { texts.forEach { put(it, known.get(it)) } }.toString()) }
        val out = FloatArray(tasks.size * names.size)
        tasks.forEachIndexed { t, task ->
            val v = embed(task)
            val best = Array(names.size) { FloatArray(2) { -1f } }
            examples.forEachIndexed { i, e ->
                var s = 0f
                for (k in v.indices) s += v[k] * e[k]
                val c = names.indexOf(labels[i])
                if (c >= 0) { if (s > best[c][0]) { best[c][1] = best[c][0]; best[c][0] = s } else if (s > best[c][1]) best[c][1] = s }
            }
            // the closest example, steadied by the second closest
            for (c in names.indices) out[t * names.size + c] = best[c][0] * 0.6f + (best[c][0] + best[c][1]) / 2 * 0.4f
        }
        send(DONE, Bundle().apply { putFloatArray("close", out); putInt("mb", peakMb()) })
    }

    // -------------------------------------------------------------- writing --
    private fun write(b: Bundle, send: (Int, Bundle) -> Unit) {
        val start = SystemClock.elapsedRealtime()
        val jobs = JSONArray(b.getString("jobs"))
        val engine = Engine(EngineConfig(
            modelPath = b.getString("model")!!,
            backend = Backend.CPU(threadCount = 4),
            maxNumTokens = 1024,
            cacheDir = File(cacheDir, "ai").apply { mkdirs() }.path,
        ))
        engine.initialize()
        Log.i("DeskNotesAI", "loaded in ${SystemClock.elapsedRealtime() - start} ms, peak ${peakMb()} MB")
        for (i in 0 until jobs.length()) {
            val job = jobs.getJSONObject(i)
            val items = job.getJSONArray("items").let { a -> (0 until a.length()).map { a.getString(it) } }
            val r = Bundle().apply { putInt("job", i) }
            val d = done(engine, items)
            r.putString("text", d.text)
            r.putStringArrayList("also", ArrayList(d.also))
            send(PART, r)
        }
        send(DONE, Bundle().apply {
            putInt("mb", peakMb())
            putLong("ms", SystemClock.elapsedRealtime() - start)
        })
    }

    /** One group of finished points; a wrong answer is tried again point by point. */
    private fun done(engine: Engine, items: List<String>): Wording.Done {
        val out = Wording.tidySentence(ask(engine, Wording.DONE_ASK, Wording.DONE_SHOW, items, 25 * items.size + 15))
        if (Wording.problem(items, out).isEmpty()) return Wording.Done(out, emptyList())
        if (items.size == 1) return Wording.Done("", items)
        val each = items.map { done(engine, listOf(it)) }
        return Wording.Done(each.map { it.text }.filter { it.isNotEmpty() }.joinToString(" "), each.flatMap { it.also })
    }

    private fun ask(engine: Engine, ask: String, show: List<Pair<String, String>>, items: List<String>, tokens: Int): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(ask),
            initialMessages = show.flatMap { (q, a) -> listOf(AiMessage.user(q), AiMessage.model(a)) },
            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),   // same list, same answer
            maxOutputToken = tokens,
        )
        return engine.createConversation(config).use { c ->
            c.sendMessage(Wording.list(items)).contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
        }
    }

    /** The most memory this process has held at any moment. */
    private fun peakMb(): Int = runCatching {
        File("/proc/self/status").readLines().first { it.startsWith("VmHWM") }.filter { it.isDigit() }.toInt() / 1024
    }.getOrDefault(0)

    companion object {
        const val LABEL = 1; const val WRITE = 2
        const val PART = 10; const val DONE = 11; const val FAILED = 12
    }
}
