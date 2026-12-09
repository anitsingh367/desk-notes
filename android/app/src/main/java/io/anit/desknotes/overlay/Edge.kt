package io.anit.desknotes.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import io.anit.desknotes.data.Note
import io.anit.desknotes.data.NotesStore

/** Switches for the edge drawer and pinned notes, and the permission they need
 *  ("Display over other apps"). */
object Edge {
    private const val PREFS = "edge"

    fun isEnabled(ctx: Context) = ctx.getSharedPreferences(PREFS, 0).getBoolean("enabled", false)

    private fun setEnabled(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean("enabled", on).apply()

    fun hasPermission(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun askPermission(ctx: Context) {
        Toast.makeText(ctx, "Allow Desk Notes to display over other apps", Toast.LENGTH_LONG).show()
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Turns the edge drawer on or off. Returns the new state. */
    fun toggle(ctx: Context): Boolean {
        val on = !isEnabled(ctx)
        setEnabled(ctx, on)
        if (on && !hasPermission(ctx)) askPermission(ctx)
        ensureRunning(ctx)
        return on
    }

    fun togglePin(ctx: Context, note: Note) {
        if (!note.pinned && !hasPermission(ctx)) askPermission(ctx)
        NotesStore.update(note.id) { it.copy(pinned = !it.pinned) }
        ensureRunning(ctx)
    }

    /** Starts the overlay service when something should be on screen, stops it otherwise. */
    fun ensureRunning(ctx: Context) {
        val needed = isEnabled(ctx) || NotesStore.notes.value.any { it.pinned }
        val intent = Intent(ctx, EdgeService::class.java)
        if (needed && hasPermission(ctx)) {
            runCatching { ContextCompat.startForegroundService(ctx, intent) }
        } else {
            ctx.stopService(intent)
        }
    }
}
