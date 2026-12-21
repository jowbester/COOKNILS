package de.hko.kochbuch.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.domain.parseDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun splitList(text: String) = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Eigenes Lebensmittel anlegen oder ändern (Nährwerte pro 100 g) und auf dem Server speichern.
 * Optional füllt die KI alles aus Fotos der Verpackung (vorne, hinten) aus.
 */
@Composable
fun FoodEditorDialog(
    initial: FoodEntity?,
    tracking: TrackingRepository,
    hasAiKey: Boolean,
    barcode: String? = null,
    initialName: String = "",
    onDismiss: () -> Unit,
    onSaved: (FoodEntity) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val custom = (initial?.source ?: FoodEntity.SOURCE_CUSTOM) == FoodEntity.SOURCE_CUSTOM
    val x0 = initial?.extra100

    var name by remember { mutableStateOf(initial?.name ?: initialName) }
    var brand by remember { mutableStateOf(initial?.brand.orEmpty()) }
    var kcal by remember { mutableStateOf(initial?.kcal100.inputText()) }
    var protein by remember { mutableStateOf(initial?.protein100.inputText()) }
    var carbs by remember { mutableStateOf(initial?.carbs100.inputText()) }
    var fat by remember { mutableStateOf(initial?.fat100.inputText()) }
    var saturated by remember { mutableStateOf(x0?.saturatedFat.inputText()) }
    var sugar by remember { mutableStateOf(x0?.sugar.inputText()) }
    var fiber by remember { mutableStateOf(x0?.fiber.inputText()) }
    var salt by remember { mutableStateOf(x0?.salt.inputText()) }
    var portion by remember { mutableStateOf(initial?.servingGrams.inputText()) }
    var code by remember { mutableStateOf(initial?.barcode ?: barcode.orEmpty()) }
    var ingredients by remember { mutableStateOf("") }
    var allergens by remember { mutableStateOf("") }
    var traces by remember { mutableStateOf("") }
    var additives by remember { mutableStateOf("") }
    var labels by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("") }
    var nutriScore by remember { mutableStateOf(initial?.nutriScore) }
    var nova by remember { mutableStateOf(initial?.nova) }
    var novaEstimated by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    // Ohne eigenes Eingabefeld, bleibt beim Speichern erhalten
    var keep by remember {
        mutableStateOf(
            FoodDetails(
                food = FoodEntity(
                    name = "", kcal100 = 0.0, nutriScore = initial?.nutriScore, nova = initial?.nova,
                    extra100 = NutritionExtra(monounsaturatedFat = x0?.monounsaturatedFat, polyunsaturatedFat = x0?.polyunsaturatedFat),
                ),
            ),
        )
    }
    var showMore by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val photos = remember { mutableStateListOf<Uri>() }

    // Gespeicherte Zutaten usw. eines eigenen Lebensmittels laden
    LaunchedEffect(initial?.id) {
        val id = initial?.id?.takeIf { it != 0L && custom } ?: return@LaunchedEffect
        try {
            val d = tracking.foodDetails(id)
            ingredients = d.ingredients.orEmpty()
            allergens = d.allergens.joinToString(", ")
            traces = d.traces.joinToString(", ")
            additives = d.additives.joinToString(", ")
            labels = d.labels.joinToString(", ")
            quantity = d.quantity.orEmpty()
            novaEstimated = d.novaEstimated
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // ohne Zusatzangaben weiter
        }
    }

    val camera = rememberCameraCapture { uri -> if (photos.size < 4) photos.add(uri); error = null }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        photos.addAll(uris.take(4 - photos.size))
        error = null
    }

    fun readPhotos() {
        busy = "KI liest die Verpackung …"
        error = null
        scope.launch {
            try {
                val jpegs = photos.map { ImageStore.jpeg(context, it, 2000, quality = 88) }
                val d = tracking.foodFromPhotos(jpegs, code.ifBlank { null })
                val f = d.food
                val x = f.extra100
                name = f.name
                if (f.brand.isNotBlank()) brand = f.brand
                kcal = f.kcal100.inputText()
                protein = f.protein100.inputText()
                carbs = f.carbs100.inputText()
                fat = f.fat100.inputText()
                saturated = x?.saturatedFat.inputText()
                sugar = x?.sugar.inputText()
                fiber = x?.fiber.inputText()
                salt = x?.salt.inputText()
                f.servingGrams?.let { portion = it.inputText() }
                if (code.isBlank()) f.barcode?.let { code = it }
                ingredients = d.ingredients.orEmpty()
                allergens = d.allergens.joinToString(", ")
                traces = d.traces.joinToString(", ")
                keep = d.copy(ingredients = null, allergens = emptyList(), traces = emptyList())
                nutriScore = f.nutriScore
                nova = f.nova
                novaEstimated = d.novaEstimated
                additives = d.additives.joinToString(", ")
                labels = d.labels.joinToString(", ")
                quantity = d.quantity.orEmpty()
                showMore = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            busy = null
        }
    }

    fun save() {
        val keptExtra = keep.food.extra100
        val extra = NutritionExtra.orNull(
            NutritionExtra(
                saturatedFat = parseDecimal(saturated),
                monounsaturatedFat = keptExtra?.monounsaturatedFat,
                polyunsaturatedFat = keptExtra?.polyunsaturatedFat,
                sugar = parseDecimal(sugar),
                fiber = parseDecimal(fiber),
                salt = parseDecimal(salt),
            ),
        )
        val base = initial ?: FoodEntity(name = "", kcal100 = 0.0)
        val food = base.copy(
            name = name.trim(),
            brand = brand.trim(),
            barcode = code.ifBlank { null },
            source = base.source.ifBlank { FoodEntity.SOURCE_CUSTOM },
            kcal100 = parseDecimal(kcal) ?: 0.0,
            protein100 = parseDecimal(protein) ?: 0.0,
            carbs100 = parseDecimal(carbs) ?: 0.0,
            fat100 = parseDecimal(fat) ?: 0.0,
            servingGrams = parseDecimal(portion)?.takeIf { it > 0 },
            extra100 = extra,
            nutriScore = nutriScore,
            nova = nova,
        )
        busy = "Speichern …"
        error = null
        scope.launch {
            try {
                val saved = if (custom) {
                    tracking.saveFoodWithDetails(
                        keep.copy(
                            food = food,
                            ingredients = ingredients.trim().ifEmpty { null },
                            allergens = splitList(allergens),
                            traces = splitList(traces),
                            additives = splitList(additives),
                            labels = splitList(labels),
                            quantity = quantity.trim().ifEmpty { null },
                            novaEstimated = nova != null && novaEstimated,
                            message = null,
                        ),
                    )
                } else {
                    val id = tracking.saveFood(food)
                    food.copy(id = id)
                }
                busy = null
                onSaved(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                busy = null
                error = e.message ?: e.javaClass.simpleName
            }
        }
    }

    val valid = name.isNotBlank() && parseDecimal(kcal) != null
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Eigenes Lebensmittel" else "Lebensmittel bearbeiten") },
        text = {
            Column(
                Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (custom && hasAiKey) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Mit KI aus Fotos ausfüllen", fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Fotografiere die Vorderseite und die Rückseite mit Nährwerttabelle und Zutaten. " +
                                "Die KI füllt dann alles aus – bitte kurz prüfen.",
                            style = MaterialTheme.typography.bodySmall, color = muted,
                        )
                        if (photos.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                photos.forEachIndexed { i, uri ->
                                    Box {
                                        AsyncImage(
                                            model = uri, contentDescription = "Foto ${i + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
                                        )
                                        Box(
                                            Modifier.align(Alignment.TopEnd).size(24.dp).clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.inverseSurface)
                                                .clickable(enabled = busy == null) { photos.removeAt(i) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Default.Close, "Entfernen", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
                                        }
                                    }
                                }
                            }
                        }
                        if (busy != null && busy != "Speichern …") {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(busy.orEmpty(), style = MaterialTheme.typography.bodySmall, color = muted)
                        } else {
                            if (photos.size < 4) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(onClick = camera, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            when (photos.size) {
                                                0 -> "Vorderseite"
                                                1 -> "Rückseite"
                                                else -> "Noch ein Foto"
                                            },
                                        )
                                    }
                                    OutlinedButton(onClick = {
                                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }) {
                                        Icon(Icons.Default.PhotoLibrary, "Aus Galerie", Modifier.size(18.dp))
                                    }
                                }
                            }
                            if (photos.isNotEmpty()) {
                                Button(onClick = ::readPhotos, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Auslesen")
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    brand, { brand = it }, label = { Text("Marke (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (custom) {
                    Text("Nutri-Score", style = MaterialTheme.typography.titleSmall)
                    ScoreChoices(
                        options = listOf("a", "b", "c", "d", "e"),
                        selected = nutriScore,
                        label = { it.uppercase() },
                        colors = { nutriColors(it) },
                        onSelect = { nutriScore = it },
                    )
                    Text("NOVA (Verarbeitungsgrad)", style = MaterialTheme.typography.titleSmall)
                    ScoreChoices(
                        options = listOf(1, 2, 3, 4),
                        selected = nova,
                        label = { it.toString() },
                        colors = { novaColors(it) },
                        onSelect = { nova = it; novaEstimated = false },
                    )
                    nova?.let { NOVA_LABELS[it] }?.let {
                        Text(
                            it + if (novaEstimated) " (von der KI geschätzt)" else "",
                            style = MaterialTheme.typography.bodySmall, color = muted,
                        )
                    }
                } else if (nutriScore != null || nova != null) {
                    ScoreBadges(nutriScore, nova, large = true)
                }
                Text("Nährwerte pro 100 g", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(kcal, { kcal = it }, "kcal", Modifier.weight(1f))
                    DecimalField(protein, { protein = it }, "Eiweiß", Modifier.weight(1f), "g")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(carbs, { carbs = it }, "Kohlenh.", Modifier.weight(1f), "g")
                    DecimalField(fat, { fat = it }, "Fett", Modifier.weight(1f), "g")
                }
                DecimalField(portion, { portion = it }, "Portion/Stück (optional)", Modifier.fillMaxWidth(), "g")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        code, { v -> code = v.filter { it.isDigit() } }, label = { Text("Barcode (optional)") },
                        singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { scanning = true }) {
                        Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scannen")
                    }
                }

                Row(
                    Modifier.fillMaxWidth().clickable { showMore = !showMore }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (showMore) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (custom) "Weitere Nährwerte, Zutaten & Allergene" else "Weitere Nährwerte",
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (showMore) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DecimalField(saturated, { saturated = it }, "davon gesättigt", Modifier.weight(1f), "g")
                        DecimalField(sugar, { sugar = it }, "davon Zucker", Modifier.weight(1f), "g")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DecimalField(fiber, { fiber = it }, "Ballaststoffe", Modifier.weight(1f), "g")
                        DecimalField(salt, { salt = it }, "Salz", Modifier.weight(1f), "g")
                    }
                    if (custom) {
                        OutlinedTextField(
                            ingredients, { ingredients = it }, label = { Text("Zutaten") },
                            minLines = 3, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            allergens, { allergens = it }, label = { Text("Allergene (mit Komma getrennt)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            traces, { traces = it }, label = { Text("Kann Spuren enthalten") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            additives, { additives = it }, label = { Text("Zusatzstoffe (mit Komma getrennt)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            labels, { labels = it }, label = { Text("Siegel, z. B. Bio, Vegan") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            quantity, { quantity = it }, label = { Text("Packungsgröße, z. B. 500 g") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid && busy == null, onClick = ::save) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )

    if (scanning) {
        BarcodeScannerDialog(
            onDismiss = { scanning = false },
            onResult = { scanned ->
                code = scanned.filter { it.isDigit() }
                scanning = false
            },
        )
    }
}

/** Auswahl wie bei der Packung: „–“ (unbekannt) oder eine der farbigen Stufen. */
@Composable
private fun <T> ScoreChoices(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    colors: (T) -> Pair<Color, Color>,
    onSelect: (T?) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChoiceBox("–", selected == null, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Modifier.weight(1f)) {
            onSelect(null)
        }
        options.forEach { o ->
            val (bg, fg) = colors(o)
            ChoiceBox(label(o), selected == o, bg, fg, Modifier.weight(1f)) { onSelect(o) }
        }
    }
}

@Composable
private fun ChoiceBox(text: String, on: Boolean, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(40.dp)
            .alpha(if (on) 1f else 0.45f)
            .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
            .clip(shape)
            .background(bg)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold)
    }
}
