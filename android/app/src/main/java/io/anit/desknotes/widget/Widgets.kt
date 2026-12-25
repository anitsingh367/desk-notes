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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.content.res.ResourcesCompat
import androidx.glance.color.ColorProvider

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

/** Shows or tucks away the finished points from the home screen. */
class ToggleDoneAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        NotesStore.init(context)
        val id = parameters[KEY_NOTE] ?: return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { NotesStore.toggleDoneOpen(id) }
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
            val labels by io.anit.desknotes.data.TaskAI.labels.collectAsState()   // titles use them
            val doneOpen by NotesStore.doneOpen.collectAsState()
            val written by io.anit.desknotes.data.Writer.version.collectAsState()
            @Suppress("UNUSED_VARIABLE") val redrawOn = listOf(settings, labels, doneOpen, written)
            val noteId = WidgetPrefs.noteId(context, widget)
            val note = notes.firstOrNull { it.id == noteId }
            Draw(context, widget, note)
        }
    }

    @Composable
    abstract fun Draw(context: Context, widget: Int, note: Note?)
}

// Nothing palette for widgets: follows the phone's light / dark setting.
private val W_BG = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF111111))
private val W_TEXT = ColorProvider(day = Color(0xFF1A1A1A), night = Color(0xFFE8E8E8))
private val W_DISPLAY = ColorProvider(day = Color(0xFF000000), night = Color(0xFFFFFFFF))
private val W_MUTED = ColorProvider(day = Color(0xFF666666), night = Color(0xFF999999))
private val W_FADED = ColorProvider(day = Color(0xFF999999), night = Color(0xFF666666))
private val W_RED = ColorProvider(day = Color(0xFFD71921), night = Color(0xFFD71921))

private fun labelStyle(color: ColorProvider = W_MUTED) =
    TextStyle(color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace)

private fun counts(note: Note): Pair<Int, Int> {
    val checks = Markdown.lines(note.text).filter { it.kind == Markdown.Kind.CHECK }
    return checks.count { it.checked } to checks.size
}

/** Widgets can't load fonts, so the dotted number is drawn into a picture
 *  with the Doto font (white; tinted to fit light or dark). */
private fun dotNumber(context: Context, text: String, heightDp: Int): Bitmap {
    val px = heightDp * context.resources.displayMetrics.density
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.doto)
        textSize = px * 1.25f
        color = android.graphics.Color.WHITE
    }
    val bounds = Rect()
    paint.getTextBounds(text, 0, text.length, bounds)
    val w = maxOf(1, bounds.width() + 4)
    val h = maxOf(1, bounds.height() + 4)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(bmp).drawText(text, -bounds.left + 2f, -bounds.top + 2f, paint)
    return bmp
}

/** The note widget: a flat tile with the note's tick boxes. */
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
            Box(GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(W_BG)) {
                if (note == null) {
                    Box(GlanceModifier.fillMaxSize().clickable(configure(context, widget)), contentAlignment = Alignment.Center) {
                        Text("TAP TO CHOOSE A NOTE", style = labelStyle())
                    }
                    return@Box
                }
                val (done, total) = counts(note)
                Column(GlanceModifier.fillMaxSize().padding(start = 18.dp, end = 14.dp, top = 16.dp, bottom = 8.dp)) {
                    Row(GlanceModifier.fillMaxWidth().clickable(openNote(context, note.id)),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(note.header.uppercase(), style = labelStyle(), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                        if (total > 0) Text("$done/$total", style = labelStyle())
                    }
                    Spacer(GlanceModifier.height(6.dp))
                    NoteLines(context, note, 14)
                }
            }
        }
    }
}

/** The counter widget: a big dotted number of open tasks. */
class NothingWidget : NoteWidget() {
    @Composable
    override fun Draw(context: Context, widget: Int, note: Note?) {
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(W_BG).padding(18.dp)
                .clickable(if (note == null) configure(context, widget) else openNote(context, note.id))
        ) {
            if (note == null) {
                Text("TAP TO CHOOSE A NOTE", style = labelStyle())
                return@Box
            }
            val (done, total) = counts(note)
            val open = total - done
            Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(note.header.uppercase(), style = labelStyle(), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                    if (open > 0) Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(W_RED)) {}
                }
                Spacer(GlanceModifier.defaultWeight())
                Image(
                    ImageProvider(dotNumber(context, open.toString(), 56)),
                    contentDescription = "$open open tasks",
                    colorFilter = ColorFilter.tint(W_DISPLAY),
                    modifier = GlanceModifier.height(56.dp),
                )
                Spacer(GlanceModifier.height(6.dp))
                Text(if (total == 0) "NO TASKS" else if (open == 1) "OPEN TASK" else "OPEN TASKS", style = labelStyle())
            }
        }
    }
}

/** The note's lines (after the title); tick boxes can be ticked. */
@Composable
private fun NoteLines(context: Context, note: Note, size: Int) {
    val lines = Markdown.lines(note.text)
    val title = note.header
    val titleLine = lines.indexOfFirst { it.plain.trim() == title }
    val fin = io.anit.desknotes.data.Brief.finished(note.text)
    val open = note.id in NotesStore.doneOpen.value
    val rows = lines.withIndex().filter { (i, l) -> i != titleLine && l.plain.isNotBlank() && (open || i !in fin.hidden) }
    LazyColumn(GlanceModifier.fillMaxSize()) {
        if (fin.count > 0) item {
            Text((if (open) "▾ " else "▸ ") + "DONE " + fin.count.toString().padStart(2, '0'), style = labelStyle(),
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 6.dp)
                    .clickable(actionRunCallback<ToggleDoneAction>(actionParametersOf(KEY_NOTE to note.id))))
        }
        itemsIndexed(rows) { _, (i, l) ->
            val indent = (l.level * 12).dp
            when (l.kind) {
                Markdown.Kind.CHECK -> CheckBox(
                    checked = l.checked,
                    onCheckedChange = actionRunCallback<ToggleCheckAction>(actionParametersOf(KEY_NOTE to note.id, KEY_LINE to i)),
                    text = l.plain,
                    style = TextStyle(
                        color = if (l.checked) W_FADED else W_TEXT, fontSize = size.sp,
                        textDecoration = if (l.checked) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    colors = CheckboxDefaults.colors(checkedColor = W_DISPLAY, uncheckedColor = W_MUTED),
                    maxLines = 2,
                    modifier = GlanceModifier.padding(start = indent)
                )
                else -> {
                    val mark = when (l.kind) {
                        Markdown.Kind.BULLET -> io.anit.desknotes.ui.bulletFor(l.level) + "  "
                        Markdown.Kind.NUM -> "${l.num}.  "
                        else -> ""
                    }
                    Text(
                        mark + l.plain,
                        style = TextStyle(
                            color = if (l.heading > 0) W_DISPLAY else W_TEXT,
                            fontSize = (if (l.heading > 0) size + 3 else size).sp,
                            fontWeight = if (l.heading > 0) FontWeight.Medium else FontWeight.Normal
                        ),
                        maxLines = 3,
                        modifier = GlanceModifier.fillMaxWidth().padding(start = indent, top = 3.dp, bottom = 3.dp)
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
