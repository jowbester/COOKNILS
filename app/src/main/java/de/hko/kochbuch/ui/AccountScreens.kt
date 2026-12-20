package de.hko.kochbuch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import kotlinx.coroutines.launch

/** Erster Start / abgemeldet: Serveradresse und Zugangsdaten eingeben. */
@Composable
fun LoginScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val lastServer by container.server.lastServer.collectAsState(initial = null)
    var server by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var setupMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(lastServer) {
        if (server.isEmpty()) lastServer?.let { server = it }
    }

    fun submit() {
        if (busy) return
        if (server.isBlank() || name.isBlank() || password.isEmpty()) {
            error = "Bitte Adresse, Name und Passwort eingeben"
            return
        }
        busy = true
        error = null
        scope.launchSafe {
            val result = runCatching {
                val state = container.server.check(server)
                if (state.needsSetup && !setupMode) {
                    // Noch kein Konto auf dem Server: erst nachfragen
                    setupMode = true
                    return@runCatching
                }
                container.server.login(server, name, password, setup = state.needsSetup)
                container.live.refreshAll()
            }
            busy = false
            result.onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text("Kochbuch", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Rezepte, Wochenplan und Einkaufsliste liegen auf eurem Kochbuch-Server. " +
                    "Melde dich mit deinem Konto an.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = server,
                onValueChange = { server = it; setupMode = false },
                label = { Text("Serveradresse") },
                placeholder = { Text("http://192.168.178.20:8080") },
                supportingText = { Text("z. B. http://192.168.178.20:8080 oder https://kochbuch.deine-domain.de") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Passwort") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (setupMode) {
                Text(
                    "Auf diesem Server gibt es noch kein Konto. Mit „Konto anlegen“ wird „${name.trim()}“ " +
                        "das erste Konto (Verwaltung). Weitere Konten legst du danach in den Einstellungen der Weboberfläche an.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = { submit() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (setupMode) "Konto anlegen" else "Anmelden")
            }
            Text(
                "Die App funktioniert nur, solange der Server erreichbar ist (z. B. im WLAN zu Hause).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Konto in den Einstellungen: angemeldet als …, Passwort ändern, abmelden. */
@Composable
fun AccountSection(container: AppContainer, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val session by container.server.session.collectAsState()
    val connected by container.live.connected.collectAsState()
    var changePassword by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val s = session ?: return

    Text("Konto", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.user.name + if (s.user.admin) " (Verwaltung)" else "", style = MaterialTheme.typography.bodyLarge)
            Text(
                s.server + if (connected) " · verbunden" else " · nicht verbunden",
                style = MaterialTheme.typography.bodySmall,
                color = if (connected) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
    }
    if (s.user.admin) {
        Text(
            "Weitere Konten (z. B. für die Weboberfläche auf dem iPhone) legst du in der Weboberfläche unter Einstellungen an.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { changePassword = true }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Passwort")
        }
        OutlinedButton(onClick = { confirmLogout = true }, modifier = Modifier.weight(1f)) {
            Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Abmelden")
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Abmelden?") },
            text = { Text("Die Daten bleiben auf dem Server. Zum Weitermachen meldest du dich wieder an.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    scope.launchSafe { container.server.logout() }
                }) { Text("Abmelden") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Abbrechen") } },
        )
    }

    if (changePassword) {
        PasswordDialog(
            onDismiss = { changePassword = false },
            onSave = { old, new ->
                scope.launchSafe {
                    runCatching { container.server.changePassword(old, new) }
                        .onSuccess {
                            changePassword = false
                            onMessage("Passwort geändert – andere Geräte müssen sich neu anmelden")
                        }
                        .onFailure { onMessage(it.message ?: "Fehler") }
                }
            },
        )
    }
}

@Composable
private fun PasswordDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val valid = old.isNotEmpty() && new.length >= 8 && new == repeat
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Passwort ändern") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(old, { old = it }, label = { Text("Bisheriges Passwort") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(new, { new = it }, label = { Text("Neues Passwort") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    supportingText = { Text("Mindestens 8 Zeichen") })
                OutlinedTextField(repeat, { repeat = it }, label = { Text("Neues Passwort wiederholen") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = repeat.isNotEmpty() && repeat != new)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(old, new) }, enabled = valid) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Hinweis, wenn der Server nicht erreichbar ist. */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.statusBarsPadding().padding(top = 64.dp, start = 16.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CloudOff, null, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("Keine Verbindung zum Kochbuch-Server – bist du im WLAN?", style = MaterialTheme.typography.bodySmall)
        }
    }
}
