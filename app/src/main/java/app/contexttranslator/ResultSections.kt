@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.contexttranslator

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/** The result of a search: a pinned word header and the sections below it. */
@Composable
fun Results(vm: MainViewModel, r: SearchResult) {
    Column(Modifier.fillMaxSize()) {
        WordHeader(vm)
        val full = r.fullText
        if (full != null) FullTextResult(vm, full) else SectionsColumn(vm, r)
    }
}

/** Text of more than 9 words: just the translation of the whole text (no sections). Long press copies it. */
@Composable
private fun FullTextResult(vm: MainViewModel, text: String) {
    val copy = rememberCopier()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.section_translation),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    SpeakButton { vm.speak(text, vm.resultTrg) }
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { copy(text) }),
                )
            }
        }
    }
}

@Composable
private fun WordHeader(vm: MainViewModel) {
    val copy = rememberCopier()
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                vm.resultQuery,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { copy(vm.resultQuery) }),
            )
        }
        if (vm.resultSrc.code == "en" && vm.onlineVoice) {
            // Like the site: separate American and British pronunciation buttons. (They only make
            // sense with the online voices; the phone's voice gets a single button.)
            AccentButton("US") { vm.speak(vm.resultQuery, vm.resultSrc, ACCENT_US) }
            Spacer(Modifier.size(6.dp))
            AccentButton("UK") { vm.speak(vm.resultQuery, vm.resultSrc, ACCENT_UK) }
        } else {
            SpeakButton { vm.speak(vm.resultQuery, vm.resultSrc) }
        }
    }
}

/** One line of a transcription card: what is shown, and what a long press copies. */
private class TsLine(val shown: String, val copy: String)

private class TsCard(val title: String, val lines: List<TsLine>)

/** The transcription cards for the sources that are switched on in Settings (nothing is shown for the others). */
private fun transcriptionCards(ctx: Context, vm: MainViewModel, r: SearchResult): List<TsCard> {
    val out = mutableListOf<TsCard>()
    val english = vm.resultSrc.code == "en"
    if (TS_MW in vm.transcriptions && english) {
        val e = vm.mwError
        if (e != null) {
            out += TsCard(transcriptionTitle(TS_MW), listOf(TsLine(ctx.getString(R.string.unavailable, e), ctx.getString(R.string.unavailable, e))))
        } else if (vm.mwTranscriptions.isNotEmpty()) {
            val t = vm.mwTranscriptions.joinToString(" \u00B7 ")
            out += TsCard(transcriptionTitle(TS_MW), listOf(TsLine(t, t)))
        }
    }
    if (TS_CAMBRIDGE in vm.transcriptions && english) {
        val e = vm.cambridgeError
        if (e != null) {
            out += TsCard(transcriptionTitle(TS_CAMBRIDGE), listOf(TsLine(ctx.getString(R.string.unavailable, e), ctx.getString(R.string.unavailable, e))))
        } else if (vm.cambridgeIpas.isNotEmpty()) {
            out += TsCard(
                transcriptionTitle(TS_CAMBRIDGE),
                vm.cambridgeIpas.map { TsLine((it.label?.let { l -> "$l  " } ?: "") + it.text, it.text) },
            )
        }
    }
    if (TS_REVERSO in vm.transcriptions && r.ipas.isNotEmpty()) {
        out += TsCard(
            transcriptionTitle(TS_REVERSO),
            // US/UK labels only make sense for English; other languages show the plain transcription.
            r.ipas.map { TsLine((it.label?.takeIf { english }?.let { l -> "$l  " } ?: "") + it.text, it.text) },
        )
    }
    return out
}

