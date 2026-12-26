package app.contexttranslator

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/**
 * The app's own "Copied" message, the same on every Android version (Android 13+ would otherwise only show its own
 * clipboard bubble, older versions a toast). [rememberCopier] calls [show]; [CopyNoticeHost] draws it. One host sits
 * over the whole app (`AppRoot`) and one inside each popup, so a copy in any tab, screen or popup shows it.
 */
object CopyNotice {
    var count by mutableIntStateOf(0)
        private set

    /** The text of the message that is showing (or showed last). */
    var messageRes by mutableIntStateOf(R.string.copied)
        private set

    fun show(@StringRes message: Int = R.string.copied) {
        messageRes = message
        count++
    }
}

/** Draws the "Copied" pill near the bottom for a moment each time [CopyNotice.show] is called. Touches pass through it. */
@Composable
fun CopyNoticeHost(bottomPadding: Dp = 96.dp) {
    val n = CopyNotice.count
    var seen by remember { mutableStateOf(n) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(n) {
        if (n != seen) {
            seen = n
            visible = true
            delay(1600)
            visible = false
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(10f)
            .navigationBarsPadding()
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 6.dp,
            ) {
                Text(
                    stringResource(CopyNotice.messageRes),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
