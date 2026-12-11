package com.cloudphotos.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(modifier: Modifier, onConnect: (String, String, String, (Boolean) -> Unit) -> Unit) {
    var keyId by rememberSaveable { mutableStateOf("") }
    var appKey by rememberSaveable { mutableStateOf("") }
    var bucket by rememberSaveable { mutableStateOf("") }
    var working by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Cloud Photos", style = MaterialTheme.typography.headlineMedium)
        Text("Your photos are stored in your own Backblaze B2 account. The first 10 GB are free.")
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("One-time setup (about 5 minutes)", style = MaterialTheme.typography.titleMedium)
                val uri = LocalUriHandler.current
                Text("1. Sign up free at Backblaze:")
                TextButton({ uri.openUri(BACKBLAZE_SIGN_UP) }) { Text("Open backblaze.com sign-up") }
                Text("2. Buckets → Create a Bucket. Pick a unique name, keep it Private.")
                Text("3. Application Keys → Add a New Application Key. Allow access to your bucket, Read and Write.")
                Text("4. Copy the keyID and applicationKey below. The applicationKey is shown only once.")
            }
        }
        OutlinedTextField(keyId, { keyId = it }, label = { Text("keyID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            appKey, { appKey = it }, label = { Text("applicationKey") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(bucket, { bucket = it }, label = { Text("Bucket name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { working = true; onConnect(keyId, appKey, bucket) { working = false } },
            enabled = !working && keyId.isNotBlank() && appKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (working) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp) else Text("Connect")
        }
    }
}
