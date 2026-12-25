package io.anit.desknotes.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Asks the AI process something and lets it end right after. One at a time. */
object Ai {
    private val lock = Mutex()

    /** The final answer, or null when it failed, died or went quiet. */
    suspend fun ask(context: Context, what: Int, data: Bundle, onPart: (Bundle) -> Unit = {}): Bundle? = lock.withLock {
        val app = context.applicationContext
        val inbox = Channel<Message?>(Channel.UNLIMITED)
        val replies = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(m: Message) { inbox.trySend(Message.obtain(m)) }
        })
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                runCatching {
                    Messenger(binder).send(Message.obtain(null, what).apply { this.data = data; replyTo = replies })
                }.onFailure { inbox.trySend(null) }
            }
            override fun onServiceDisconnected(name: ComponentName) { inbox.trySend(null) }
            override fun onNullBinding(name: ComponentName) { inbox.trySend(null) }
        }
        try {
            if (!app.bindService(Intent(app, AiService::class.java), link, Context.BIND_AUTO_CREATE)) return@withLock null
            var answer: Bundle? = null
            while (true) {
                val m = withTimeoutOrNull(60_000) { inbox.receive() } ?: break
                if (m.what == AiService.PART) { onPart(m.data); continue }
                if (m.what == AiService.DONE) answer = m.data
                break
            }
            answer
        } finally {
            runCatching { app.unbindService(link) }
            withContext(NonCancellable) { delay(400) }   // let the old process end before the next one starts
        }
    }
}
