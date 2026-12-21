package de.hko.kochbuch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.formatNumber
import de.hko.kochbuch.domain.parseDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayFormat = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)

/** "Heute", "Gestern" oder "Dienstag, 3. Dezember" */
fun dayLabel(epochDay: Long): String {
    val today = LocalDate.now().toEpochDay()
    return when (epochDay) {
        today -> "Heute"
        today - 1 -> "Gestern"
        today + 1 -> "Morgen"
        else -> LocalDate.ofEpochDay(epochDay).format(dayFormat)
    }
}

fun kcalText(v: Double) = "${formatNumber(v)} kcal"
fun gramText(v: Double) = "${formatNumber(v, if (v < 10) 1 else 0)} g"

/** Fortschrittsbalken für kcal oder ein Makro: "Eiweiß  45 / 120 g". */
@Composable
fun GoalBar(label: String, value: Double, goal: Double, unit: String, modifier: Modifier = Modifier) {
    val over = goal > 0 && value > goal * 1.0001
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(
                "${formatNumber(value)} / ${formatNumber(goal)} $unit",
                style = MaterialTheme.typography.labelMedium,
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { if (goal <= 0) 0f else (value / goal).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            drawStopIndicator = {},
        )
    }
}

/** Vier Werte nebeneinander: kcal, Eiweiß, Kohlenhydrate, Fett. */
@Composable
fun NutritionValues(n: Nutrition, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ValueCell(formatNumber(n.kcal), "kcal")
        ValueCell(gramText(n.protein), "Eiweiß")
        ValueCell(gramText(n.carbs), "Kohlenh.")
        ValueCell(gramText(n.fat), "Fett")
    }
}

@Composable
private fun ValueCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Kurzform für Listen: "320 kcal · E 12 g · KH 40 g · F 9 g" */
fun nutritionLine(n: Nutrition) =
    "${kcalText(n.kcal)} · E ${gramText(n.protein)} · KH ${gramText(n.carbs)} · F ${gramText(n.fat)}"

@Composable
fun DecimalField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == ',' || it == '.' }.take(8)) },
        label = { Text(label) },
        singleLine = true,
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

fun Double?.inputText(): String = this?.let { formatNumber(it, 1) }.orEmpty()

/** Menge eines Lebensmittels in Gramm abfragen, mit Vorschau der Nährwerte. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmountDialog(
    food: FoodEntity,
    initialGrams: Double?,
    title: String,
    confirmLabel: String,
    hint: String? = null,
    /** Favoriten-Stern anzeigen, wenn gesetzt */
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var grams by remember { mutableStateOf((initialGrams ?: food.servingGrams ?: 100.0).inputText()) }
    val g = parseDecimal(grams)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                if (onToggleFavorite != null) FavoriteButton(isFavorite, onToggleFavorite)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(food.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                    ScoreBadges(food.nutriScore, food.nova, modifier = Modifier.padding(start = 6.dp))
                }
                Text(
                    "pro 100 g: ${nutritionLine(food.per100)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                extraLine(food.extra100).takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                hint?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                DecimalField(grams, { grams = it }, "Menge", Modifier.fillMaxWidth(), suffix = "g")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val portion = food.servingGrams
                    if (portion != null) {
                        listOf(0.5, 1.0, 2.0).forEach { f ->
                            FilterChip(
                                selected = g == portion * f,
                                onClick = { grams = (portion * f).inputText() },
                                label = { Text("${formatNumber(f, 1)} Portion (${formatNumber(portion * f)} g)") },
                            )
                        }
                    }
                    listOf(50.0, 100.0, 200.0).forEach { v ->
                        FilterChip(selected = g == v, onClick = { grams = v.inputText() }, label = { Text("${v.toInt()} g") })
                    }
                }
                if (g != null) {
                    Spacer(Modifier.height(12.dp))
                    NutritionValues(Nutrition.per100(food.per100, g))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { g?.let(onConfirm) }, enabled = g != null && g > 0) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Stern zum Merken eines Lebensmittels als Favorit. */
