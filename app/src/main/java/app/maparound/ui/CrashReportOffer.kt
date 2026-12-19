package app.maparound.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.maparound.CrashReports
import app.maparound.i18n.I18n
import app.maparound.i18n.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * At start, after MapAround closed unexpectedly ([CrashReports]): what happened, and an offer to
 * send the developer the report, which can be read first. Either way it isn't offered again.
 */
@Composable
fun CrashReportOffer() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<CrashReports.Report?>(null) }
    LaunchedEffect(Unit) { report = withContext(Dispatchers.IO) { CrashReports.pending(context) } }
    val r = report ?: return
    var shown by remember { mutableStateOf(false) }
    val close = {
        report = null
        scope.launch(Dispatchers.IO) { CrashReports.done(context) }
        Unit
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (I18n.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        AlertDialog(
            onDismissRequest = close,
            // Not by a stray touch beside it: Back or "Don't send".
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text(if (r.stopped) T.common.stoppedTitle else T.common.crashedTitle) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // Samsung's phones have a list of apps they let run besides Android's own setting.
                    val samsung = android.os.Build.MANUFACTURER.equals("samsung", ignoreCase = true)
                    Text(if (!r.stopped) T.common.crashedText else if (samsung) T.common.stoppedTextSamsung else T.common.stoppedText)
                    if (r.stopped) TextButton(onClick = { CrashReports.openAppSettings(context) }) { Text(T.common.appSettings) } else Spacer(Modifier.height(12.dp))
                    Text(T.common.reportContents, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { shown = !shown }) { Text(if (shown) T.common.hideReport else T.common.showReport) }
                    // The report is in English, left to right.
                    if (shown) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        SelectionContainer {
                            Text(r.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    CrashReports.send(context, r)
                    close()
                }) { Text(T.common.sendReport) }
            },
            dismissButton = { TextButton(onClick = close) { Text(T.common.dontSend) } },
        )
    }
}
