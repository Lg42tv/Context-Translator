package app.contexttranslator

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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

/** Where the chips go when they are laid out left to right and wrapped to a new line: the places and the total height. */
private fun flowPlaces(order: List<String>, sizes: Map<String, IntSize>, width: Int, gap: Int): Pair<Map<String, IntOffset>, Int> {
    val out = HashMap<String, IntOffset>()
    var x = 0
    var y = 0
    var rowH = 0
    for (id in order) {
        val s = sizes[id] ?: continue
        if (x > 0 && x + s.width > width) {
            x = 0
            y += rowH
            rowH = 0
        }
        out[id] = IntOffset(x, y)
        x += s.width + gap
        rowH = maxOf(rowH, s.height)
    }
    return out to (y + rowH)
}

/**
 * A row of filter chips that wraps onto further lines, and that can be rearranged like the icons of a home screen:
 * a long press lifts a chip (it grows, gets a shadow and a short vibration), it follows the finger, the other chips
 * slide out of the way with a spring while it passes over them, and on release it settles into its place. A short tap
 * still toggles the chip. [onReorder] gets the final order when the chip is let go.
 *
 * The chips are laid out here, not by FlowRow: their sizes are measured once ([flowPlaces] puts them in rows), and every
 * chip is moved to its place with an animated offset, which is what makes the sliding possible.
 *
 * The touches are read by the container on the Initial pass, like the section drag in ResultSections.kt: a tap or a
 * scroll before the long-press time is left to the chip / the list; after it every change is consumed.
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
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.roundToPx() }
    val sizes = remember { mutableStateMapOf<String, IntSize>() }
    var width by remember { mutableIntStateOf(0) }
    var live by remember { mutableStateOf(order) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    val lastMove = remember { LongArray(1) }
    val currentReorder by rememberUpdatedState(onReorder)
    val currentOrder by rememberUpdatedState(order)
    LaunchedEffect(order) { if (dragId == null) live = order }

    val ready = width > 0 && live.all { it in sizes }
    val laid = if (ready) flowPlaces(live, sizes, width, gap) else null
    val places = laid?.first ?: emptyMap()
    val contentH = laid?.second ?: with(density) { 96.dp.roundToPx() }
    val placesNow by rememberUpdatedState(places)

    fun rectOf(id: String): Rect? {
        val o = placesNow[id] ?: return null
        val sz = sizes[id] ?: return null
        return Rect(o.x.toFloat(), o.y.toFloat(), (o.x + sz.width).toFloat(), (o.y + sz.height).toFloat())
    }

    // The finger is over the middle of another chip: the dragged chip takes that chip's place and the rest move over.
    // The edges of a chip do not count and a move is followed by a short pause, so two chips cannot swap back and forth.
    fun tryReorder(dragged: String, p: Offset) {
        val now = System.currentTimeMillis()
        if (now - lastMove[0] < 180) return
        val target = live.firstOrNull { id ->
            if (id == dragged) return@firstOrNull false
            val r = rectOf(id) ?: return@firstOrNull false
            val inset = r.width * 0.25f
            Rect(r.left + inset, r.top, r.right - inset, r.bottom).contains(p)
        } ?: return
        val list = live.toMutableList()
        val to = list.indexOf(target)
        list.remove(dragged)
        list.add(to, dragged)
        live = list
        lastMove[0] = now
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .onSizeChanged { width = it.width }
            .height(with(density) { contentH.toDp() })
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val first = live.firstOrNull { rectOf(it)?.contains(down.position) == true } ?: return@awaitEachGesture
                    val slop = viewConfiguration.touchSlop * 1.5f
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
                    val start = rectOf(first) ?: return@awaitEachGesture
                    grab = down.position - start.topLeft
                    finger = down.position
                    lastMove[0] = 0L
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
                        if (live != currentOrder) currentReorder(live)
                    }
                }
            },
    ) {
        live.forEach { id ->
            key(id) {
                val dragging = dragId == id
                val target = if (dragging) {
                    IntOffset((finger.x - grab.x).roundToInt(), (finger.y - grab.y).roundToInt())
                } else {
                    places[id] ?: IntOffset.Zero
                }
                // The dragged chip sticks to the finger; every other chip (and this one after it is let go) springs to its place.
                val pos by animateIntOffsetAsState(
                    target,
                    if (dragging) snap<IntOffset>() else spring<IntOffset>(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow),
                    label = "chipPlace",
                )
                val lift by animateFloatAsState(
                    if (dragging) 1f else 0f,
                    spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
                    label = "chipLift",
                )
                val shadow = with(density) { 10.dp.toPx() }
                Box(
                    Modifier
                        .onSizeChanged { sizes[id] = it }
                        .offset { pos }
                        .zIndex(if (dragging || lift > 0.01f) 1f else 0f)
                        .alpha(if (ready) 1f else 0f)
                        .graphicsLayer {
                            scaleX = 1f + 0.14f * lift
                            scaleY = 1f + 0.14f * lift
                            shadowElevation = shadow * lift
                            shape = RoundedCornerShape(10.dp)
                            clip = false
                        },
                ) {
                    FilterChip(selected = id in selected, onClick = { onToggle(id) }, label = { Text(label(id)) })
                }
            }
        }
    }
}
