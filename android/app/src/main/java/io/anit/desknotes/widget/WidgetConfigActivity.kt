package io.anit.desknotes.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.ui.DeskNotesTheme
import io.anit.desknotes.ui.noteColor
import kotlinx.coroutines.launch

/** Shown when a widget is added (or long-pressed > Reconfigure):
 *  pick the note, and where it sits inside the widget. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotesStore.init(this)
        val widget = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        setContent {
            DeskNotesTheme {
                val notes by NotesStore.notes.collectAsState()
                var chosen by remember { mutableStateOf(WidgetPrefs.noteId(this, widget) ?: notes.firstOrNull()?.id) }
                val start = WidgetPrefs.spot(this, widget)
                var sx by remember { mutableIntStateOf(start.first) }
                var sy by remember { mutableIntStateOf(start.second) }
                val scope = rememberCoroutineScope()
                val muted = MaterialTheme.colorScheme.onSurfaceVariant

                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding().navigationBarsPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Which note should this widget show?", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (notes.isEmpty()) item {
                            Text("No notes yet. A new empty note will be made for this widget.", color = muted)
                        }
                        items(notes, key = { it.id }) { n ->
                            val c = noteColor(n.color)
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.paper)
                                    .border(if (chosen == n.id) 3.dp else 0.dp, c.ink, RoundedCornerShape(8.dp))
                                    .clickable { chosen = n.id }.padding(14.dp)
                            ) {
                                Text(n.title, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                Text(if (n.section == "work") "Work" else "Personal", color = c.ink.copy(alpha = 0.6f), fontSize = 12.sp)
                            }
                        }
                    }
                    Text("Where should the note sit inside the widget? (paper style)", color = muted, fontSize = 13.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (y in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (x in 0..2) Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                    .background(if (x == sx && y == sy) Color(0xFFF5E57A) else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { sx = x; sy = y }
                            )
                        }
                    }
                    Button(onClick = {
                        val id = chosen ?: NotesStore.create().id
                        WidgetPrefs.save(this@WidgetConfigActivity, widget, id, sx, sy)
                        scope.launch {
                            PaperWidget().updateAll(this@WidgetConfigActivity)
                            NothingWidget().updateAll(this@WidgetConfigActivity)
                            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
                            finish()
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
                }
            }
        }
    }
}
