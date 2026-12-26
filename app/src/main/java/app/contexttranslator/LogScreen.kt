package app.contexttranslator

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The text shown for a log tag (the tags themselves are fixed English words, see [AppLog]). */
@Composable
private fun tabLabel(tag: String): String = stringResource(
    when (tag) {
        AppLog.CONTEXT -> R.string.context
        AppLog.TRANSLATION -> R.string.google
        AppLog.WIKI -> R.string.wikipedia
        AppLog.IMAGES -> R.string.tab_images
        AppLog.POPUP -> R.string.log_tab_popup
        else -> R.string.log_tab_app
    },
)

/**
 * Settings > Log > View log: every entry the app recorded (all tabs, the popups and the app itself), newest first, with a
 * filter per tab, an errors-only filter, copy, save as a text file and clear.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LogScreen(logEnabled: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val copy = rememberCopier()
    val version = AppLog.version // read so that the screen refreshes when entries arrive
    val all = remember(version) { AppLog.snapshot() }
    var tabs by remember { mutableStateOf(setOf<String>()) } // none selected = every tab
    var errorsOnly by remember { mutableStateOf(false) }
    val shown = all.filter { e ->
        (tabs.isEmpty() || e.tab in tabs) && (!errorsOnly || e.level == 'E' || e.level == 'W')
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val text = AppLog.asText(shown)
            val ok = try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            } catch (e: Exception) {
                false
            }
            if (ok) CopyNotice.show(R.string.log_saved)
        }
    }
    val formatter = remember { AppLog.formatter() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.log_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppLog.TABS.forEach { tag ->
                    FilterChip(
                        selected = tag in tabs,
                        onClick = { tabs = if (tag in tabs) tabs - tag else tabs + tag },
                        label = { Text(tabLabel(tag)) },
                    )
                }
                FilterChip(
                    selected = errorsOnly,
                    onClick = { errorsOnly = !errorsOnly },
                    label = { Text(stringResource(R.string.log_errors_only)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    // The clipboard cannot take very large texts: the newest part is copied.
                    onClick = { copy(AppLog.asText(shown).takeLast(200_000)) },
                    enabled = shown.isNotEmpty(),
                ) { Text(stringResource(R.string.copy_text)) }
                OutlinedButton(
                    onClick = { save.launch("context-translator-log.txt") },
                    enabled = shown.isNotEmpty(),
                ) { Text(stringResource(R.string.log_save)) }
                OutlinedButton(onClick = { AppLog.clear() }, enabled = all.isNotEmpty()) {
                    Text(stringResource(R.string.clear))
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.log_entries, shown.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            if (shown.isEmpty()) {
                Text(
                    stringResource(if (logEnabled) R.string.log_empty else R.string.log_off_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shown.asReversed()) { e -> LogRow(e, formatter) }
                }
            }
        }
    }
}

@Composable
private fun LogRow(e: LogEntry, formatter: java.text.SimpleDateFormat) {
    // A long entry (a diagnostic) is cut to a few lines until it is pressed.
    var expanded by remember(e) { mutableStateOf(false) }
    val color = when (e.level) {
        'E' -> MaterialTheme.colorScheme.error
        'W' -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(
        AppLog.line(e, formatter),
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        color = color,
        maxLines = if (expanded) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    )
}
