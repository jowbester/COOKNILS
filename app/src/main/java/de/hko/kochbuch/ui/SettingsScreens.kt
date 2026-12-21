package de.hko.kochbuch.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import de.hko.kochbuch.api.MqttSettings
import androidx.compose.ui.semantics.Role
import de.hko.kochbuch.data.AiConfig
import de.hko.kochbuch.data.AiProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.BuildConfig
import de.hko.kochbuch.data.CategoryEntity
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val flow = remember { container.repository.observeCategories() }
    val categories by flow.collectAsState(initial = emptyList())
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleting by remember { mutableStateOf<CategoryEntity?>(null) }

    fun add() {
        val name = newName.trim()
        if (name.isEmpty()) return
        newName = ""
        scope.launchSafe { container.repository.addCategory(name) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kategorien") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Row(
                    Modifier.padding(16.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it },
                        label = { Text("Neue Kategorie") }, singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { add() }, enabled = newName.isNotBlank()) {
                        Icon(Icons.Default.Add, "Hinzufügen")
                    }
                }
            }
            itemsIndexed(categories, key = { _, c -> c.id }) { index, c ->
                ListItem(
                    headlineContent = { Text(c.name) },
                    trailingContent = {
                        Row {
                            IconButton(
                                onClick = { scope.launchSafe { container.repository.moveCategory(c, -1) } },
                                enabled = index > 0,
                            ) { Icon(Icons.Default.KeyboardArrowUp, "Nach oben") }
                            IconButton(
                                onClick = { scope.launchSafe { container.repository.moveCategory(c, 1) } },
                                enabled = index < categories.lastIndex,
                            ) { Icon(Icons.Default.KeyboardArrowDown, "Nach unten") }
                            IconButton(onClick = { renaming = c }) { Icon(Icons.Default.Edit, "Umbenennen") }
                            IconButton(onClick = { deleting = c }) { Icon(Icons.Default.Delete, "Löschen") }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
    }

    renaming?.let { c ->
        TextInputDialog(
            title = "Kategorie umbenennen",
            initial = c.name,
            confirmLabel = "Speichern",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                if (name.isNotBlank()) scope.launchSafe { container.repository.renameCategory(c, name) }
            },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("„${c.name}“ löschen?") },
            text = { Text("Die Rezepte bleiben erhalten, sie verlieren nur diese Kategorie.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launchSafe { container.repository.deleteCategory(c.id) }
                }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Abbrechen") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onImportPdfs: () -> Unit,
    onImportBrowser: () -> Unit,
    onManageCategories: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val storedAi by container.settings.ai.collectAsState(initial = null)
    val session by container.server.session.collectAsState()
    var provider by remember { mutableStateOf(AiProvider.ANTHROPIC) }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(storedAi) {
        storedAi?.let {
            provider = it.provider
            key = it.apiKey
            model = it.model
            baseUrl = it.baseUrl
        }
    }
    val currentAi = AiConfig(provider, key, model, if (provider == AiProvider.OPENAI_COMPATIBLE) baseUrl else "")

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launchSafe {
                val result = runCatching { container.backup.export(uri) }
                busy = false
                snackbar.showSnackbar(
                    result.fold({ "Sicherung gespeichert" }, { "Export fehlgeschlagen: ${it.message}" }),
                )
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launchSafe {
                val result = runCatching { container.backup.import(uri) }
                busy = false
                snackbar.showSnackbar(
                    result.fold(
                        {
                            "${it.added} neu, ${it.updated} aktualisiert, ${it.skipped} unverändert" +
                                if (it.logEntries > 0) ", ${it.logEntries} Tagebuch-Einträge" else ""
                        },
                        { "Import fehlgeschlagen: ${it.message}" },
                    ),
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AccountSection(container, onMessage = { scope.launchSafe { snackbar.showSnackbar(it) } })

            HorizontalDivider()
            OutlinedButton(onClick = onManageCategories, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Category, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text("Kategorien verwalten")
            }

            HorizontalDivider()
            Text("Sicherung", style = MaterialTheme.typography.titleMedium)
            Text(
                "Exportiert alle Rezepte mit Fotos sowie deine Lebensmittel, Ziele und dein Tagebuch als ZIP-Datei. " +
                    "„ZIP einlesen“ übernimmt auch Sicherungen der früheren Handy-Version.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
                    exportLauncher.launch("Kochbuch-$date.zip")
                }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Exportieren")
                }
                OutlinedButton(onClick = {
                    importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
                }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("ZIP einlesen")
                }
            }

            HorizontalDivider()
            Text("Import", style = MaterialTheme.typography.titleMedium)
            Text(
                "Viele Rezepte auf einmal übernehmen. Schon vorhandene Rezepte werden übersprungen.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onImportPdfs, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.PictureAsPdf, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("PDF-Rezepte einlesen (mehrere)")
            }
            OutlinedButton(onClick = onImportBrowser, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Public, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("Chefkoch-Kochbuch / Webseite sammeln")
            }

            HorizontalDivider()
            Text("KI-Erkennung (optional)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Mit einem eigenen API-Schlüssel liest die App fotografierte Rezepte deutlich genauer aus, " +
                    "auch Handschrift. Kostet je nach Modell etwa 0,1–3 Cent pro Scan. " +
                    "Das Modell muss Bilder verstehen können. Der Schlüssel liegt auf deinem Kochbuch-Server " +
                    "und gilt nur für dein Konto.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Anbieter", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.selectableGroup()) {
                AiProvider.entries.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = provider == option,
                                role = Role.RadioButton,
                                onClick = {
                                    if (provider != option) {
                                        // Standardmodell des alten Anbieters durch das des neuen ersetzen
                                        if (model.isBlank() || model == provider.defaultModel) model = option.defaultModel
                                        provider = option
                                    }
                                },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = provider == option, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(option.label)
                    }
                }
            }
            if (provider == AiProvider.OPENAI_COMPATIBLE) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("API-Adresse (Base-URL)") },
                    placeholder = { Text(provider.defaultBaseUrl) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Endet meist auf /v1, leer = ${provider.defaultBaseUrl}") },
                )
            }
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("API-Schlüssel") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (showKey || key.startsWith("…")) VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = {
                    Text(if (key.startsWith("…")) "Gespeichert – zum Ändern neuen Schlüssel eintragen" else "Erhältlich bei ${provider.keyHint}")
                },
                trailingIcon = {
                    if (!key.startsWith("…")) {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Anzeigen")
                        }
                    }
                },
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("Modell") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = {
                    Text(
                        when (provider) {
                            AiProvider.OPENROUTER -> "Modell-ID von openrouter.ai/models, z. B. ${provider.defaultModel}"
                            AiProvider.OPENAI_COMPATIBLE -> "Modellname des Anbieters, z. B. gpt-5-mini"
                            AiProvider.ANTHROPIC -> "Standard: ${provider.defaultModel}"
                        },
                    )
                },
            )
            Button(
                onClick = {
                    scope.launchSafe {
                        container.settings.setAi(currentAi.copy(model = model.ifBlank { provider.defaultModel }))
                        snackbar.showSnackbar("Gespeichert")
                    }
                },
                enabled = storedAi != null && currentAi != storedAi,
            ) { Text("Speichern") }

            if (session?.user?.admin == true) {
                HorizontalDivider()
                HomeAssistantSection(container, onMessage = { scope.launchSafe { snackbar.showSnackbar(it) } })
            }

            HorizontalDivider()
            Spacer(Modifier.height(4.dp))
            Text(
                "Kochbuch ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Home Assistant per MQTT: Broker-Adresse, Zugangsdaten, täglicher Versand und „Jetzt senden“ (nur Admins). */
@Composable
private fun HomeAssistantSection(container: AppContainer, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<MqttSettings?>(null) }
    var enabled by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun show(s: MqttSettings) {
        loaded = s
        enabled = s.enabled
        server = s.server
        username = s.username
        password = ""
    }

    LaunchedEffect(Unit) {
        runCatching { container.settings.mqtt() }.onSuccess(::show).onFailure { onMessage(it.message ?: "Fehler") }
    }

    suspend fun save(removePassword: Boolean = false) = show(
        container.settings.setMqtt(
            MqttSettings(enabled = enabled, server = server.trim(), username = username.trim(), password = if (removePassword) "-" else password),
        ),
    )

    fun act(action: suspend () -> Unit) {
        busy = true
        scope.launchSafe {
            runCatching { action() }.onFailure { onMessage(it.message ?: "Fehler") }
            busy = false
        }
    }

    val s = loaded ?: return
    Text("Home Assistant (MQTT)", style = MaterialTheme.typography.titleMedium)
    Text(
        "Schickt jeden Abend um 23:30 Uhr kcal, Eiweiß, Kohlenhydrate und Fett des Tages für jede Person an deinen " +
            "MQTT-Broker (z. B. das Mosquitto-Add-on von Home Assistant). Die Sensoren erscheinen in Home Assistant " +
            "automatisch als Gerät „Kochbuch <Name>“.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Täglich um 23:30 Uhr senden", Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { enabled = it })
    }
    OutlinedTextField(
        value = server,
        onValueChange = { server = it },
        label = { Text("Broker-Adresse") },
        placeholder = { Text("192.168.178.20:1883") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = { Text("IP oder Name von Home Assistant, Port 1883 wenn nichts angegeben. Für TLS: mqtts://…") },
    )
    OutlinedTextField(
        value = username,
        onValueChange = { username = it },
        label = { Text("Benutzername (optional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("Passwort (optional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(),
        supportingText = { if (s.hasPassword) Text("Gespeichert – leer lassen zum Behalten") },
    )
    if (s.lastSent > 0) {
        val time = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date(s.lastSent))
        Text(
            (if (s.lastOk) "Zuletzt gesendet am $time: " else "Fehler am $time: ") + s.lastMessage,
            style = MaterialTheme.typography.bodySmall,
            color = if (s.lastOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                // Erst speichern, damit die eingegebene Adresse gilt
                act {
                    save()
                    val r = container.settings.sendMqtt()
                    show(container.settings.mqtt())
                    onMessage(r.message)
                }
            },
            enabled = !busy && server.isNotBlank(),
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Jetzt senden")
        }
        Button(
            onClick = { act { save(); onMessage("Gespeichert") } },
            enabled = !busy,
            modifier = Modifier.weight(1f),
        ) { Text("Speichern") }
    }
    if (s.hasPassword) {
        TextButton(onClick = { act { save(removePassword = true); onMessage("Passwort gelöscht") } }, enabled = !busy) {
            Text("Passwort löschen")
        }
    }
}
