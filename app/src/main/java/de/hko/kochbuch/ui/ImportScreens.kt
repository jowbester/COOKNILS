package de.hko.kochbuch.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material3.IconToggleButton
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Crop
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.importer.Importer
import de.hko.kochbuch.util.Links
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportUrlScreen(
    container: AppContainer,
    initialUrl: String,
    onBack: () -> Unit,
    onImported: () -> Unit,
    onOpenExisting: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var url by remember { mutableStateOf(Links.extract(initialUrl) ?: initialUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf<Importer.Result?>(null) }

    duplicate?.let { result ->
        AlertDialog(
            onDismissRequest = { duplicate = null },
            title = { Text("Schon im Kochbuch") },
            text = { Text("Ein Rezept mit diesem Link gibt es bereits.") },
            confirmButton = {
                TextButton(onClick = {
                    duplicate = null
                    onOpenExisting(result.existingId!!)
                }) { Text("Öffnen") }
            },
            dismissButton = {
                TextButton(onClick = {
                    duplicate = null
                    container.pendingDraft.value = result.draft
                    onImported()
                }) { Text("Trotzdem neu anlegen") }
            },
        )
    }

    fun pasteFromClipboard(): Boolean {
        val text = Links.clipboardText(context) ?: return false
        url = Links.extract(text) ?: text.trim()
        error = null
        return true
    }

    fun start() {
        if (url.isBlank() || busy) return
        busy = true
        error = null
        scope.launchSafe {
            runCatching { container.importer.importUrl(url) }
                .onSuccess {
                    busy = false
                    if (it.existingId != null) {
                        duplicate = it
                    } else {
                        container.pendingDraft.value = it.draft
                        onImported()
                    }
                }
                .onFailure {
                    busy = false
                    error = it.message ?: it.javaClass.simpleName
                }
        }
    }

    // Über "Teilen" gekommen: sofort loslegen
    var autoStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (initialUrl.isNotBlank() && !autoStarted) {
            autoStarted = true
            start()
        } else if (url.isBlank()) {
            // Link aus der Zwischenablage gleich übernehmen
            Links.clipboardText(context)?.let { Links.extract(it) }?.let { url = it }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Von Webseite importieren") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().padding(16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = url,
                onValueChange = { v ->
                    // Eingefügter Text mit Link drumherum ("Schau mal: https://…") -> nur den Link nehmen
                    url = if (v.length - url.length > 8) Links.extract(v) ?: v else v
                    error = null
                },
                label = { Text("Link zum Rezept") },
                placeholder = { Text("https://www.chefkoch.de/rezepte/…") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                maxLines = 3,
                keyboardActions = KeyboardActions(onGo = { start() }),
                trailingIcon = {
                    IconButton(onClick = {
                        if (!pasteFromClipboard()) error = "Die Zwischenablage ist leer"
                    }) {
                        Icon(Icons.Default.ContentPaste, "Einfügen")
                    }
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (!pasteFromClipboard()) error = "Die Zwischenablage ist leer"
                }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("Einfügen")
                }
                Button(onClick = { start() }, enabled = !busy && url.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Text("Importieren")
                }
            }
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Rezept wird geladen …")
                }
            }
            error?.let { ErrorCard(it) }
            Spacer(Modifier.height(8.dp))
            Text(
                "Tipp: Im Browser oder in der Chefkoch-App auf „Teilen“ tippen und „Kochbuch“ wählen – " +
                    "dann wird das Rezept direkt importiert.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Ein Foto im Scan: optional Rezeptbild, optional nicht auslesen (z. B. Foto vom fertigen Gericht). */
private data class ScanPhoto(val uri: Uri, val readText: Boolean = true)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onScanned: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<ScanPhoto>() }
    var coverIndex by remember { mutableStateOf(-1) }
    var cropIndex by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val hasAiKey by container.settings.hasAiKey.collectAsState(initial = false)

    /** Fotos hinzufügen – ohne gewähltes Rezeptbild wird automatisch das erste Foto genommen. */
    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        photos.addAll(uris.map { ScanPhoto(it) })
        if (coverIndex !in photos.indices) coverIndex = 0
    }

    LaunchedEffect(Unit) {
        addPhotos(container.pendingScanImages.value)
        container.pendingScanImages.value = emptyList()
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        addPhotos(uris)
        error = null
    }
    val camera = rememberCameraCapture { target ->
        addPhotos(listOf(target))
        cropIndex = photos.lastIndex // direkt zuschneiden anbieten
        error = null
    }

    fun removeAt(index: Int) {
        photos.removeAt(index)
        coverIndex = when {
            photos.isEmpty() -> -1
            coverIndex == index -> 0
            coverIndex > index -> coverIndex - 1
            else -> coverIndex
        }
    }

    fun run(useAi: Boolean) {
        val textPhotos = photos.filter { it.readText }.map { it.uri }
        if (textPhotos.isEmpty()) {
            error = "Mindestens ein Foto muss zum Auslesen markiert sein"
            return
        }
        busy = if (useAi) "KI liest das Rezept …" else "Text wird erkannt …"
        error = null
        val cover = photos.getOrNull(coverIndex)?.uri
        scope.launchSafe {
            val result = runCatching {
                if (useAi) {
                    container.importer.importPhotosWithAi(textPhotos).draft
                } else {
                    container.ocr.scan(textPhotos)
                }
            }
            busy = null
            result.onSuccess { draft ->
                container.pendingDraft.value = draft.copy(imageUri = cover)
                onScanned()
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
        }
    }

    // Zuschneiden als Vollbild
    val cropPhoto = cropIndex?.let { photos.getOrNull(it) }
    if (cropIndex != null && cropPhoto != null) {
        val index = cropIndex!!
        CropScreen(
            source = cropPhoto.uri,
            onDismiss = { cropIndex = null },
            onCropped = { uri ->
                photos[index] = cropPhoto.copy(uri = uri)
                cropIndex = null
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rezept fotografieren") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Fotografiere das Rezept – auch mehrere Seiten und gern ein Foto vom fertigen Gericht. " +
                    "Tippe auf ein Foto zum Zuschneiden. Das Foto mit Stern wird das Rezeptbild (Standard: das erste) – " +
                    "beim Foto vom fertigen Gericht das T ausschalten, dann wird es automatisch das Rezeptbild.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { camera() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (photos.isEmpty()) "Kamera" else "Noch ein Foto")
                }
                FilledTonalButton(onClick = {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Galerie")
                }
            }

            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(photos) { index, photo ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(120.dp, 160.dp).clip(MaterialTheme.shapes.medium)
                                    .then(
                                        if (index == coverIndex) {
                                            Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                        } else Modifier,
                                    )
                                    .clickable { cropIndex = index },
                            ) {
                                AsyncImage(
                                    model = photo.uri, contentDescription = "Foto ${index + 1}",
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                                IconButton(
                                    onClick = { removeAt(index) },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.small),
                                ) { Icon(Icons.Default.Close, "Entfernen", Modifier.size(18.dp)) }
                                Icon(
                                    Icons.Default.Crop, null,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(24.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.small)
                                        .padding(3.dp),
                                )
                            }
                            Row {
                                IconToggleButton(
                                    checked = index == coverIndex,
                                    onCheckedChange = { coverIndex = if (it) index else -1 },
                                ) {
                                    Icon(
                                        if (index == coverIndex) Icons.Default.Star else Icons.Default.StarBorder,
                                        "Als Rezeptbild",
                                        tint = if (index == coverIndex) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconToggleButton(
                                    checked = photo.readText,
                                    onCheckedChange = {
                                        photos[index] = photo.copy(readText = it)
                                        // "Nur Bild" = vermutlich das Foto vom fertigen Gericht
                                        if (!it) coverIndex = index
                                    },
                                ) {
                                    Icon(
                                        if (photo.readText) Icons.Default.TextFields else Icons.Default.TextFields,
                                        if (photo.readText) "Text wird ausgelesen" else "Nur Bild",
                                        tint = if (photo.readText) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline,
                                    )
                                }
                            }
                            Text(
                                when {
                                    index == coverIndex && !photo.readText -> "Rezeptbild"
                                    index == coverIndex -> "Bild + Text"
                                    photo.readText -> "Text"
                                    else -> "ignoriert"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (busy != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(busy!!)
                    }
                } else {
                    Button(onClick = { run(useAi = false) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.DocumentScanner, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text("Auf dem Handy erkennen (kostenlos)")
                    }
                    if (hasAiKey) {
                        OutlinedButton(onClick = { run(useAi = true) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text("Mit KI erkennen (genauer)")
                        }
                    } else {
                        TextButton(onClick = onSettings) {
                            Text("KI-Erkennung einrichten (API-Schlüssel) …")
                        }
                    }
                    Text(
                        "Tipp: Schneide die Fotos auf das Rezept zu – Werbung, Buttons und Ränder verwirren die Erkennung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            error?.let { ErrorCard(it) }
        }
    }

}

@Composable
fun ErrorCard(message: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(message, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
    }
}
