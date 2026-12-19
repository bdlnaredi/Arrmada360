package com.arrmada360.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.arrmada360.app.api.HubApi
import com.arrmada360.app.api.HubTwoStep
import com.arrmada360.app.ui.Bad
import kotlinx.coroutines.launch

/** Shown over any screen when GoatMediaStackarr / MediaHub asks for a two-step code. */
@Composable
fun TwoStepDialog() {
    val p = HubTwoStep.pending ?: return
    val (cfg, ticket) = p
    val scope = rememberCoroutineScope()
    var code by remember(ticket) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember(ticket) { mutableStateOf<String?>(null) }
    fun submit() {
        if (code.isBlank() || busy) return
        busy = true; err = null
        scope.launch {
            try { HubApi(cfg).finishTwoStep(ticket, code) } catch (e: Exception) { err = e.message }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = { HubTwoStep.pending = null },
        icon = { Icon(Icons.Filled.Password, null) },
        title = { Text("Two-step sign-in · ${cfg.name}") },
        text = {
            Column {
                Text("Open your authenticator app and type the 6-digit code for ${cfg.type.label}. You can also use one of your recovery codes.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() || c == '-' }.take(20); if (code.length == 6 && code.all(Char::isDigit)) submit() },
                    label = { Text("Code") }, singleLine = true, isError = err != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                err?.let { Text(it, color = Bad, style = MaterialTheme.typography.labelSmall) }
                Spacer(Modifier.height(8.dp))
                Text("You'll stay signed in for about 30 days, then Arrmada360 asks for a new code.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { submit() }, enabled = !busy && code.isNotBlank()) { Text(if (busy) "Checking…" else "Sign in") } },
        dismissButton = { TextButton(onClick = { HubTwoStep.pending = null }) { Text("Cancel") } },
    )
}
