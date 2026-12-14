package com.example.contextlite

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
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
fun MainScreen(vm: MainViewModel = viewModel()) {
    val focus = LocalFocusManager.current

    Scaffold(topBar = { TopAppBar(title = { Text("Context Lite") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LangDropdown(vm.src, { vm.src = it }, Modifier.weight(1f))
                    IconButton(onClick = vm::swap) { Icon(Icons.Default.SwapHoriz, "Swap languages") }
                    LangDropdown(vm.trg, { vm.trg = it }, Modifier.weight(1f))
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
fun LangDropdown(selected: Lang, onSelect: (Lang) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected.name, Modifier.weight(1f), maxLines = 1)
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            LANGS.forEach { l ->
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
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        r.ipa?.let { ipa ->
            item { Text(ipa, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        if (r.translations.isNotEmpty()) {
            item { SectionTitle("Translations") }
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    r.translations.forEach { t ->
                        val label = (t.article?.let { "$it " } ?: "") + t.term
                        AssistChip(onClick = { vm.openTranslation(t.term) }, label = { Text(label) })
                    }
                }
            }
        }

        if (r.examples.isNotEmpty()) {
            item { SectionTitle("Examples") }
            items(r.examples) { ex ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(ex.src.toAnnotated(), style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            ex.trg.toAnnotated(),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (r.expressions.isNotEmpty()) {
            item { SectionTitle("Expressions") }
            items(r.expressions) { e ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { vm.openExpression(e.phrase) }
                        .padding(vertical = 4.dp)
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

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

private fun List<Segment>.toAnnotated(): AnnotatedString = buildAnnotatedString {
    for (s in this@toAnnotated) {
        if (s.bold) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.text) }
        } else {
            append(s.text)
        }
    }
}
