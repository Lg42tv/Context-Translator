package app.contexttranslator

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The Images tab, like Google's image translation but in the app's own screen: the two language buttons of the
 * Translation tab, a button that opens Android's photo picker, and under it the translated picture with a download
 * button (saves in Download/); under it a second card with the text Google found in it (speaker and copy, like the
 * Translation tab). The work is done by [GoogleImageTranslator] (a hidden Google page); changing a language translates the same picture again.
 */
@Composable
fun ImagesContent(vm: MainViewModel) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.translateImage(uri)
    }
    // Android 9 and older cannot write to Download/ without a permission: the system "save as" screen is used there.
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { uri ->
        val img = vm.imageResult
        if (uri != null && img != null) {
            val ok = try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(img.bytes) } != null
            } catch (e: Exception) {
                false
            }
            if (ok) CopyNotice.show(R.string.image_saved)
        }
    }
    var verifyOpen by remember { mutableStateOf(false) }
    // The hidden Google page is attached to the activity's content frame while this tab is shown.
    DisposableEffect(Unit) {
        val host = ctx.findActivity()?.findViewById<ViewGroup>(android.R.id.content)
        vm.imageHost = host
        onDispose { if (vm.imageHost === host) vm.imageHost = null }
    }
    LaunchedEffect(vm.googleSrcCode, vm.googleTrgCode) { vm.retranslateImageIfLanguagesChanged() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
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
                WikiLangButton(vm.googleTrg, GOOGLE_LANGS, vm.googleSrc, { vm.updateGoogleTrg(it) }, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        val pickImage = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        val pickedUri = vm.imageUri
        if (pickedUri == null) {
            FilledTonalButton(
                onClick = pickImage,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Icon(painterResource(R.drawable.ic_image), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.choose_image))
            }
        } else {
            // After picking: the button shows the picture's file name, an X on its right clears the picture.
            val fallback = stringResource(R.string.choose_image)
            val name = remember(pickedUri) { ctx.imageDisplayName(pickedUri) ?: fallback }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    // The name part still opens the picker, to choose a different picture.
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clickable(onClick = pickImage).padding(start = 24.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_image), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    IconButton(onClick = vm::clearImage, modifier = Modifier.padding(end = 4.dp).size(48.dp)) {
                        Icon(Icons.Filled.Close, stringResource(R.string.clear))
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        val img = vm.imageResult
        when {
            vm.imageLoading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.image_translating),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            img != null -> {
                val bitmap = remember(img) { decodeForScreen(img.bytes) }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    if (saveToDownloads(ctx, img)) CopyNotice.show(R.string.saved_to_downloads)
                                } else {
                                    saveAs.launch(img.fileName())
                                }
                            }) {
                                Icon(painterResource(R.drawable.ic_download), stringResource(R.string.download_image))
                            }
                        }
                    }
                }
                // The text Google found in the picture, in its own card like the Translation tab's result.
                val found = img.text?.trim()
                if (!found.isNullOrEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    ImageTextCard(vm, found)
                }
            }
            vm.imageFailed -> {
                // A check page (consent / unusual traffic) shows Google's own message, like the Translation tab.
                val err = vm.imageError
                Text(
                    when {
                        err != null -> stringResource(R.string.error_with_message, err)
                        vm.imageUnchanged -> stringResource(R.string.image_unchanged)
                        else -> stringResource(R.string.image_failed)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                val verifyUrl = vm.imageVerifyUrl
                if (verifyUrl != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { verifyOpen = true }) { Text(stringResource(R.string.verify_button)) }
                    if (verifyOpen) {
                        VerifyDialog(verifyUrl) {
                            verifyOpen = false
                            vm.retryImage()
                        }
                    }
                }
            }
            else -> Text(
                stringResource(R.string.image_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The translated text of the picture: target language name, the text (selectable), speaker and copy buttons. */
@Composable
private fun ImageTextCard(vm: MainViewModel, text: String) {
    val copy = rememberCopier()
    val ctx = LocalContext.current
    val trg = vm.googleTrg
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeakButton(onClick = { vm.speakGoogle(text, vm.googleTrgCode) })
                IconButton(onClick = { copy(text) }, modifier = Modifier.size(36.dp)) {
                    Icon(painterResource(R.drawable.ic_copy), stringResource(R.string.copy_text), Modifier.size(20.dp))
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The file name of a picked picture (from the content resolver), or null when it cannot be read. */
private fun Context.imageDisplayName(uri: Uri): String? {
    try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
    } catch (e: Exception) {
        // fall through to the path
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
}
