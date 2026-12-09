package io.anit.desknotes.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.anit.desknotes.MainActivity
import io.anit.desknotes.data.NotesStore
import io.anit.desknotes.ui.DeskNotesTheme
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Keeps the edge tab, the drawer and pinned notes on screen over other apps. */
class EdgeService : LifecycleService(), SavedStateRegistryOwner {
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private lateinit var wm: WindowManager
    private var handle: View? = null
    private var drawer: ComposeView? = null
    private val pins = mutableMapOf<String, Pair<ComposeView, WindowManager.LayoutParams>>()

    override fun onCreate() {
        saved.performAttach()
        saved.performRestore(null)
        super.onCreate()
        NotesStore.init(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        goForeground()
        lifecycleScope.launch { NotesStore.notes.collect { refresh() } }
    }

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        refresh()
        return START_NOT_STICKY   // MainActivity and BootReceiver start it again when needed
    }

    override fun onDestroy() {
        handle?.let { runCatching { wm.removeView(it) } }
        drawer?.let { runCatching { wm.removeView(it) } }
        pins.values.forEach { runCatching { wm.removeView(it.first) } }
        pins.clear()
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("edge", "Edge drawer", NotificationManager.IMPORTANCE_MIN)
                    .apply { description = "Keeps the edge drawer and pinned notes on screen" }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, MainActivity.openIntent(this, null), PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, "edge")
            .setSmallIcon(io.anit.desknotes.R.drawable.ic_stat_note)
            .setContentTitle("Desk Notes is on your screen")
            .setContentText("Swipe the white tab on the right edge to open your notes")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, 1, n, type)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Shows or removes windows to match the edge setting and pinned notes. */
    private fun refresh() {
        if (!Edge.hasPermission(this)) { stopSelf(); return }
        val notes = NotesStore.notes.value
        if (Edge.isEnabled(this)) showHandle() else removeHandle()
        val pinned = notes.filter { it.pinned }.map { it.id }.toSet()
        (pins.keys - pinned).forEach { id -> pins.remove(id)?.let { runCatching { wm.removeView(it.first) } } }
        (pinned - pins.keys).forEach { id -> addPin(id) }
        if (!Edge.isEnabled(this) && pinned.isEmpty()) stopSelf()
    }

    fun compose(content: @Composable () -> Unit) = ComposeView(this).apply {
        setViewTreeLifecycleOwner(this@EdgeService)
        setViewTreeSavedStateRegistryOwner(this@EdgeService)
        setContent { DeskNotesTheme { content() } }
    }

    // ---------------------------------------------------------------- tab --
    @SuppressLint("ClickableViewAccessibility")
    private fun showHandle() {
        if (handle != null) return
        val bar = View(this).apply {
            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                setStroke(dp(1), 0xFF333333.toInt())
                cornerRadii = floatArrayOf(dp(4).toFloat(), dp(4).toFloat(), 0f, 0f, 0f, 0f, dp(4).toFloat(), dp(4).toFloat())
            }
        }
        val box = FrameLayout(this).apply {
            contentDescription = "Open Desk Notes drawer"
            addView(bar, FrameLayout.LayoutParams(dp(10), dp(120), Gravity.END or Gravity.CENTER_VERTICAL))
        }
        val prefs = getSharedPreferences("edge", 0)
        val lp = WindowManager.LayoutParams(
            dp(36), dp(150), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = prefs.getInt("handle_y", (resources.displayMetrics.heightPixels * 0.35).toInt())
        }
        // Swipe left (or tap) to open the drawer; drag up or down to move the tab.
        var downX = 0f; var downY = 0f; var startY = 0; var dragging = false; var opened = false
        box.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startY = lp.y; dragging = false; opened = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && !opened && dx < -dp(18) && abs(dx) > abs(dy)) {
                        opened = true
                        openDrawer()
                    } else if (!opened && (dragging || (abs(dy) > dp(16) && abs(dy) > abs(dx)))) {
                        dragging = true
                        lp.y = (startY + dy).toInt().coerceAtLeast(0)
                        wm.updateViewLayout(box, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) prefs.edit().putInt("handle_y", lp.y).apply()
                    else if (!opened) openDrawer()   // a tap opens it too
                }
            }
            true
        }
        wm.addView(box, lp)
        handle = box
    }

    private fun removeHandle() {
        handle?.let { runCatching { wm.removeView(it) } }
        handle = null
    }

    // ------------------------------------------------------------- drawer --
    /** Opens the drawer; with a note id it opens straight into editing it. */
    fun openDrawer(editId: String? = null) {
        if (drawer != null) closeDrawer()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE }
        lateinit var view: ComposeView
        view = compose {
            DrawerPanel(
                onClose = { closeDrawer() },
                onPin = { note -> Edge.togglePin(this, note) },
                startEditing = editId,
                onEditing = { on ->
                    // Typing needs the keyboard, so the drawer takes focus while a note is open.
                    val want = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                               else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    if (want != lp.flags) {
                        lp.flags = want
                        runCatching { wm.updateViewLayout(view, lp) }
                    }
                },
            )
        }
        wm.addView(view, lp)
        drawer = view
    }

    fun closeDrawer() {
        drawer?.let { runCatching { wm.removeView(it) } }
        drawer = null
    }

    // --------------------------------------------------------- pinned note --
    private fun addPin(id: String) {
        val note = NotesStore.get(id) ?: return
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (note.pinX >= 0) note.pinX else dp(40) + pins.size * dp(24)
            y = if (note.pinY >= 0) note.pinY else dp(160) + pins.size * dp(24)
        }
        lateinit var view: ComposeView
        val start = IntArray(2)
        view = compose {
            PinnedNote(
                noteId = id,
                onDragStart = { start[0] = lp.x; start[1] = lp.y },
                onDrag = { dx, dy ->
                    lp.x = (start[0] + dx.toInt()).coerceAtLeast(0)
                    lp.y = (start[1] + dy.toInt()).coerceAtLeast(0)
                    runCatching { wm.updateViewLayout(view, lp) }
                },
                onDragEnd = { NotesStore.update(id) { it.copy(pinX = lp.x, pinY = lp.y) } },
                onOpen = { openDrawer(id) },
                onUnpin = { NotesStore.update(id) { it.copy(pinned = false) } },
            )
        }
        wm.addView(view, lp)
        pins[id] = view to lp
    }
}
