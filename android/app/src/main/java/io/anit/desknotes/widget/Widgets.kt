package io.anit.desknotes.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.CheckboxDefaults
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.anit.desknotes.MainActivity
import io.anit.desknotes.R
import io.anit.desknotes.data.Markdown
import io.anit.desknotes.data.Note
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.ui.noteColor

/** Which note each widget shows, and where the note sits inside it. */
object WidgetPrefs {
    /** Bumped whenever a widget's settings change, so it redraws. */
    val version = kotlinx.coroutines.flow.MutableStateFlow(0)
    private fun p(ctx: Context) = ctx.getSharedPreferences("widgets", 0)
    fun noteId(ctx: Context, widget: Int): String? = p(ctx).getString("note_$widget", null)
    /** 0..2 left/centre/right and 0..2 top/middle/bottom */
    fun spot(ctx: Context, widget: Int): Pair<Int, Int> =
        p(ctx).getInt("x_$widget", 1) to p(ctx).getInt("y_$widget", 1)
    fun save(ctx: Context, widget: Int, noteId: String, x: Int, y: Int) {
        p(ctx).edit().putString("note_$widget", noteId).putInt("x_$widget", x).putInt("y_$widget", y).commit()
        version.value = version.value + 1
    }
}

val KEY_NOTE = ActionParameters.Key<String>("note")
val KEY_LINE = ActionParameters.Key<Int>("line")

/** Ticks or unticks a checkbox straight from the home screen. */
class ToggleCheckAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        NotesStore.init(context)
        val id = parameters[KEY_NOTE] ?: return
        val line = parameters[KEY_LINE] ?: return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { NotesStore.toggleCheck(id, line) }
    }
}

private fun openNote(ctx: Context, id: String?) =
    actionStartActivity(MainActivity.openIntent(ctx, id))

private fun configure(ctx: Context, widget: Int) = actionStartActivity(
    Intent(ctx, WidgetConfigActivity::class.java)
        .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)

abstract class NoteWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        NotesStore.init(context)
        val widget = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val notes by NotesStore.notes.collectAsState()
            val settings by WidgetPrefs.version.collectAsState()
            @Suppress("UNUSED_VARIABLE") val redrawOn = settings
            val noteId = WidgetPrefs.noteId(context, widget)
            val note = notes.firstOrNull { it.id == noteId }
            Draw(context, widget, note)
        }
    }

    @Composable
    abstract fun Draw(context: Context, widget: Int, note: Note?)
}

/** Paper sticky note: note colour, red pin, folded corner, tickable boxes. */
class PaperWidget : NoteWidget() {
    @Composable
    override fun Draw(context: Context, widget: Int, note: Note?) {
        val (sx, sy) = WidgetPrefs.spot(context, widget)
        val nudge = listOf(0, 10, 20)
        Box(
            GlanceModifier.fillMaxSize().padding(
                start = nudge[sx].dp, end = nudge[2 - sx].dp, top = nudge[sy].dp, bottom = nudge[2 - sy].dp
            )
        ) {
            if (note == null) {
                Box(
                    GlanceModifier.fillMaxSize().cornerRadius(6.dp).background(Color(0xFFFFF59A))
                        .clickable(configure(context, widget)),
                    contentAlignment = Alignment.Center
                ) { Text("Tap to choose a note", style = TextStyle(color = ColorProvider(Color(0xFF2B2A26)))) }
                return@Box
            }
            val c = noteColor(note.color)
            val ink = ColorProvider(c.ink)
            Box(GlanceModifier.fillMaxSize().cornerRadius(6.dp).background(c.paper)) {
                Column(GlanceModifier.fillMaxSize().padding(start = 14.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)) {
                    Text(
                        note.title,
                        style = TextStyle(color = ink, fontSize = 20.sp, fontFamily = FontFamily.Cursive, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = GlanceModifier.fillMaxWidth().clickable(openNote(context, note.id))
                    )
                    Spacer(GlanceModifier.height(4.dp))
                    NoteLines(context, note, c.ink, c.ink.copy(alpha = 0.45f), 14)
                }
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                    Image(ImageProvider(R.drawable.widget_fold), contentDescription = null,
                        modifier = GlanceModifier.size(22.dp))
                }
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Image(ImageProvider(R.drawable.widget_pin), contentDescription = null,
                        modifier = GlanceModifier.size(16.dp))
                }
            }
        }
    }
}

