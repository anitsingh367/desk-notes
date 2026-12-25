package io.anit.desknotes

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.data.Organizer
import io.anit.desknotes.data.Sync
import io.anit.desknotes.data.TaskAI
import io.anit.desknotes.data.Writer
import io.anit.desknotes.overlay.Edge
import io.anit.desknotes.widget.NothingWidget
import io.anit.desknotes.widget.PaperWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DeskNotesApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pending: Job? = null

    override fun onCreate() {
        super.onCreate()
        // The AI process (see AiService) needs none of this.
        if (getProcessName() != packageName) return
        NotesStore.init(this)
        // Any change to a note refreshes the home-screen widgets (batched).
        NotesStore.onChanged = { ctx ->
            pending?.cancel()
            pending = scope.launch {
                delay(300)
                PaperWidget().updateAll(ctx)
                NothingWidget().updateAll(ctx)
            }
        }
        Sync.init(this)
        Writer.init(this)
        // Labels for tasks (CALL, BUY...), worked out on the phone.
        TaskAI.init(this)
        Organizer.init(this)
        scope.launch { NotesStore.notes.collect { TaskAI.request(it) } }
    }
}

/** Brings the edge drawer and pinned notes back after the phone restarts. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            NotesStore.init(context)
            Edge.ensureRunning(context)
        }
    }
}
