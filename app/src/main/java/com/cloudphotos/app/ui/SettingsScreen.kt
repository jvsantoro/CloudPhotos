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
private const val PRICE_PER_TB = 6.95                       // B2 pay-as-you-go, US$ per TB per month (2026)

/** Backblaze counts storage in decimal GB (1 GB = 1,000,000,000 bytes). */
private fun formatGb(bytes: Long) = String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9)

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
                if (used <= FREE_BYTES) {
                    LinearProgressIndicator(progress = { (used.toFloat() / FREE_BYTES).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${formatGb(used)} used of 10 GB free · ${state.remote.size} items")
                } else {
                    val cost = (used - FREE_BYTES) / 1e12 * PRICE_PER_TB
                    Text("${formatGb(used)} used · ${state.remote.size} items")
                    Text(
                        "First 10 GB free · about " + String.format(java.util.Locale.US, "US\$%.2f", cost) +
                            " a month for the rest (US\$$PRICE_PER_TB per TB). Your Backblaze Billing page shows the exact amount.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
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