@Composable
fun FavoriteButton(isFavorite: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
            if (isFavorite) "Aus Favoriten entfernen" else "Als Favorit merken",
            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Eigenes Lebensmittel anlegen oder ändern. Nährwerte pro 100 g. */
@Composable
fun FoodEditorDialog(
    initial: FoodEntity?,
    barcode: String? = null,
    initialName: String = "",
    onDismiss: () -> Unit,
    onSave: (FoodEntity) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: initialName) }
    var brand by remember { mutableStateOf(initial?.brand.orEmpty()) }
    var kcal by remember { mutableStateOf(initial?.kcal100.inputText()) }
    var protein by remember { mutableStateOf(initial?.protein100.inputText()) }
    var carbs by remember { mutableStateOf(initial?.carbs100.inputText()) }
    var fat by remember { mutableStateOf(initial?.fat100.inputText()) }
    var portion by remember { mutableStateOf(initial?.servingGrams.inputText()) }
    var code by remember { mutableStateOf(initial?.barcode ?: barcode.orEmpty()) }
    val valid = name.isNotBlank() && parseDecimal(kcal) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Eigenes Lebensmittel" else "Lebensmittel bearbeiten") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Name") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    brand, { brand = it }, label = { Text("Marke (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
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
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() } }, label = { Text("Barcode (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val base = initial ?: FoodEntity(name = "", kcal100 = 0.0)
                    onSave(
                        base.copy(
                            name = name.trim(),
                            brand = brand.trim(),
                            barcode = code.ifBlank { null },
                            source = FoodEntity.SOURCE_CUSTOM,
                            kcal100 = parseDecimal(kcal) ?: 0.0,
                            protein100 = parseDecimal(protein) ?: 0.0,
                            carbs100 = parseDecimal(carbs) ?: 0.0,
                            fat100 = parseDecimal(fat) ?: 0.0,
                            servingGrams = parseDecimal(portion)?.takeIf { it > 0 },
                        ),
                    )
                },
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Nur Kalorien (und optional Makros) eintragen, ohne Lebensmittel. */
@Composable
fun QuickEntryDialog(onDismiss: () -> Unit, onSave: (String, Nutrition) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schnelleintrag") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, label = { Text("Bezeichnung") }, singleLine = true,
                    placeholder = { Text("z. B. Kantine") }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                DecimalField(kcal, { kcal = it }, "kcal", Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(protein, { protein = it }, "Eiweiß", Modifier.weight(1f), "g")
                    DecimalField(carbs, { carbs = it }, "KH", Modifier.weight(1f), "g")
                    DecimalField(fat, { fat = it }, "Fett", Modifier.weight(1f), "g")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parseDecimal(kcal) != null,
                onClick = {
                    onSave(
                        name.trim(),
                        Nutrition(
                            parseDecimal(kcal) ?: 0.0, parseDecimal(protein) ?: 0.0,
                            parseDecimal(carbs) ?: 0.0, parseDecimal(fat) ?: 0.0,
                        ),
                    )
                },
            ) { Text("Eintragen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/**
 * Fragt, wie viel Prozent eines gekochten Rezepts gegessen wurden.
 * [whole] = Nährwerte des ganzen Rezepts in der gekochten Menge ([servings] Portionen).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackRecipeDialog(
    title: String,
    whole: Nutrition,
    servings: Int,
    servingsLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (percent: Double, day: Long) -> Unit,
) {
    val onePortion = 100f / servings.coerceAtLeast(1)
    var percent by remember { mutableFloatStateOf(onePortion.coerceAtMost(100f)) }
    var yesterday by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wie viel hast du gegessen?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "Ganzes Rezept ($servings $servingsLabel): ${kcalText(whole.kcal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "${formatNumber(percent.toDouble())} %",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "≈ ${formatNumber(percent / onePortion.toDouble(), 1)} $servingsLabel",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Slider(value = percent, onValueChange = { percent = (it).roundToInt().toFloat() }, valueRange = 1f..100f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val options = buildList {
                        if (servings > 1) {
                            add("1 Portion" to onePortion)
                            if (servings > 2) add("2 Portionen" to onePortion * 2)
                        }
                        add("25 %" to 25f); add("50 %" to 50f); add("Alles" to 100f)
                    }
                    options.forEach { (label, value) ->
                        FilterChip(
                            selected = (percent - value).let { it < 0.5f && it > -0.5f },
                            onClick = { percent = value.coerceIn(1f, 100f) },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                NutritionValues(whole * (percent / 100.0))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !yesterday, onClick = { yesterday = false }, label = { Text("Heute") })
                    FilterChip(selected = yesterday, onClick = { yesterday = true }, label = { Text("Gestern") })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val today = LocalDate.now().toEpochDay()
                onConfirm(percent.toDouble(), if (yesterday) today - 1 else today)
            }) { Text("Tracken") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
fun SmallGap() = Spacer(Modifier.width(8.dp))
