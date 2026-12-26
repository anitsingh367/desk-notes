package io.anit.desknotes.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Hold a note and drag it to arrange the list. The held note stays under the
 * finger; the others slide out of its way.
 */
class Reorder(
    private val list: LazyListState, private val scope: CoroutineScope, private val haptic: HapticFeedback,
    private val onDrop: (ids: List<String>, moved: String) -> Unit,
) {
    var dragging by mutableStateOf<String?>(null); private set
    /** The order while dragging (ids of the section being arranged). */
    var order by mutableStateOf<List<String>?>(null); private set
    /** Where the held note's top edge is on screen. Only the finger moves it,
     *  so whatever the list does underneath, the note can't jump. */
    private var top by mutableFloatStateOf(0f)
    private var far = 0f
    private var edge: Job? = null       // scrolls while the note is held at the top or bottom
    private var settle: Job? = null     // the short glide into its place

    /** The notes in the order to draw them. */
    fun <T> sorted(items: List<T>, id: (T) -> String): List<T> {
        val o = order ?: return items
        return if (items.any { id(it) == dragging }) items.sortedBy { o.indexOf(id(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } } else items
    }

    private fun seen(id: Any?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    private fun start(id: String, ids: List<String>) {
        val me = seen(id) ?: return
        settle?.cancel()
        top = me.offset.toFloat(); order = ids; dragging = id
        edge = scope.launch {
            while (isActive) {
                withFrameNanos {}
                val pull = pull()
                // another scroll may take over for a moment: carry on after it
                if (pull != 0f) try { list.scrollBy(pull) } catch (e: CancellationException) { ensureActive() }
                swap()
            }
        }
    }

    /** How far to scroll now: only while there is a place to go to that way. */
    private fun pull(): Float {
        val me = seen(dragging) ?: return 0f
        val o = order ?: return 0f
        val info = list.layoutInfo
        val i = o.indexOf(dragging)
        val below = top + me.size - (info.viewportEndOffset - 40)
        val above = info.viewportStartOffset + 40 - top
        return when {
            below > 0 && (i < o.size - 1 || me.offset + me.size > info.viewportEndOffset) -> (below / 6).coerceIn(2f, 16f)
            above > 0 && (i > 0 || me.offset < info.viewportStartOffset) -> -(above / 6).coerceIn(2f, 16f)
            else -> 0f
        }
    }

    private fun move(dy: Float) { top += dy; far += abs(dy); swap() }

    /** Trades places with the note whose middle was passed. */
    private fun swap() {
        val now = order ?: return
        val me = seen(dragging) ?: return
        val from = now.indexOf(dragging)
        val rows = list.layoutInfo.visibleItemsInfo.filter { it.key in now }
        if (rows.map { now.indexOf(it.key) }.let { it != it.sorted() }) return   // the last trade isn't drawn yet
        // the held note's leading edge past another one's middle: that place is next
        val to = if (top > me.offset) rows.filter { it.offset > me.offset && top + me.size > it.offset + it.size / 2 }.maxOfOrNull { now.indexOf(it.key) }
                 else rows.filter { it.offset < me.offset && top < it.offset + it.size / 2 }.minOfOrNull { now.indexOf(it.key) }
        if (to == null || to == from) return
        // The list holds on to its first visible note, and would scroll along
        // when that one moves. It should hold on to the place instead.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = now.toMutableList().also { it.add(to, it.removeAt(from)) }
    }

    private fun drop(ids: List<String>) {
        edge?.cancel()
        val o = order; val id = dragging ?: return
        if (o != null && o != ids) onDrop(o, id)
        settle = scope.launch {
            val me = seen(id)
            if (me != null) Animatable(top).animateTo(me.offset.toFloat(), tween(140)) { top = value }
            dragging = null; order = null
        }
    }

    private fun stop() { edge?.cancel(); dragging = null; order = null }

    /** Put on each note: the held one follows the finger, the others glide. */
    fun lift(item: LazyItemScope, id: String): Modifier =
        if (dragging == id) Modifier.zIndex(1f).graphicsLayer {
            translationY = seen(id)?.let { top - it.offset } ?: 0f
            alpha = 0.92f
        } else with(item) { Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = if (dragging != null) tween(160) else null) }

    /** Goes right after the note's own clickable, so holding isn't also a tap.
     *  [onHold] runs when it was held but not moved. */
    fun hold(id: String, ids: List<String>, enabled: Boolean = true, onHold: () -> Unit = {}): Modifier =
        Modifier.pointerInput(id, enabled, ids) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    far = 0f
                    if (enabled) start(id, ids)
                },
                onDrag = { change, d -> change.consume(); if (enabled) move(d.y) else far += abs(d.y) },
                onDragEnd = {
                    if (far < viewConfiguration.touchSlop) { stop(); onHold() } else drop(ids)
                },
                onDragCancel = { if (settle?.isActive != true) stop() },
            )
        }
}
