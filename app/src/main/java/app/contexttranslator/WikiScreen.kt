@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.contexttranslator

import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The Wikipedia tab: two language boxes (source -> target, one way), a search box, then the articles
 * that match. Tap the one you meant to get its title in the target language.
 */
@Composable
fun WikiContent(vm: MainViewModel) {
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { vm.ensureWikiLanguages() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    WikiLangButton(vm.wikiSrc, vm.wikiLangs, null, { vm.updateWikiSrc(it) }, Modifier.weight(1f))
                    IconButton(onClick = vm::swapWiki, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
                    }
                    WikiLangButton(vm.wikiTrg, vm.wikiLangs, vm.wikiSrc, { vm.updateWikiTrg(it) }, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = vm.wikiQuery,
                onValueChange = { vm.typeWikiQuery(it) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                minLines = 3,
                maxLines = 6,
                placeholder = { Text(stringResource(R.string.wiki_search_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    vm.wikiSearch()
                }),
                trailingIcon = {
                    Row(
                        Modifier.padding(end = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (vm.wikiQuery.isNotEmpty()) {
                            IconButton(onClick = vm::wikiClear, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.Close, stringResource(R.string.clear))
                            }
                        }
                        FilledIconButton(
                            onClick = {
                                focus.clearFocus()
                                vm.wikiSearch()
                            },
                            modifier = Modifier.size(48.dp),
                        ) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                    }
                },
            )
        }

        if (vm.wikiLoading) LinearProgressIndicator(Modifier.fillMaxWidth())

        val err = vm.wikiError
        val res = vm.wikiResult
        val list = vm.wikiCandidates
        val data = vm.wikiDataCandidates
        // Choosing an article shows its card at the top of this list: scroll up to it.
        val scroll = rememberScrollState()
        LaunchedEffect(res) { if (res != null) scroll.animateScrollTo(0) }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (err != null) {
                Text(stringResource(R.string.error_with_message, err), color = MaterialTheme.colorScheme.error)
            }
            if (res != null) WikiResultCard(vm, res)
            if (list != null) {
                if (list.isEmpty() && data.isEmpty()) {
                    Text(stringResource(R.string.no_articles), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (list.isNotEmpty()) {
                    Text(
                        if (res == null) stringResource(R.string.which_article) else stringResource(R.string.other_matches),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    list.forEach { c ->
                        WikiCandidateCard(
                            c = c,
                            selected = res != null && c.isResult(res),
                            onClick = {
                                focus.clearFocus()
                                vm.wikiPick(c)
                            },
                        )
                    }
                }
                if (data.isNotEmpty()) {
                    // Wikidata items sit below the Wikipedia matches, separated by a divider.
                    if (list.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        stringResource(R.string.from_wikidata),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    data.forEach { c ->
                        WikiCandidateCard(
                            c = c,
                            selected = res != null && c.isResult(res),
                            onClick = {
                                focus.clearFocus()
                                vm.wikiPick(c)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WikiCandidateCard(c: WikiCandidate, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(c.trgTitle ?: c.title, style = MaterialTheme.typography.titleMedium)
            if (c.trgTitle != null && c.trgTitle != c.title) {
                Text(
                    c.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val d = c.description
            if (d != null) {
                Text(
                    d,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WikiResultCard(vm: MainViewModel, r: WikiResult) {
    val copy = rememberCopier()
    val trgName = vm.langName(vm.wikiResultTrg)
    val srcName = vm.langName(vm.wikiResultSrc)
    val shown = r.trgTitle ?: r.trgLabel
    val se = vm.wikiSrcExtract
    // The source article's page is only linked once its intro text was found (a Wikidata-only item has no page).
    val srcUrl = if (se != null) wikiPageUrl(vm.wikiResultSrc, r.srcTitle) else null

    // Same layout as the Wikipedia popup: target article, a divider, then the searched article,
    // each with its own open-in-browser icon at the top right.
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(trgName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    if (shown != null) {
                        Box(Modifier.combinedClickable(onClick = {}, onLongClick = { copy(shown) })) {
                            Text(shown, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                        if (r.trgTitle == null) {
                            Text(
                                stringResource(R.string.wikidata_label_only, trgName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            if (r.qid == null) stringResource(R.string.not_linked) else stringResource(R.string.nothing_found_in, trgName),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                OpenPageButton(r.trgUrl)
            }
            val te = vm.wikiTrgExtract
            if (te != null) {
                Spacer(Modifier.height(6.dp))
                Text(te, style = MaterialTheme.typography.bodyMedium)
            } else if (shown != null) {
                r.trgDescription?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(srcName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.combinedClickable(onClick = {}, onLongClick = { copy(r.srcTitle) })) {
                        Text(r.srcTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                OpenPageButton(srcUrl)
            }
            if (se != null) {
                Spacer(Modifier.height(6.dp))
                Text(se, style = MaterialTheme.typography.bodyMedium)
            } else {
                r.srcDescription?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Looks like the Context tab's language boxes, but opens a searchable list (Wikipedia has ~340 languages). */
@Composable
internal fun WikiLangButton(
    selected: WikiLang,
    langs: List<WikiLang>,
    exclude: WikiLang?,
    onSelect: (WikiLang) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable { open = true }
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                LocalContext.current.langLabel(selected.code, selected.name),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        if (open) {
            WikiLangDialog(
                langs = langs.filter { it.code != exclude?.code },
                selected = selected,
                onSelect = {
                    onSelect(it)
                    open = false
                },
                onDismiss = { open = false },
            )
        }
    }
}

@Composable
internal fun WikiLangDialog(
    langs: List<WikiLang>,
    selected: WikiLang,
    onSelect: (WikiLang) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val f = filter.trim().lowercase()
    val ctx = LocalContext.current
    val sorted = ctx.sortedByLabel(langs)
    val shown = if (f.isEmpty()) sorted else sorted.filter {
        it.name.lowercase().contains(f) || ctx.langLabel(it.code, it.name).lowercase().contains(f) ||
            it.code.lowercase().startsWith(f)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.code }) { l ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(l) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                ctx.langLabel(l.code, l.name),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (l.code == selected.code) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                l.code,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
    )
}
