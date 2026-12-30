@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.contexttranslator

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The Translation tab (Google Translate): two language boxes (the source can be "Detect language"), a text box
 * (whole sentences are fine), the translation, and for words the more translations. When Google asks for its
 * consent page or a check, the verify button opens it.
 */
@Composable
fun GoogleContent(vm: MainViewModel) {
    val focus = LocalFocusManager.current
    var customOpen by remember { mutableStateOf(false) }
    val protonChip = vm.translationSource == SOURCE_PROTON

    if (customOpen) {
        CustomLanguageDialog(
            initial = vm.protonCustomText,
            onConfirm = {
                customOpen = false
                vm.updateProtonCustom(it)
            },
            onDismiss = { customOpen = false },
        )
    }

    Column(Modifier.fillMaxSize()) {
        TranslationSourceChips(vm.translationSource, vm::updateTranslationSource, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    WikiLangButton(vm.googleSrc, GOOGLE_SRC_LANGS, null, { vm.updateGoogleSrc(it) }, Modifier.weight(1f))
                    IconButton(onClick = vm::swapGoogle, enabled = vm.canSwapGoogle, modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_swap), stringResource(R.string.swap_languages))
                    }
                    WikiLangButton(
                        vm.googleTrgShown,
                        if (protonChip) PROTON_TRG_LANGS else GOOGLE_LANGS,
                        vm.googleSrc,
                        { if (it.code == PROTON_CUSTOM_CODE) customOpen = true else vm.updateGoogleTrg(it) },
                        Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GoogleLimitFeedback(vm.googleLimitHits, vm.googleMaxChars)
            var focused by remember { mutableStateOf(false) }
            // One rounded box holds the text; the character count and the speaker sit under the buttons (right), and
            // under the text the transcription (left).
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                border = BorderStroke(
                    if (focused) 2.dp else 1.dp,
                    if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    OutlinedTextField(
                        value = vm.googleQuery,
                        onValueChange = { vm.typeGoogleQuery(it) },
                        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            disabledBorderColor = Color.Transparent,
                            errorBorderColor = Color.Transparent,
                        ),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text(stringResource(R.string.google_hint)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focus.clearFocus()
                            vm.googleSearch()
                        }),
                        trailingIcon = {
                            // Right side: the buttons, and right under them the character count and the speaker.
                            Column(Modifier.padding(end = 6.dp), horizontalAlignment = Alignment.End) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (vm.googleQuery.isNotEmpty()) {
                                        IconButton(onClick = vm::googleClear, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Default.Close, stringResource(R.string.clear))
                                        }
                                    }
                                    FilledIconButton(
                                        onClick = {
                                            focus.clearFocus()
                                            vm.googleSearch()
                                        },
                                        modifier = Modifier.size(48.dp),
                                    ) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val over = vm.googleQuery.length >= vm.googleMaxChars
                                    Text(
                                        stringResource(R.string.char_count, vm.googleQuery.length, vm.googleMaxChars),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    // The language of the typed text: the chosen one, or the one Google found.
                                    val inCode = if (vm.googleSrcCode == GOOGLE_AUTO) vm.googleDetected else vm.googleSrcCode
                                    // 6 dp at the end centres the 36 dp speaker under the 48 dp search button.
                                    Box(Modifier.padding(end = 6.dp)) {
                                        SpeakButton(onClick = { inCode?.let { vm.speakGoogle(vm.googleQuery.trim(), it) } })
                                    }
                                }
                            }
                        },
                    )
                    // Down left: Google's transcription of the typed text (only for languages not written in Latin letters).
                    val srcTranslit = vm.googleExtra?.srcTranslit
                    if (vm.googleResult != null && !srcTranslit.isNullOrEmpty()) {
                        Text(
                            srcTranslit,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }

        if (vm.googleLoading) LinearProgressIndicator(Modifier.fillMaxWidth())

        val err = vm.googleError
        val res = vm.googleResult
        var verifyOpen by remember { mutableStateOf(false) }
        val verifyUrl = vm.googleVerifyUrl
        if (verifyOpen && verifyUrl != null) {
            VerifyDialog(verifyUrl) {
                verifyOpen = false
                vm.googleSearch()
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (err != null) {
                Text(stringResource(R.string.error_with_message, err), color = MaterialTheme.colorScheme.error)
                if (verifyUrl != null) {
                    Button(onClick = { verifyOpen = true }) { Text(stringResource(R.string.verify_button)) }
                }
            } else if (res != null) {
                if (res.isEmpty()) Text(stringResource(R.string.no_results)) else GoogleResultCard(vm, res)
            }
        }
    }
}

@Composable
private fun GoogleResultCard(vm: MainViewModel, text: String) {
    val copy = rememberCopier()
    val ctx = LocalContext.current
    val trg = googleLang(vm.googleResultTrg)
    val detected = vm.googleDetected
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (detected != null) {
                val d = googleLang(detected)
                Text(
                    stringResource(R.string.detected_language, ctx.langLabel(d.code, d.name)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                ctx.langLabel(trg.code, trg.name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            // Long press selects words (the system selection handles); the copy button copies everything.
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.titleLarge)
            }
            // Google's transcription of the translation (only for languages not written in Latin letters).
            val trgTranslit = vm.googleExtra?.trgTranslit
            if (!trgTranslit.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    trgTranslit,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!vm.googleResultTrg.startsWith(PROTON_CUSTOM_PREFIX)) {
                    SpeakButton(onClick = { vm.speakGoogle(text, vm.googleResultTrg) })
                }
                IconButton(onClick = { copy(text) }, modifier = Modifier.size(36.dp)) {
                    Icon(painterResource(R.drawable.ic_copy), stringResource(R.string.copy_text), Modifier.size(20.dp))
                }
            }
        }
    }
    val more = vm.googleExtra?.dictionary.orEmpty()
    if (more.isNotEmpty()) GoogleMoreCard(more)
}

/** "More translations": the words Google's dictionary gives for the text, grouped by part of speech (long press copies a word). */
@Composable
internal fun GoogleMoreCard(entries: List<GoogleDictEntry>) {
    val copy = rememberCopier()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.more_translations),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entries.forEach { e ->
                if (e.pos.isNotEmpty()) {
                    Text(e.pos, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                e.words.forEach { w ->
                    Column(Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = { copy(w.word) })) {
                        Text(w.word, style = MaterialTheme.typography.bodyLarge)
                        if (w.back.isNotEmpty()) {
                            Text(
                                w.back.joinToString(", "),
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

/** Each time [hits] goes up (text over the cap was cut): a short vibration and the character-limit notice. */
@Composable
internal fun GoogleLimitFeedback(hits: Int, max: Int = GOOGLE_MAX_CHARS) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var seen by remember { mutableStateOf(hits) }
    val toast = remember { arrayOfNulls<Toast>(1) }
    LaunchedEffect(hits) {
        if (hits != seen) {
            seen = hits
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            toast[0]?.cancel()
            val t = Toast.makeText(ctx, ctx.getString(R.string.google_max_chars, max), Toast.LENGTH_SHORT)
            toast[0] = t
            t.show()
        }
    }
}

/** The Custom target of the Proton chip: a box for any language name, like the search field of Proton's own language list. */
@Composable
private fun CustomLanguageDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val done = { if (text.isNotBlank()) onConfirm(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.custom_language)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(PROTON_CUSTOM_MAX) },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.custom_language_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { done() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
