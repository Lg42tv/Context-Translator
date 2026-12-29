@file:OptIn(ExperimentalLayoutApi::class)

package app.contexttranslator

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * The saved chip order [saved] (ids joined by commas) made valid for [ids]: unknown ids dropped, every id once, and
 * the ids the saved text does not mention at the end in their default order.
 */
fun sanitizeChipOrder(saved: String, ids: List<String>): List<String> {
    val kept = saved.split(",").filter { it in ids }.distinct()
    return kept + ids.filter { it !in kept }
}

/**
 * A row of filter chips that wraps onto further lines instead of scrolling sideways. A long press on a chip lifts it
 * (a copy follows the finger, its place stays empty) and moving it over another chip puts it in that chip's place;
 * [onReorder] gets the new order. A short tap still toggles the chip.
 *
 * The touches are read on the Initial pass by the container, like the section drag in ResultSections.kt: a tap or a
 * scroll before the long-press time is left alone (the chip or the list handles it), and after it every change is
 * consumed, so the chip does not toggle and the list does not scroll while a chip is dragged.
 */
@Composable
internal fun ReorderableChips(
    order: List<String>,
    selected: Set<String>,
    label: @Composable (String) -> String,
    onToggle: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val bounds = remember { HashMap<String, Rect>() }
    val blocked = remember { arrayOfNulls<Rect>(1) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    val currentOrder by rememberUpdatedState(order)
    val currentReorder by rememberUpdatedState(onReorder)

    fun chipAt(p: Offset, except: String?): String? =
        currentOrder.firstOrNull { it != except && bounds[it]?.contains(p) == true }

    // The finger is over another chip: the dragged chip takes that chip's place in the order. After a move the
    // layout changes on the next frame, so nothing more happens until the dragged chip's own place has moved.
    fun tryReorder(dragged: String, p: Offset) {
        val slot = bounds[dragged]
        if (slot != null && slot == blocked[0]) return
        blocked[0] = null
        if (slot != null && slot.contains(p)) return
        val target = chipAt(p, dragged) ?: return
        val list = currentOrder.toMutableList()
        val to = list.indexOf(target)
        list.remove(dragged)
        list.add(to, dragged)
        blocked[0] = slot
        currentReorder(list)
    }

    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val first = chipAt(down.position, null) ?: return@awaitEachGesture
                    val slop = viewConfiguration.touchSlop
                    // 0 = held long enough, 1 = released or moved first (a tap or a scroll: not ours)
                    var outcome = 0
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (outcome == 0) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val c = event.changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed) {
                                outcome = 1
                            } else if ((c.position - down.position).getDistance() > slop) {
                                outcome = 1
                            }
                        }
                    }
                    if (outcome != 0) return@awaitEachGesture
                    val start = bounds[first] ?: return@awaitEachGesture
                    grab = down.position - start.topLeft
                    finger = down.position
                    blocked[0] = null
                    dragId = first
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            finger = c.position
                            tryReorder(first, c.position)
                        }
                    } finally {
                        dragId = null
                        blocked[0] = null
                    }
                }
            },
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            order.forEach { id ->
                key(id) {
                    Box(
                        Modifier
                            .onGloballyPositioned { bounds[id] = it.boundsInParent() }
                            .alpha(if (dragId == id) 0f else 1f),
                    ) {
                        FilterChip(selected = id in selected, onClick = { onToggle(id) }, label = { Text(label(id)) })
                    }
                }
            }
        }
        val d = dragId
        if (d != null) {
            Box(
                Modifier
                    .offset { IntOffset((finger.x - grab.x).roundToInt(), (finger.y - grab.y).roundToInt()) }
                    .zIndex(1f)
                    .graphicsLayer {
                        scaleX = 1.06f
                        scaleY = 1.06f
                    },
            ) {
                FilterChip(selected = d in selected, onClick = {}, label = { Text(label(d)) })
            }
        }
    }
}
