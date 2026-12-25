package io.anit.desknotes

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import io.anit.desknotes.overlay.Edge
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.data.Sync
import io.anit.desknotes.data.Writer
import io.anit.desknotes.ui.DeskNotesTheme
import io.anit.desknotes.ui.EditorScreen
import io.anit.desknotes.ui.ManagerScreen

class MainActivity : ComponentActivity() {
    private var openNote by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotesStore.init(this)
        openNote = savedInstanceState?.getString("open") ?: intent.getStringExtra(EXTRA_NOTE)
        setContent {
            DeskNotesTheme {
                val id = openNote
                if (id == null) {
                    ManagerScreen(onOpen = { openNote = it })
                } else {
                    key(id) {
                        BackHandler { openNote = null }
                        EditorScreen(noteId = id, onBack = { openNote = null })
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Sync.visible = true
        Sync.kick()
        Writer.nudge()
        // Back from the "display over other apps" setting: start the drawer if allowed.
        Edge.ensureRunning(this)
        if (Build.VERSION.SDK_INT >= 33 && Edge.isEnabled(this) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getSharedPreferences("edge", 0).getBoolean("asked_notify", false)
        ) {
            getSharedPreferences("edge", 0).edit().putBoolean("asked_notify", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    override fun onPause() {
        super.onPause()
        Sync.visible = false
        Sync.kick() // send anything typed just now
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_NOTE)?.let { openNote = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        openNote?.let { outState.putString("open", it) }
    }

    companion object {
        const val EXTRA_NOTE = "io.anit.desknotes.NOTE_ID"

        fun openIntent(context: Context, noteId: String?): Intent =
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (noteId != null) putExtra(EXTRA_NOTE, noteId)
            }
    }
}