/** The content of the Transcription section: one card per source. Long press copies a line. */
@Composable
private fun TranscriptionCards(cards: List<TsCard>) {
    val copy = rememberCopier()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cards.forEach { c ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        c.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    c.lines.forEach { l ->
                        Text(
                            l.shown,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(onClick = {}, onLongClick = { copy(l.copy) }),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The sections, in the saved order. Press and hold a section header to drag it up or down.
 * While it is dragged the section is collapsed; it returns to its saved state when dropped.
 *
 * Gestures are handled on the (non-moving) container: a quick tap on a header expands or
 * collapses the section, a long press starts the drag. Heights are measured so that no
 * scroll position or item list library is needed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionsColumn(vm: MainViewModel, r: SearchResult) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scroll = rememberScrollState()
    val spacingPx = with(density) { 10.dp.toPx() }
    val topPadPx = with(density) { 16.dp.toPx() }
    val edgePx = with(density) { 72.dp.toPx() }
    val maxSpeedPx = with(density) { 14.dp.toPx() }

    val syn = vm.synonyms
    val cards = transcriptionCards(LocalContext.current, vm, r)
    val present = buildSet<String> {
        if (cards.isNotEmpty()) add("transcription")
        if (r.translations.isNotEmpty()) add("translation")
        if (syn != null && syn.synonyms.isNotEmpty()) add("synonyms")
        if (syn != null && syn.antonyms.isNotEmpty()) add("antonyms")
        if (r.images.isNotEmpty()) add("images")
        if (r.examples.isNotEmpty()) add("examples")
        if (r.expressions.isNotEmpty()) add("expressions")
    }
    val presentState = rememberUpdatedState(present)

    // The first section starts right below the top padding of the scrolling column.
    fun baseTop(): Float = topPadPx

    val sizes = remember { HashMap<String, Int>() }
    val headerHeights = remember { HashMap<String, Int>() }
    var viewportH by remember { mutableStateOf(0) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var fingerY by remember { mutableStateOf(0f) }      // finger position inside the viewport
    var fingerInItem by remember { mutableStateOf(0f) } // finger offset from the top of the dragged header
    var posFilter by rememberSaveable(r) { mutableStateOf(-1) } // -1 = all

    fun visibleIds(): List<String> = vm.sectionOrder.filter { it in presentState.value }

    // While dragging, every section is shown collapsed, so its height is just its header.
    fun sizeOf(id: String): Float =
        if (dragKey != null) (headerHeights[id] ?: sizes[id] ?: 0).toFloat() else (sizes[id] ?: 0).toFloat()

    // Top of the dragged section in content coordinates: it always stays under the finger.
    fun dragTop(): Float = fingerY + scroll.value - fingerInItem

    fun topOf(ids: List<String>, index: Int): Float {
        var t = baseTop()
        for (k in 0 until index) t += sizeOf(ids[k]) + spacingPx
        return t
    }

    fun headerHit(viewportY: Float): String? {
        val contentY = viewportY + scroll.value
        var top = baseTop()
        for (id in visibleIds()) {
            val headerH = (headerHeights[id] ?: 0).toFloat()
            if (contentY >= top && contentY < top + headerH) return id
            top += sizeOf(id) + spacingPx
        }
        return null
    }

    fun startDrag(viewportY: Float): Boolean {
        val id = headerHit(viewportY) ?: return false
        val ids = visibleIds()
        val top = topOf(ids, ids.indexOf(id))
        fingerY = viewportY
        fingerInItem = viewportY + scroll.value - top
        dragKey = id
        return true
    }

    // Swap with a neighbour once the dragged section's middle passes the neighbour's middle.
    fun rebalance() {
        val key = dragKey ?: return
        var guard = 0
        while (guard < 8) {
            guard++
            val ids = visibleIds()
            val idx = ids.indexOf(key)
            if (idx < 0) return
            val mid = dragTop() + sizeOf(key) / 2f
            if (idx < ids.lastIndex) {
                val next = ids[idx + 1]
                if (mid > topOf(ids, idx + 1) + sizeOf(next) / 2f) {
                    vm.swapSections(key, next)
                    continue
                }
            }
            if (idx > 0) {
                val prev = ids[idx - 1]
                if (mid < topOf(ids, idx - 1) + sizeOf(prev) / 2f) {
                    vm.swapSections(key, prev)
                    continue
                }
            }
            return
        }
    }

    // Scroll the page while the finger is near the top or bottom edge during a drag.
    LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        while (true) {
            val y = fingerY
            val speed = when {
                y < edgePx -> -maxSpeedPx * ((edgePx - y) / edgePx).coerceIn(0f, 1f)
                y > viewportH - edgePx -> maxSpeedPx * ((y - (viewportH - edgePx)) / edgePx).coerceIn(0f, 1f)
                else -> 0f
            }
            if (speed != 0f) {
                val consumed = scroll.scrollBy(speed)
                if (consumed != 0f) rebalance()
            }
            delay(16)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .onSizeChanged { viewportH = it.height }
            .pointerInput(Unit) {
                // Everything is read on the Initial pass: this container is the parent of the scroll
                // view, so it sees each touch first and the scroll view cannot steal it.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val slop = viewConfiguration.touchSlop
                    // 0 = held long enough, 1 = released (a tap), 2 = finger moved (a scroll)
                    var outcome = 0
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (outcome == 0) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val c = event.changes.firstOrNull { it.id == down.id }
                            if (c == null) {
                                outcome = 2
                            } else if (!c.pressed) {
                                outcome = 1
                            } else if ((c.position - down.position).getDistance() > slop) {
                                outcome = 2
                            }
                        }
                    }
                    if (outcome == 1) {
                        // Released before the long-press time: a tap on a header toggles the section.
                        val id = headerHit(down.position.y)
                        if (id != null) vm.toggleSection(id)
                        return@awaitEachGesture
                    }
                    if (outcome == 2) return@awaitEachGesture
                    if (!startDrag(down.position.y)) return@awaitEachGesture
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val c = event.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            fingerY = c.position.y
                            rebalance()
                        }
                    } finally {
                        dragKey = null
                    }
                }
            }
            .verticalScroll(scroll, enabled = dragKey == null)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        visibleIds().forEach { id ->
            key(id) {
                val dragged = dragKey == id
                // While any section is dragged all are collapsed; on drop the saved open states return.
                val expanded = vm.isSectionOpen(id) && dragKey == null
                val count: Int? = when (id) {
                    "synonyms" -> syn?.synonyms?.sumOf { it.words.size }
                    "antonyms" -> syn?.antonyms?.sumOf { it.words.size }
                    "images" -> r.images.size
                    "examples" -> r.examples.size
                    "expressions" -> r.expressions.size
                    else -> null
                }
                SectionFrame(
                    title = sectionTitle(id).let { if (it != 0) stringResource(it) else id },
                    count = count,
                    expanded = expanded,
                    dragged = dragged,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { sizes[id] = it.height }
                        .zIndex(if (dragged) 1f else 0f)
                        .graphicsLayer {
                            if (dragged) {
                                val ids = visibleIds()
                                translationY = dragTop() - topOf(ids, ids.indexOf(id))
                                scaleX = 1.02f
                                scaleY = 1.02f
                            }
                        },
                    onHeaderSize = { headerHeights[id] = it },
                ) {
                    when (id) {
                        "transcription" -> TranscriptionCards(cards)
                        "translation" -> SectionCard { TranslationContent(vm, r, posFilter) { posFilter = it } }
                        "synonyms" -> SectionCard { WordGroupsContent(syn?.synonyms.orEmpty()) { vm.openExpression(it) } }
                        "antonyms" -> SectionCard { WordGroupsContent(syn?.antonyms.orEmpty()) { vm.openExpression(it) } }
                        "images" -> SectionCard { ImagesContent(r.images) }
                        "examples" -> ExamplesContent(vm, r)
                        "expressions" -> ExpressionsContent(vm, r)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionFrame(
    title: String,
    count: Int?,
    expanded: Boolean,
    dragged: Boolean,
    modifier: Modifier,
    onHeaderSize: (Int) -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { onHeaderSize(it.height) }
                .background(
                    if (dragged) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (count != null) "$title ($count)" else title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            // The "grip" shows that a section can be pressed, held and dragged.
            Icon(
                Icons.Default.Menu,
                contentDescription = stringResource(R.string.drag_to_reorder),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(12.dp))
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = if (expanded) stringResource(R.string.collapse) else stringResource(R.string.expand),
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

/** The same background card the example sentences use, around a whole section. */
@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) { content() }
    }
}

// ------------------------------------------------------------------------------------------
// Section contents
// ------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslationContent(vm: MainViewModel, r: SearchResult, posFilter: Int, onPosFilter: (Int) -> Unit) {
    val posByIndex = r.posFilters.associateBy { it.index }
    val shown = if (posFilter < 0) r.translations else r.translations.filter { posFilter in it.posIndexes }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Colored Noun / Verb / Adjective ... filters (tap to filter, tap again to clear)
        if (r.posFilters.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                r.posFilters.forEach { f ->
                    ColorChip(
                        label = f.label,
                        colors = listOf(posColor(f.key)),
                        selected = posFilter == f.index,
                        onClick = { onPosFilter(if (posFilter == f.index) -1 else f.index) },
                    )
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            shown.forEach { t ->
                val keys = t.posIndexes.mapNotNull { posByIndex[it]?.key }
                val label = (t.article?.let { "$it " } ?: "") + t.term
                ColorChip(
                    label = label,
                    colors = posColors(keys),
                    onClick = { vm.openTranslation(t.term) },
                )
            }
        }
    }
}

/** Synonyms or antonyms, grouped by part of speech. Tapping a word searches it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordGroupsContent(groups: List<WordGroup>, onWord: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { g ->
            val posKey = g.pos.lowercase()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (g.pos.isNotBlank()) {
                    Text(
                        g.pos.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    g.words.forEach { w ->
                        ColorChip(
                            label = w.word,
                            colors = listOf(posColor(posKey)),
                            onClick = { onWord(w.word) },
                        )
                    }
                }
            }
        }
    }
}

/** The pictures are only downloaded while this section is expanded (it is not composed otherwise). */
@Composable
private fun ImagesContent(images: List<ImageItem>) {
    val copy = rememberCopier()
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        images.forEach { img ->
            Column(
                Modifier
                    .width(168.dp)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            copy(
                                listOfNotNull(
                                    img.caption.takeIf { it.isNotBlank() },
                                    img.definition?.takeIf { it.isNotBlank() },
                                    img.translations.joinToString(" \u00B7 ").takeIf { it.isNotBlank() },
                                ).joinToString("\n")
                            )
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RemoteImage(
                    url = img.url,
                    contentDescription = img.definition ?: img.caption,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(118.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                if (img.caption.isNotBlank()) {
                    Text(
                        img.caption,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!img.definition.isNullOrBlank()) {
                    Text(
                        img.definition,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (img.translations.isNotEmpty()) {
                    Text(
                        img.translations.joinToString(" \u00B7 "),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamplesContent(vm: MainViewModel, r: SearchResult) {
    val copy = rememberCopier()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        r.examples.forEach { ex ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            ex.src.toAnnotated(),
                            Modifier
                                .weight(1f)
                                .combinedClickable(onClick = {}, onLongClick = { copy(ex.src.plain()) })
                                .padding(top = 6.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        SpeakButton { vm.speak(ex.src.plain(), vm.resultSrc) }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            ex.trg.toAnnotated(),
                            Modifier
                                .weight(1f)
                                .combinedClickable(onClick = {}, onLongClick = { copy(ex.trg.plain()) })
                                .padding(top = 6.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        SpeakButton { vm.speak(ex.trg.plain(), vm.resultTrg) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressionsContent(vm: MainViewModel, r: SearchResult) {
    val copy = rememberCopier()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        r.expressions.forEach { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { vm.openExpression(e.phrase) },
                            onLongClick = { copy(listOfNotNull(e.phrase, e.translation, e.example).joinToString("\n")) },
                        )
                        .padding(12.dp)
                ) {
                    Text(e.phrase, fontWeight = FontWeight.Medium)
                    Text(e.translation, color = MaterialTheme.colorScheme.primary)
                    e.example?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