/** Nothing style: black card, monospace capitals, red count of open tasks. */
class NothingWidget : NoteWidget() {
    @Composable
    override fun Draw(context: Context, widget: Int, note: Note?) {
        val white = Color(0xFFF2F1EC)
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(Color(0xFF0D0D0D)).padding(16.dp)
                .clickable(if (note == null) configure(context, widget) else openNote(context, note.id))
        ) {
            if (note == null) {
                Text("TAP TO CHOOSE A NOTE", style = TextStyle(color = ColorProvider(white), fontFamily = FontFamily.Monospace))
                return@Box
            }
            val open = Markdown.lines(note.text).count { it.kind == Markdown.Kind.CHECK && !it.checked }
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        note.title.uppercase(),
                        style = TextStyle(color = ColorProvider(white), fontSize = 16.sp, fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold),
                        maxLines = 1, modifier = GlanceModifier.defaultWeight()
                    )
                    if (open > 0) Text(
                        "$open",
                        style = TextStyle(color = ColorProvider(Color(0xFFFF4B3E)), fontSize = 16.sp,
                            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    )
                }
                Spacer(GlanceModifier.height(8.dp))
                NoteLines(context, note, Color(0xFFD8D6CF), Color(0xFF6F6E69), 13)
            }
        }
    }
}

/** The note's lines (after the title); checkbox lines can be ticked. */
@Composable
private fun NoteLines(context: Context, note: Note, ink: Color, faded: Color, size: Int) {
    val lines = Markdown.lines(note.text)
    val firstReal = lines.indexOfFirst { it.plain.isNotBlank() }
    val rows = lines.withIndex().filter { (i, l) -> i != firstReal && l.plain.isNotBlank() }
    LazyColumn(GlanceModifier.fillMaxSize()) {
        itemsIndexed(rows) { _, (i, l) ->
            val indent = (l.level * 12).dp
            when (l.kind) {
                Markdown.Kind.CHECK -> CheckBox(
                    checked = l.checked,
                    onCheckedChange = actionRunCallback<ToggleCheckAction>(actionParametersOf(KEY_NOTE to note.id, KEY_LINE to i)),
                    text = l.plain,
                    style = TextStyle(
                        color = ColorProvider(if (l.checked) faded else ink), fontSize = size.sp,
                        textDecoration = if (l.checked) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    colors = CheckboxDefaults.colors(checkedColor = ColorProvider(faded), uncheckedColor = ColorProvider(ink)),
                    maxLines = 2,
                    modifier = GlanceModifier.padding(start = indent)
                )
                else -> {
                    val mark = when (l.kind) {
                        Markdown.Kind.BULLET -> "•  "
                        Markdown.Kind.NUM -> "${l.num}.  "
                        else -> ""
                    }
                    Text(
                        mark + l.plain,
                        style = TextStyle(
                            color = ColorProvider(ink), fontSize = (if (l.heading > 0) size + 3 else size).sp,
                            fontWeight = if (l.heading > 0) FontWeight.Bold else FontWeight.Normal
                        ),
                        maxLines = 3,
                        modifier = GlanceModifier.fillMaxWidth().padding(start = indent, top = 2.dp, bottom = 2.dp)
                            .clickable(openNote(context, note.id))
                    )
                }
            }
        }
    }
}

class PaperWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PaperWidget()
}

class NothingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NothingWidget()
}
