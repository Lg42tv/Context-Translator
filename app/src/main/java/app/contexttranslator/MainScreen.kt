@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.contexttranslator

import androidx.compose.ui.res.stringResource
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    vm: MainViewModel = viewModel(),
    onOpenSettings: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
) {
    val focus = LocalFocusManager.current

    Scaffold(
        bottomBar = {
            NavigationBar {
                vm.tabOrder.forEach { id ->
                    NavigationBarItem(
                        // Wikipedia is a chip of the Context tab, so Context stays selected on both chips.
                        selected = vm.mode == id || (id == MODE_CONTEXT && vm.mode == MODE_WIKI),
                        onClick = { vm.updateMode(if (id == MODE_CONTEXT) vm.contextChip else id) },
                        icon = { Icon(painterResource(modeIconRes(id)), contentDescription = null) },
                        label = { Text(stringResource(modeLabelRes(id))) },
                    )
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    // The heart: saves the result on screen (with all its data) to the favourites.
                    if (vm.canFavorite) {
                        val fav = vm.isFavorite
                        IconButton(onClick = vm::toggleFavorite) {
                            Icon(
                                painterResource(if (fav) R.drawable.ic_heart else R.drawable.ic_heart_outline),
                                if (fav) stringResource(R.string.remove_favourite) else stringResource(R.string.add_favourite),
                                tint = if (fav) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    var menuOpen by remember { mutableStateOf(false) }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.more_options))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.settings)) }, onClick = {
                            menuOpen = false
                            onOpenSettings()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.history)) }, onClick = {
                            menuOpen = false
                            onOpenHistory()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.favourites)) }, onClick = {
                            menuOpen = false
                            onOpenFavorites()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.about)) }, onClick = {
                            menuOpen = false
                            onOpenAbout()
                        })
                    }
                },
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.mode == MODE_CONTEXT || vm.mode == MODE_WIKI) {
                ContextSourceChips(vm.mode, vm::updateMode, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            }
            if (vm.mode == MODE_WIKI) {
                WikiContent(vm)
            } else if (vm.mode == MODE_GOOGLE) {
                GoogleContent(vm)
            } else if (vm.mode == MODE_IMAGES) {
                ImagesContent(vm)
            } else {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                // One rounded bar: [ language | swap | language ], both halves the same width.
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LangDropdown(vm.src, { vm.updateSrc(it) }, Modifier.weight(1f))
                        IconButton(onClick = vm::swap, enabled = vm.canSwap, modifier = Modifier.size(48.dp)) {
                            Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
                        }
                        LangDropdown(vm.trg, { vm.updateTrg(it) }, Modifier.weight(1f), options = targetsFor(vm.src))
                    }
                }
                Spacer(Modifier.height(12.dp))
                WordLimitFeedback(vm.limitHits)
                OutlinedTextField(
                    value = vm.query,
                    onValueChange = { vm.typeQuery(it) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        vm.search()
                    }),
                    trailingIcon = {
                        Column(
                            // Vertical padding keeps the buttons off the box outline once the second row appears.
                            Modifier.padding(start = 4.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Both buttons have the same size so the pair looks balanced.
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (vm.query.isNotEmpty()) {
                                    IconButton(onClick = vm::clear, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Default.Close, stringResource(R.string.clear))
                                    }
                                }
                                FilledIconButton(
                                    onClick = {
                                        focus.clearFocus()
                                        vm.search()
                                    },
                                    modifier = Modifier.size(48.dp),
                                ) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                            }
                            // Pronounce what is typed (the result no longer repeats the word in a header).
                            val typed = vm.query.trim()
                            if (typed.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (vm.src.code == "en" && vm.onlineVoice) {
                                        AccentButton("US") { vm.speak(typed, vm.src, ACCENT_US) }
                                        AccentButton("UK") { vm.speak(typed, vm.src, ACCENT_UK) }
                                    } else {
                                        SpeakButton { vm.speak(typed, vm.src) }
                                    }
                                }
                            }
                        }
                    },
                )
            }

            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            val err = vm.error
            val res = vm.result
            var verifyOpen by remember { mutableStateOf(false) }
            val verifyUrl = vm.verifyUrl
            if (verifyOpen && verifyUrl != null) {
                VerifyDialog(verifyUrl) {
                    verifyOpen = false
                    vm.search()
                }
            }
            when {
                err != null -> Column(Modifier.padding(16.dp)) {
                    Text(
                        stringResource(R.string.error_with_message, err),
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (verifyUrl != null) {
                        Button(onClick = { verifyOpen = true }, modifier = Modifier.padding(top = 12.dp)) {
                            Text(stringResource(R.string.verify_button))
                        }
                    }
                }
                res == null -> Unit
                res.isEmpty -> Text(stringResource(R.string.no_results), modifier = Modifier.padding(16.dp))
                else -> Results(vm, res)
            }
            }
        }
    }
}

/**
 * The two chips at the top of the Context tab (and of the quick popup's Context side): Reverso ([MODE_CONTEXT]) and
 * Wikipedia ([MODE_WIKI]). [mode] is the one that is showing; [onChange] gets the other one's id.
 */
