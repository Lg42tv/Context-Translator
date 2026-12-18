package app.contexttranslator

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Extras used to hand a query over to the full app. */
const val EXTRA_QUERY = "app.contexttranslator.extra.QUERY"
const val EXTRA_SRC = "app.contexttranslator.extra.SRC"
const val EXTRA_TRG = "app.contexttranslator.extra.TRG"

/**
 * Small popup that appears when you select text in another app and choose "Context Translator"
 * from the selection menu (Android's PROCESS_TEXT action).
 */
class PopupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The popup sits on a dark scrim, so keep the system bar icons light.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val selected = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()?.trim().orEmpty().take(500)
        if (selected.isEmpty()) {
            finish()
            return
        }

        val prefs = Prefs(this)
        setContent {
            val vm: PopupViewModel = viewModel()
            LaunchedEffect(selected) { vm.start(selected) }
            AppTheme(themeMode = prefs.themeMode, paletteId = prefs.paletteId) {
                PopupContent(
                    vm = vm,
                    onClose = { finish() },
                    onOpenApp = { query, src, trg -> openFullApp(query, src, trg) },
                )
            }
        }
    }

    private fun openFullApp(query: String, src: Lang, trg: Lang) {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_QUERY, query)
            .putExtra(EXTRA_SRC, src.code)
            .putExtra(EXTRA_TRG, trg.code)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }
}

class PopupViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ReversoRepository(app)
    private val history = HistoryStore(app)
    private val cache = ResultCache(app)
    private val pair = Prefs(app).let { langPair(it.srcCode, it.trgCode) }

    var text by mutableStateOf("")
        private set
    var src by mutableStateOf(pair.first)
        private set
    var trg by mutableStateOf(pair.second)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<SearchResult?>(null)
        private set

    private var started = false
    private var job: Job? = null
    private var counter = 0

    fun start(selected: String) {
        if (started) return
        started = true
        text = selected
        load()
    }

    /** Swaps the direction for this popup only (useful when the selected text is in the other language). */
    fun swap() {
        val s = src
        src = trg
        trg = s
        load()
    }

    private fun load() {
        val q = text
        val s = src
        val t = trg
        job?.cancel()
        val id = ++counter
        loading = true
        error = null
        result = null
        job = viewModelScope.launch {
            try {
                val r = repo.search(s, t, q)
                if (id == counter) {
                    result = r
                    if (!r.isEmpty) {
                        history.add(q, s.code, t.code)
                        // Remember the result for the history, unless the app already has a fuller one.
                        val entry = HistoryEntry(q, s.code, t.code, 0L)
                        if (cache.load(entry) == null) cache.save(entry, CachedResult(r, null, emptyList(), emptyList()))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == counter) error = e.message ?: "Something went wrong"
            } finally {
                if (id == counter) loading = false
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopupContent(
    vm: PopupViewModel,
    onClose: () -> Unit,
    onOpenApp: (String, Lang, Lang) -> Unit,
) {
    val scrimSource = remember { MutableInteractionSource() }
    val cardSource = remember { MutableInteractionSource() }
    val err = vm.error
    val result = vm.result

    // Tapping the dark area closes the popup; tapping the card itself does not.
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
            .clickable(interactionSource = scrimSource, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .clickable(interactionSource = cardSource, indication = null, onClick = {}),
            shape = RoundedCornerShape(28.dp),
            // Same surface as the app's own screens (pure black in the Black theme), with a thin
            // outline so the card still stands out from the scrim.
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            vm.text,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${vm.src.name} \u2192 ${vm.trg.name}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = vm::swap) {
                        Icon(painterResource(R.drawable.ic_swap), "Swap languages")
                    }
                }

                Spacer(Modifier.height(12.dp))

                when {
                    vm.loading -> Box(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                    err != null -> Text(
                        "Error: $err",
                        color = MaterialTheme.colorScheme.error,
                    )
                    result == null -> Unit
                    result.translations.isEmpty() -> Text(
                        "No translations found.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> {
                        val posByIndex = result.posFilters.associateBy { it.index }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            result.translations.take(12).forEach { t ->
                                val key = t.posIndex?.let { posByIndex[it]?.key }.orEmpty()
                                val label = (t.article?.let { "$it " } ?: "") + t.term
                                // Tapping a translation opens it in the full app, looked up the other way round.
                                ColorChip(
                                    label = label,
                                    color = posColor(key),
                                    filled = true,
                                    outlined = false,
                                    onClick = { onOpenApp(t.term, vm.trg, vm.src) },
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onClose) { Text("Close") }
                    Spacer(Modifier.size(8.dp))
                    Button(onClick = { onOpenApp(vm.text, vm.src, vm.trg) }) { Text("Open in app") }
                }
            }
        }
    }
}
