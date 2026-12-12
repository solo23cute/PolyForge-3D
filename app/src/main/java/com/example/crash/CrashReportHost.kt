package com.example.crash

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File

/** Shows the newest crash report once, with a share action. */
@Composable
fun CrashReportHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        report = CrashReporter.unreadReport(context)
    }

    val file = report ?: return
    val body = remember(file) {
        runCatching { file.readText() }.getOrDefault("Could not read the report.")
    }

    fun close() {
        CrashReporter.markSeen(context, file)
        report = null
    }

    AlertDialog(
        onDismissRequest = { close() },
        modifier = modifier.testTag("crash_report_dialog"),
        title = { Text("The app crashed last time") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    runCatching { CrashReporter.share(context, file) }
                    close()
                },
                modifier = Modifier.testTag("crash_report_share_button")
            ) {
                Text("Share report")
            }
        },
        dismissButton = {
            TextButton(onClick = { close() }) {
                Text("Close")
            }
        }
    )
}