@Composable
internal fun ContextSourceChips(mode: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = mode != MODE_WIKI,
            onClick = { onChange(MODE_CONTEXT) },
            label = {
                Text(
                    stringResource(R.string.chip_reverso),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            },
            modifier = Modifier.weight(1f),
        )
        FilterChip(
            selected = mode == MODE_WIKI,
            onClick = { onChange(MODE_WIKI) },
            label = {
                Text(
                    stringResource(R.string.wikipedia),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun LangDropdown(
    selected: Lang,
    onSelect: (Lang) -> Unit,
    modifier: Modifier = Modifier,
    options: List<Lang> = LANGS, // the languages on offer (the second box only gets those that work with the first)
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
            // Same searchable dialog as the Wikipedia tab.
            WikiLangDialog(
                langs = options.map { WikiLang(it.code, it.name, "") },
                selected = WikiLang(selected.code, selected.name, ""),
                onSelect = { w ->
                    LANGS.firstOrNull { it.code == w.code }?.let(onSelect)
                    open = false
                },
                onDismiss = { open = false },
            )
        }
    }
}

/** Each time [hits] goes up (a word over the cap was refused): a short vibration and the word-limit notice. */
@Composable
internal fun WordLimitFeedback(hits: Int) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var seen by remember { mutableStateOf(hits) }
    val toast = remember { arrayOfNulls<Toast>(1) }
    LaunchedEffect(hits) {
        if (hits != seen) {
            seen = hits
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            toast[0]?.cancel()
            val t = Toast.makeText(ctx, ctx.getString(R.string.context_max_words, CONTEXT_MAX_WORDS), Toast.LENGTH_SHORT)
            toast[0] = t
            t.show()
        }
    }
}

@Composable
internal fun AccentButton(label: String, onClick: () -> Unit) {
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
internal fun SpeakButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(painterResource(R.drawable.ic_volume), stringResource(R.string.pronounce), Modifier.size(20.dp))
    }
}

@Composable
internal fun ColorChip(label: String, colors: List<Color>, onClick: () -> Unit, selected: Boolean = false) {
    // Plain text with a line in the part-of-speech color underneath (no filled background).
    // A word with two parts of speech gets a line split in equal parts, one color each.
    // A selected filter chip gets a thicker line.
    val copy = rememberCopier()
    val lineWidth = if (selected) 4.dp else 2.dp
    // Tap = the chip's action, long press = copy its text.
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = { copy(label) }),
    ) {
        Text(
            label,
            modifier = Modifier
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .drawBehind {
                    val t = lineWidth.toPx()
                    val y = size.height - t
                    val shape = Path().apply {
                        addRoundRect(RoundRect(0f, y, size.width, size.height, t / 2f, t / 2f))
                    }
                    val list = if (colors.isEmpty()) listOf(Color.Gray) else colors
                    val part = size.width / list.size
                    clipPath(shape) {
                        list.forEachIndexed { i, c ->
                            drawRect(color = c, topLeft = Offset(i * part, y), size = Size(part + 1f, t))
                        }
                    }
                }
                .padding(horizontal = 6.dp)
                .padding(bottom = 6.dp, top = 2.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
        )
    }
}

/** Returns a function that copies text to the clipboard (with a small vibration and a short message). */
@Composable
internal fun rememberCopier(): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    return remember(clipboard, ctx, haptics) {
        val copy: (String) -> Unit = { text ->
            clipboard.setText(AnnotatedString(text))
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            // The app's own message on every Android version and in every tab and popup (see CopyNotice.kt).
            CopyNotice.show()
        }
        copy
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

/** The colors for a word's parts of speech (one, or two when it is e.g. both a noun and a verb). */
internal fun posColors(keys: List<String>): List<Color> =
    if (keys.isEmpty()) listOf(posColor("")) else keys.map { posColor(it) }.distinct()

internal fun List<Segment>.plain(): String = joinToString("") { it.text }

internal fun List<Segment>.toAnnotated(): AnnotatedString = buildAnnotatedString {
    for (s in this@toAnnotated) {
        if (s.bold) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.text) }
        } else {
            append(s.text)
        }
    }
}

/**
 * The two chips at the top of the Translation tab: Google ([SOURCE_GOOGLE]) and Proton Translate ([SOURCE_PROTON]).
 * [source] is the one that is showing; [onChange] gets the other one's id.
 */
@Composable
internal fun TranslationSourceChips(source: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = source != SOURCE_PROTON,
            onClick = { onChange(SOURCE_GOOGLE) },
            label = {
                Text(stringResource(R.string.chip_google), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1)
            },
            modifier = Modifier.weight(1f),
        )
        FilterChip(
            selected = source == SOURCE_PROTON,
            onClick = { onChange(SOURCE_PROTON) },
            label = {
                Text(stringResource(R.string.chip_proton), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1)
            },
            modifier = Modifier.weight(1f),
        )
    }
}
