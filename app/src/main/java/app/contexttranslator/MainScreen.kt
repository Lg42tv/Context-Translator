package app.contexttranslator

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    vm: MainViewModel = viewModel(),
    onOpenSettings: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
) {
    val focus = LocalFocusManager.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Context Translator") },
                actions = {
                    var menuOpen by remember { mutableStateOf(false) }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, "More options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Settings") }, onClick = {
                            menuOpen = false
                            onOpenSettings()
                        })
                        DropdownMenuItem(text = { Text("History") }, onClick = {
                            menuOpen = false
                            onOpenHistory()
                        })
                        DropdownMenuItem(text = { Text("About") }, onClick = {
                            menuOpen = false
                            onOpenAbout()
                        })
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LangDropdown(vm.src, { vm.updateSrc(it) }, Modifier.weight(1f))
                    IconButton(onClick = vm::swap) {
                        Icon(painterResource(R.drawable.ic_swap), "Swap languages")
                    }
                    LangDropdown(vm.trg, { vm.updateTrg(it) }, Modifier.weight(1f), exclude = vm.src)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("Search for a word, an expression or enter a long text") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        vm.search()
                    }),
                    trailingIcon = {
                        Row {
                            if (vm.query.isNotEmpty()) {
                                IconButton(onClick = vm::clear) { Icon(Icons.Default.Close, "Clear") }
                            }
                            IconButton(onClick = {
                                focus.clearFocus()
                                vm.search()
                            }) { Icon(Icons.Default.Search, "Search") }
                        }
                    },
                )
            }

            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            val err = vm.error
            val res = vm.result
            when {
                err != null -> Text(
                    "Error: $err",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
                res == null -> if (!vm.loading) Text(
                    "Type a word or phrase and tap search.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                res.isEmpty -> Text("No results found.", modifier = Modifier.padding(16.dp))
                else -> Results(vm, res)
            }
        }
    }
}

@Composable
fun LangDropdown(
    selected: Lang,
    onSelect: (Lang) -> Unit,
    modifier: Modifier = Modifier,
    exclude: Lang? = null, // a language that must not be offered (the other box's choice)
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected.name, Modifier.weight(1f), maxLines = 1)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LANGS.filter { it != exclude }.forEach { l ->
                DropdownMenuItem(text = { Text(l.name) }, onClick = {
                    onSelect(l)
                    open = false
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Results(vm: MainViewModel, r: SearchResult) {
    var posFilter by rememberSaveable(r) { mutableStateOf(-1) } // -1 = all

    val posByIndex = r.posFilters.associateBy { it.index }
    val shownTranslations =
        if (posFilter < 0) r.translations else r.translations.filter { it.posIndex == posFilter }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Searched word + IPA + pronunciation
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        vm.resultQuery,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    r.ipa?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (vm.resultSrc.code == "en") {
                    // Like the site: separate American and British pronunciation buttons.
                    AccentButton("US") { vm.speak(vm.resultQuery, vm.resultSrc, ACCENT_US) }
                    Spacer(Modifier.size(6.dp))
                    AccentButton("UK") { vm.speak(vm.resultQuery, vm.resultSrc, ACCENT_UK) }
                } else {
                    SpeakButton { vm.speak(vm.resultQuery, vm.resultSrc) }
                }
            }
        }

        // Colored Noun / Verb / Adjective ... filters (tap to filter, tap again to clear)
        if (r.posFilters.isNotEmpty()) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    r.posFilters.forEach { f ->
                        ColorChip(
                            label = f.label,
                            color = posColor(f.key),
                            filled = posFilter == f.index,
                            outlined = true,
                            onClick = { posFilter = if (posFilter == f.index) -1 else f.index },
                        )
                    }
                }
            }
        }

        // Translations, colored by part of speech
        if (shownTranslations.isNotEmpty()) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    shownTranslations.forEach { t ->
                        val key = t.posIndex?.let { posByIndex[it]?.key }.orEmpty()
                        val label = (t.article?.let { "$it " } ?: "") + t.term
                        ColorChip(
                            label = label,
                            color = posColor(key),
                            filled = true,
                            outlined = false,
                            onClick = { vm.openTranslation(t.term) },
                        )
                    }
                }
            }
        }

        // Examples (collapsible, state is saved)
        if (r.examples.isNotEmpty()) {
            item {
                SectionHeader("Examples", r.examples.size, vm.examplesOpen) { vm.toggleExamples() }
            }
            if (vm.examplesOpen) {
                items(r.examples) { ex ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    ex.src.toAnnotated(),
                                    Modifier.weight(1f).padding(top = 6.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                SpeakButton { vm.speak(ex.src.plain(), vm.resultSrc) }
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                Text(
                                    ex.trg.toAnnotated(),
                                    Modifier.weight(1f).padding(top = 6.dp),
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

        // Expressions (collapsible, state is saved), same card look as the examples
        if (r.expressions.isNotEmpty()) {
            item {
                SectionHeader("Expressions", r.expressions.size, vm.expressionsOpen) {
                    vm.toggleExpressions()
                }
            }
            if (vm.expressionsOpen) {
                items(r.expressions) { e ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.openExpression(e.phrase) }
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
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$title ($count)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(
            Icons.Default.ArrowDropDown,
            contentDescription = if (expanded) "Collapse" else "Expand",
            modifier = Modifier.rotate(if (expanded) 180f else 0f),
        )
    }
}

@Composable
private fun AccentButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_volume), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SpeakButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(painterResource(R.drawable.ic_volume), "Pronounce", Modifier.size(20.dp))
    }
}

@Composable
internal fun ColorChip(label: String, color: Color, filled: Boolean, outlined: Boolean, onClick: () -> Unit) {
    // Tinted background in the part-of-speech color; text is a darker/lighter shade so it stays
    // readable (matters most for yellow) in both light and dark themes.
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val textColor = if (isDark) lerp(color, Color.White, 0.25f) else lerp(color, Color.Black, 0.40f)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (filled) color.copy(alpha = 0.25f) else Color.Transparent,
        contentColor = textColor,
        border = if (outlined) BorderStroke(1.dp, color) else null,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** noun = blue, verb = pink, adjective = yellow, adverb = green; the rest get their own colors. */
internal fun posColor(key: String): Color = when {
    key == "n" || key.startsWith("noun") -> Color(0xFF1E6FD9)
    key == "v" || key.startsWith("verb") -> Color(0xFFEC407A)
    key.startsWith("adj") -> Color(0xFFFBC02D)
    key.startsWith("adv") -> Color(0xFF43A047)
    key.startsWith("prep") -> Color(0xFFFF7043)
    key.startsWith("pron") -> Color(0xFF00ACC1)
    key.startsWith("conj") -> Color(0xFF8E44AD)
    key.startsWith("interj") -> Color(0xFF8D6E63)
    else -> Color(0xFF7F8C8D)
}

private fun List<Segment>.plain(): String = joinToString("") { it.text }

private fun List<Segment>.toAnnotated(): AnnotatedString = buildAnnotatedString {
    for (s in this@toAnnotated) {
        if (s.bold) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.text) }
        } else {
            append(s.text)
        }
    }
}
