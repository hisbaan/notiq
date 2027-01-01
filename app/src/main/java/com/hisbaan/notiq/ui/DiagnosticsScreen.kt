package com.hisbaan.notiq.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hisbaan.notiq.diagnostics.LoggedEvent
import com.hisbaan.notiq.diagnostics.LoggedNotification
import com.hisbaan.notiq.diagnostics.time
import com.hisbaan.notiq.setup.SetupStatus
import com.hisbaan.notiq.shizuku.ShizukuShell

class DiagnosticsState(
    val setup: SetupStatus,
    val shizuku: ShizukuShell.State,
    val granting: Boolean,
    val notifications: List<LoggedNotification>,
    val events: List<LoggedEvent>,
)

class DiagnosticsActions(
    val postTestCode: () -> Unit,
    val rebindListener: () -> Unit,
    val grantWithShizuku: () -> Unit,
    val revokeWithShizuku: () -> Unit,
    val associate: () -> Unit,
    val disassociateAll: () -> Unit,
    val copyLog: () -> Unit,
    val clearLog: () -> Unit,
)

private enum class LogView(val label: String) {
    NOTIFICATIONS("Notifications"), CODES("With codes"), REDACTED("Redacted"), EVENTS("Events"),
}

private enum class LogAction { COPY, CLEAR }

/** Inspect notification content, listener events and access controls. */
@Composable
fun DiagnosticsScreen(state: DiagnosticsState, actions: DiagnosticsActions, onBack: () -> Unit) {
    var view by rememberSaveable { mutableStateOf(LogView.NOTIFICATIONS) }
    var pending by remember { mutableStateOf<LogAction?>(null) }
    val notifications = remember(state.notifications, view) {
        when (view) {
            LogView.CODES -> state.notifications.filter { it.notification.code != null }
            LogView.REDACTED -> state.notifications.filter { it.notification.redacted }
            else -> state.notifications
        }
    }
    pending?.let { action ->
        val copying = action == LogAction.COPY
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (copying) "Copy the full log?" else "Clear the full log?") },
            text = {
                Text(
                    if (copying) "This copies all events and notifications, including private messages and codes hidden by the current filter."
                    else "This removes all diagnostic events and notifications. Recent codes on Home stay available.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    if (copying) actions.copyLog() else actions.clearLog()
                }) { Text(if (copying) "Copy full log" else "Clear log") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { PageHeader("Diagnostics", onBack) }
            item { StatusSection(state.setup) }
            item { ExperimentsSection(state, actions) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val count = if (view == LogView.EVENTS) state.events.size else notifications.size
                    Text("Log ($count)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { pending = LogAction.COPY }) { Text("Copy log") }
                    TextButton(onClick = { pending = LogAction.CLEAR }) { Text("Clear") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LogView.entries.forEach { filter ->
                        FilterChip(selected = view == filter, onClick = { view = filter }, label = { Text(filter.label) })
                    }
                }
            }
            if (view == LogView.EVENTS) {
                if (state.events.isEmpty()) item { Hint("No events yet.") }
                items(state.events) {
                    Text(it.describe(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            } else {
                if (notifications.isEmpty()) {
                    item {
                        Hint(when (view) {
                            LogView.CODES -> "No codes detected. Check Redacted to see if Android hid the message."
                            LogView.REDACTED -> "No redacted notifications in the log."
                            else -> "Notifications appear here as they arrive. Ongoing notifications, media players and group summaries are skipped."
                        })
                    }
                }
                items(notifications) { NotificationCard(it) }
            }
        }
    }
}

@Composable
private fun StatusSection(setup: SetupStatus) {
    Section("Status") {
        Text("Listener: ${if (setup.listenerConnected) "connected" else if (setup.listenerEnabled) "enabled, not connected" else "not enabled"}")
        Text("Sensitive notifications app-op: ${setup.sensitive.name.lowercase().replace('_', ' ')}")
        Text("Companion associations: ${setup.companionAssociations}")
    }
}

@Composable
private fun ExperimentsSection(state: DiagnosticsState, actions: DiagnosticsActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Section("Tools", action = {
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "More tools") }
    }) {
        FilledTonalButton(onClick = actions.postTestCode) { Text("Post a test code in 5 s") }
        Hint("Tests local actions only. Use a real message to check redaction or desktop delivery.")
        OutlinedButton(onClick = actions.rebindListener) { Text("Rebind listener") }
        if (!expanded) return@Section
        if (state.shizuku == ShizukuShell.State.READY) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = actions.grantWithShizuku, enabled = !state.granting) { Text("Grant with Shizuku") }
                OutlinedButton(onClick = actions.revokeWithShizuku, enabled = !state.granting) { Text("Revoke sensitive") }
            }
            Hint("Revoke, then a real SMS code: Notiq should see it redacted, re-grant on its own and recover the code.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.associate) { Text("Associate a device") }
            if (state.setup.companionAssociations > 0) {
                TextButton(onClick = actions.disassociateAll) { Text("Remove all") }
            }
        }
        Hint("A companion association also makes the listener trusted; rebind after.")
    }
}

@Composable
private fun NotificationCard(logged: LoggedNotification) {
    val n = logged.notification
    Section(n.app) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val flags = listOfNotNull(
                if (n.update) "update" else "new",
                n.template?.substringAfterLast('$'),
                n.category,
                "sensitive=${n.sensitive ?: "?"}",
            )
            Hint("${time(logged.at)} · ${flags.joinToString(" · ")}")
            if (n.redacted) Text("REDACTED", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            n.code?.let { Text("Code: $it", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
            n.title?.let { Text(it, fontWeight = FontWeight.Medium) }
            n.text?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            n.bigText?.takeIf { it != n.text }?.let { Text("Big: $it", style = MaterialTheme.typography.bodySmall) }
            n.messages.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
}
