package app.contexttranslator

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val REPO_URL = "https://github.com/Lg42tv/Context-Translator"
private const val ISSUES_URL = "$REPO_URL/issues"
private const val SHORT_DESCRIPTION = "Translate words and phrases with examples, synonyms, images and audio."

/** An open source library the app uses; shown on the licenses screen. */
private class Library(val name: String, val use: String, val license: String, val url: String)

private val LIBRARIES = listOf(
    Library(
        "Jetpack Compose",
        "User interface (UI, Foundation, Material 3, Material icons core)",
        "Apache 2.0",
        "https://developer.android.com/jetpack/compose",
    ),
    Library(
        "AndroidX Activity Compose",
        "Activity integration, edge-to-edge, back handling",
        "Apache 2.0",
        "https://developer.android.com/jetpack/androidx/releases/activity",
    ),
    Library(
        "AndroidX Lifecycle ViewModel Compose",
        "State holders",
        "Apache 2.0",
        "https://developer.android.com/jetpack/androidx/releases/lifecycle",
    ),
    Library(
        "Kotlin Coroutines",
        "Background work",
        "Apache 2.0",
        "https://github.com/Kotlin/kotlinx.coroutines",
    ),
    Library(
        "OkHttp",
        "Network requests, audio and image downloads",
        "Apache 2.0",
        "https://github.com/lysine-dev/okhttp",
    ),
    Library(
        "jsoup",
        "Reading the result pages",
        "MIT",
        "https://jsoup.org",
    ),
    Library(
        "Material Color Utilities",
        "Color palettes (Kotlin version, unmodified)",
        "Apache 2.0",
        "https://github.com/material-foundation/material-color-utilities",
    ),
)

/** A license text bundled in assets/licenses/, readable offline. */
private class LicenseText(val name: String, val usedBy: String, val file: String)

private val LICENSE_TEXTS = listOf(
    LicenseText("GNU General Public License v3.0", "Context Translator", "gpl-3.0.txt"),
    LicenseText(
        "Apache License 2.0",
        "Compose, AndroidX, Coroutines, OkHttp, Material Color Utilities",
        "apache-2.0.txt",
    ),
    LicenseText("MIT License", "jsoup", "mit-jsoup.txt"),
)

/**
 * The license files are hard-wrapped at about 80 columns, which looks broken on a phone. Join the lines
 * of each paragraph (paragraphs are separated by blank lines) so the text can wrap to the screen.
 */
private fun reflow(raw: String): List<String> =
    raw.replace("\r", "").split(Regex("\n\\s*\n")).map { block ->
        block.lines().joinToString(" ") { it.trim() }.replace(Regex(" {2,}"), " ").trim()
    }.filter { it.isNotEmpty() }

private fun openUrl(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        Toast.makeText(ctx, "No app found to open this link", Toast.LENGTH_SHORT).show()
    }
}

@Suppress("DEPRECATION")
private fun appVersion(ctx: Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { appVersion(ctx) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            AppIcon()
            Spacer(Modifier.height(16.dp))
            Text(
                "Context Translator",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (version.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "Version $version",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                SHORT_DESCRIPTION,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(28.dp))

            Card(Modifier.fillMaxWidth()) {
                Column {
                    AboutRow("Source code", "github.com/Lg42tv/Context-Translator", external = true) {
                        openUrl(ctx, REPO_URL)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    AboutRow("Report a problem", "Open an issue on GitHub", external = true) {
                        openUrl(ctx, ISSUES_URL)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    AboutRow("Open source licenses", "Libraries used by this app", external = false) {
                        onOpenLicenses()
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            SectionLabel("Credits")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    CreditItem(
                        "Reverso Context",
                        "Translations, example sentences, expressions, synonyms, antonyms, images and online " +
                            "voices. All of that content belongs to Reverso and its sources. Reverso and " +
                            "Reverso Context are products of Reverso Technologies Inc.",
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    CreditItem(
                        "Wikipedia and Wikidata",
                        "Article search, article titles, short descriptions and the list of languages in the " +
                            "Wikipedia tab. Wikipedia text is available under CC BY-SA 4.0 and Wikidata " +
                            "under CC0. Wikipedia and Wikidata are projects of the Wikimedia Foundation.",
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    CreditItem(
                        "Merriam-Webster",
                        "Transcriptions of English words. Content belongs to Merriam-Webster, Incorporated.",
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    CreditItem(
                        "Cambridge Dictionary",
                        "IPA transcriptions of English words. Content belongs to Cambridge University " +
                            "Press & Assessment.",
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    CreditItem(
                        "Material Color Utilities",
                        "Color palettes use a modified port of Google's open source color algorithm.",
                    )
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    CreditItem("Material Design 3 and Jetpack Compose", "The design system and UI toolkit.")
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Context Translator is an unofficial app. It is not affiliated with, endorsed by or " +
                    "sponsored by Reverso, Merriam-Webster, Cambridge University Press & Assessment, Wikipedia or " +
                    "the Wikimedia Foundation. All names and trademarks belong to their owners.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit, onOpenText: (String) -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Open source licenses") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            SectionLabel("This app")
            Card(Modifier.fillMaxWidth()) {
                AboutRow("Context Translator", "GNU General Public License v3.0", external = false) {
                    onOpenText("gpl-3.0.txt")
                }
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("Libraries")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    LIBRARIES.forEachIndexed { i, lib ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        AboutRow(lib.name, lib.use + " \u00B7 " + lib.license, external = true) {
                            openUrl(ctx, lib.url)
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            SectionLabel("License texts (read offline)")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    LICENSE_TEXTS.forEachIndexed { i, l ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        AboutRow(l.name, l.usedBy, external = false) {
                            onOpenText(l.file)
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** One bundled license text, read from assets and shown as paragraphs that wrap to the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseTextScreen(file: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val title = LICENSE_TEXTS.firstOrNull { it.file == file }?.name ?: "License"
    val paragraphs = remember(file) {
        try {
            ctx.assets.open("licenses/$file").bufferedReader().use { reflow(it.readText()) }
        } catch (e: Exception) {
            listOf("This license text could not be loaded.")
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(paragraphs) { p ->
                // Short all-capital lines are headings (e.g. TERMS AND CONDITIONS); long ones are the warranty disclaimers.
                val heading = p.length <= 70 && p.any { it.isLetter() } && p == p.uppercase()
                Text(
                    p,
                    style = if (heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (heading) FontWeight.Bold else null,
                )
            }
        }
    }
}

/** The launcher icon, rebuilt in Compose (an adaptive icon cannot be drawn with painterResource). */
@Composable
private fun AppIcon() {
    Box(
        Modifier
            .size(120.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(colorResource(R.color.ic_launcher_background)),
        contentAlignment = Alignment.Center,
    ) {
        // The adaptive icon's artwork is a 108 dp canvas of which the middle 72 dp are shown.
        Image(
            painter = painterResource(R.drawable.ic_launcher_symbol),
            contentDescription = null,
            modifier = Modifier.requiredSize(180.dp),
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, bottom = 8.dp),
    )
}

/** A tappable row: title and a short line below it. [external] shows an arrow for links that leave the app. */
@Composable
private fun AboutRow(title: String, subtitle: String, external: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (external) {
            Text(
                "\u2197",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.rotate(-90f),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CreditItem(name: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(2.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
