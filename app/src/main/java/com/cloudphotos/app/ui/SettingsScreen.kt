package com.cloudphotos.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

const val BACKBLAZE_SIGN_IN = "https://secure.backblaze.com/user_signin.htm"
const val BACKBLAZE_SIGN_UP = "https://www.backblaze.com/sign-up/cloud-storage"

private const val FREE_BYTES = 10L * 1000 * 1000 * 1000   // B2: first 10 GB free
private const val PRICE_PER_TB = 6.95                       // B2 pay-as-you-go, US$ per TB per month (2026)

/** Backblaze counts storage in decimal GB (1 GB = 1,000,000,000 bytes). */
private fun formatGb(bytes: Long) = String.format(java.util.Locale.US, "%.2f GB", bytes / 1e9)

@Composable
fun SettingsScreen(vm: MainViewModel, state: UiState, modifier: Modifier) {
    var confirmSignOut by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    val creds = remember(state.session, editing) { vm.credentials() }
    val uri = LocalUriHandler.current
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
                Text("Backblaze account", style = MaterialTheme.typography.titleMedium)
                InfoRow("keyID", creds?.keyId ?: "")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InfoRow("applicationKey", if (showKey) creds?.appKey ?: "" else "••••••••••••", Modifier.weight(1f))
                    IconButton({ showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            if (showKey) "Hide key" else "Show key",
                        )
                    }
                }
                InfoRow("Bucket", state.session?.bucketName ?: creds?.bucketName ?: "")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ editing = true }) {
                        Icon(Icons.Default.Edit, null); Text("  Edit")
                    }
                    OutlinedButton({ uri.openUri(BACKBLAZE_SIGN_IN) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Text("  Backblaze website")
                    }
                }
                Text(
                    "On the website: Billing to pay or see charges, Caps & Alerts for a spending limit, " +
                        "Buckets to browse your files, Application Keys to make a new key.",
                    style = MaterialTheme.typography.bodySmall,
                )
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

    if (editing && creds != null) EditAccountDialog(vm, creds) { editing = false }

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

@Composable
private fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifEmpty { "—" }, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Change the keyID, applicationKey or bucket. Tested before saving; if it fails, the old details stay. */
@Composable
private fun EditAccountDialog(vm: MainViewModel, current: com.cloudphotos.app.data.B2Credentials, onClose: () -> Unit) {
    var keyId by remember { mutableStateOf(current.keyId) }
    var appKey by remember { mutableStateOf(current.appKey) }
    var bucket by remember { mutableStateOf(current.bucketName) }
    var showKey by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val changedBucket = bucket.trim() != current.bucketName.trim()

    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { Text("Edit Backblaze account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(keyId, { keyId = it }, label = { Text("keyID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    appKey, { appKey = it }, label = { Text("applicationKey") }, singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton({ showKey = !showKey }) {
                            Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Show or hide key")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(bucket, { bucket = it }, label = { Text("Bucket name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (changedBucket) Text(
                    "Switching buckets: the Cloud tab will show the new bucket's photos. Photos in the old bucket stay there.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Your details are checked before they're saved. If they don't work, the current ones are kept.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    working = true
                    vm.saveCredentials(keyId, appKey, bucket) { ok -> working = false; if (ok) onClose() }
                },
                enabled = !working && keyId.isNotBlank() && appKey.isNotBlank(),
            ) {
                if (working) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp) else Text("Save")
            }
        },
        dismissButton = { TextButton({ onClose() }, enabled = !working) { Text("Cancel") } },
    )
}
