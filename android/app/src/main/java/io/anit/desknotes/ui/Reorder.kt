package io.anit.desknotes.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Hold a note and drag it to arrange the list. */
class Reorder(
    private val list: LazyListState, private val scope: CoroutineScope, private val haptic: HapticFeedback,
    private val onDrop: (ids: List<String>, moved: String) -> Unit,
) {
    var dragging by mutableStateOf<String?>(null); private set
    /** The order while dragging (ids of the section being arranged). */
    var order by mutableStateOf<List<String>?>(null); private set
    private var shift by mutableFloatStateOf(0f)
    private var far = 0f

    /** The notes in the order to draw them. */
    fun <T> sorted(items: List<T>, id: (T) -> String): List<T> {
        val o = order ?: return items
        return if (items.any { id(it) == dragging }) items.sortedBy { o.indexOf(id(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } } else items
    }

    private fun move(dy: Float) {
        shift += dy; far += abs(dy)
        val seen = list.layoutInfo.visibleItemsInfo
        val me = seen.firstOrNull { it.key == dragging } ?: return
        val now = order ?: return
        val middle = me.offset + shift + me.size / 2
        val over = seen.firstOrNull { it.key != dragging && it.key in now && middle >= it.offset && middle < it.offset + it.size }
        if (over != null) {
            val from = now.indexOf(dragging!!); val to = now.indexOf(over.key as String)
            // only once the middle has passed the other note's middle, so sizes don't make it jump back
            val half = over.offset + over.size / 2
            if ((to > from && middle > half) || (to < from && middle < half)) {
                order = now.toMutableList().also { it.add(to, it.removeAt(from)) }
                shift += if (to > from) -over.size else over.size
            }
        }
        // near the top or bottom: scroll along
        val top = me.offset + shift; val end = top + me.size
        val pull = when {
            end > list.layoutInfo.viewportEndOffset - 40 && dy >= 0 -> 14f
            top < list.layoutInfo.viewportStartOffset + 40 && dy <= 0 -> -14f
            else -> 0f
        }
        if (pull != 0f) scope.launch { shift += list.scrollBy(pull) }
    }

    /** Put on each note: it follows the finger while it is dragged. */
    fun lift(id: String): Modifier =
        if (dragging == id) Modifier.zIndex(1f).graphicsLayer { translationY = shift; alpha = 0.92f } else Modifier

    /** Goes right after the note's own clickable, so holding isn't also a tap.
     *  [onHold] runs when it was held but not moved. */
    fun hold(id: String, ids: List<String>, enabled: Boolean = true, onHold: () -> Unit = {}): Modifier =
        Modifier.pointerInput(id, enabled, ids) {
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    far = 0f; shift = 0f
                    if (enabled) { order = ids; dragging = id }
                },
                onDrag = { change, d -> change.consume(); if (enabled) move(d.y) else far += abs(d.y) },
                onDragEnd = {
                    val o = order; val was = dragging
                    if (far < viewConfiguration.touchSlop) onHold()
                    else if (o != null && was != null && o != ids) onDrop(o, was)
                    dragging = null; order = null; shift = 0f
                },
                onDragCancel = { dragging = null; order = null; shift = 0f },
            )
        }
}
