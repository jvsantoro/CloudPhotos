package com.cloudphotos.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val FREE_BYTES = 10L * 1000 * 1000 * 1000   // B2: first 10 GB free

@Composable
fun SettingsScreen(vm: MainViewModel, state: UiState, modifier: Modifier) {
    var confirmSignOut by remember { mutableStateOf(false) }
    val used = state.remote.sumOf { it.size }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cloud storage", style = MaterialTheme.typography.titleMedium)
                Text("Backblaze B2 · bucket \"${state.session?.bucketName ?: "…"}\"")
                LinearProgressIndicator(progress = { (used.toFloat() / FREE_BYTES).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("${formatSize(used)} used of 10 GB free · ${state.remote.size} items")
                if (used > FREE_BYTES) Text("Over the free 10 GB: Backblaze bills about \$6 per TB per month for the extra.", color = MaterialTheme.colorScheme.error)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Automatic backup", style = MaterialTheme.typography.titleMedium)
                SwitchRow("Back up new photos automatically", state.autoBackup) { vm.setAutoBackup(it, state.wifiOnly) }
                SwitchRow("Only on Wi-Fi", state.wifiOnly) { vm.setAutoBackup(state.autoBackup, it) }
                Text("Runs about every 6 hours when the battery isn't low.", style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onClick = { confirmSignOut = true }, modifier = Modifier.fillMaxWidth()) { Text("Disconnect cloud account") }
    }

    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { Text("Disconnect?") },
        text = { Text("This removes your Backblaze key from this phone. Your photos stay in the cloud.") },
        confirmButton = { TextButton({ confirmSignOut = false; vm.signOut() }) { Text("Disconnect") } },
        dismissButton = { TextButton({ confirmSignOut = false }) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
