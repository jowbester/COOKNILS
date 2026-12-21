package de.hko.kochbuch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.api.Portion
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.RecipeEntity
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.formatNumber
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch

/** Was mit dem gewählten Lebensmittel passieren soll. */
data class FoodPickerConfig(
    val title: String,
    val confirmLabel: String,
    val initialQuery: String = "",
    /** Vorschlag für die Menge im Mengendialog (hängt z. B. von der Stückgröße ab) */
    val suggestGrams: (FoodEntity) -> Double? = { null },
    val amountHint: String? = null,
    /** Schnelleintrag und Rezepte anbieten (nur beim Tagebuch) */
    val forDiary: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodPickerScreen(
    container: AppContainer,
    config: FoodPickerConfig,
    onBack: () -> Unit,
    /** gewähltes Lebensmittel, eigene Menge und – nur beim Tagebuch – Mengen für andere Personen */
    onConfirm: suspend (FoodEntity, Double, List<Portion>) -> Unit,
    onQuick: suspend (String, Nutrition) -> Unit = { _, _ -> },
    onRecipe: suspend (RecipeEntity, Nutrition, Double, Long, List<Portion>) -> Unit = { _, _, _, _, _ -> },
) {
    val tracking = container.tracking
    val people = rememberPeople(container).takeIf { config.forDiary }.orEmpty()
    val hasAiKey by container.settings.hasAiKey.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf(config.initialQuery) }
    var local by remember { mutableStateOf<List<FoodEntity>>(emptyList()) }
    var online by remember { mutableStateOf<List<FoodEntity>>(emptyList()) }
    var onlineQuery by remember { mutableStateOf("") }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    val recentFlow = remember { tracking.observeRecentFoods() }
    val recent by recentFlow.collectAsState(initial = emptyList())
    val customFlow = remember { tracking.observeCustomFoods() }
    val custom by customFlow.collectAsState(initial = emptyList())
    val favoritesFlow = remember { tracking.observeFavoriteFoods() }
    val favorites by favoritesFlow.collectAsState(initial = emptyList())

    var chosen by remember { mutableStateOf<FoodEntity?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var lookingUp by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<Pair<FoodEntity?, String?>?>(null) }
    var notFound by remember { mutableStateOf<String?>(null) }
    var quick by remember { mutableStateOf(false) }
    var recipePicker by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val keyboard = LocalSoftwareKeyboardController.current

    // Treffer von Open Food Facts und aus dem BLS sind noch nicht gespeichert (id = 0) – dann über Barcode bzw. BLS-Code zuordnen
    fun favoriteOf(food: FoodEntity): FoodEntity? = favorites.firstOrNull {
        (food.id != 0L && it.id == food.id) ||
            (food.id == 0L && food.barcode != null && it.barcode == food.barcode) ||
            (food.id == 0L && food.code != null && it.code == food.code && it.source == food.source)
    }

    fun toggleFavorite(food: FoodEntity) {
        scope.launchSafe {
            runCatching {
                val fav = favoriteOf(food)
                if (fav != null) {
                    tracking.setFavorite(fav, false)
                    snackbar.showSnackbar("Aus Favoriten entfernt")
                } else {
                    val saved = tracking.setFavorite(food, true)
                    if (chosen === food) chosen = saved
                    snackbar.showSnackbar("Als Favorit gespeichert")
                }
            }.onFailure { snackbar.showSnackbar("Fehler: ${it.message}") }
        }
    }

    @Composable
    fun FoodItem(food: FoodEntity) = FoodRow(
        food,
        trailing = { FavoriteButton(favoriteOf(food) != null) { toggleFavorite(food) } },
    ) { chosen = food }

    fun searchOnline(q: String) {
        val clean = q.trim()
        if (clean.length < 2 || clean == onlineQuery) return
        keyboard?.hide()
        onlineQuery = clean
        onlineLoading = true
        onlineError = null
        scope.launchSafe {
            runCatching { tracking.searchOnline(clean) }
                .onSuccess { if (onlineQuery == clean) online = it }
                .onFailure {
                    if (onlineQuery == clean) {
                        online = emptyList()
                        onlineError = it.message ?: "Keine Verbindung zu Open Food Facts"
                    }
                }
            if (onlineQuery == clean) onlineLoading = false
        }
    }

    // Eigene Lebensmittel sofort beim Tippen. Open Food Facts nur auf Enter/„Suchen“,
    // weil die Suche dort pro Minute stark begrenzt ist.
    LaunchedEffect(query) {
        local = runCatching { tracking.searchLocal(query) }.getOrDefault(emptyList())
    }
    // Beim Zuordnen einer Zutat direkt mit dem Zutatennamen suchen
    LaunchedEffect(Unit) {
        if (config.initialQuery.isNotBlank() && query == config.initialQuery) searchOnline(query)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(config.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Lebensmittel suchen") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Leeren") }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searchOnline(query) }),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    AssistChip(
                        onClick = { scanning = true },
                        label = { Text("Barcode scannen") },
                        leadingIcon = { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp)) },
                    )
                }
                item {
                    AssistChip(
                        onClick = { editor = Pair(null, null) },
                        label = { Text("Eigenes anlegen") },
                        leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) },
                    )
                }
                if (config.forDiary) {
                    item {
                        AssistChip(
                            onClick = { recipePicker = true },
                            label = { Text("Rezept") },
                            leadingIcon = { Icon(Icons.Default.Restaurant, null, Modifier.size(18.dp)) },
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { quick = true },
                            label = { Text("Nur kcal") },
                            leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            if (lookingUp || busy) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(if (lookingUp) "Barcode wird gesucht …" else "Wird gespeichert …")
                }
            }

            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                if (query.isBlank()) {
                    if (favorites.isNotEmpty()) {
                        item { ListHeader("Favoriten") }
                        items(favorites, key = { "f${it.id}" }) { FoodItem(it) }
                    }
                    val recentOnly = recent.filter { r -> favorites.none { it.id == r.id } }
                    if (recentOnly.isNotEmpty()) {
                        item { ListHeader("Zuletzt verwendet") }
                        items(recentOnly, key = { "r${it.id}" }) { FoodItem(it) }
                    }
                    val customOnly = custom.filter { c -> recent.none { it.id == c.id } && favorites.none { it.id == c.id } }
                    if (customOnly.isNotEmpty()) {
                        item { ListHeader("Eigene Lebensmittel") }
                        items(customOnly, key = { "c${it.id}" }) { FoodItem(it) }
                    }
                    if (recent.isEmpty() && custom.isEmpty() && favorites.isEmpty()) {
                        item {
                            Text(
                                "Suche ein Lebensmittel (z. B. „Haferflocken“) – gesucht wird in deinen eigenen " +
                                    "Lebensmitteln, in rund 7 000 Grundnahrungsmitteln (BLS) und in der freien Datenbank " +
                                    "Open Food Facts. Oder scanne den Barcode einer Packung. " +
                                    "Mit dem Stern merkst du dir ein Lebensmittel als Favorit – es steht dann hier oben.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    if (local.isNotEmpty()) {
                        item { ListHeader("Gespeichert & Grundnahrungsmittel") }
                        items(local, key = { if (it.id != 0L) "l${it.id}" else "b${it.code}" }) { FoodItem(it) }
                        if (local.any { it.source == FoodEntity.SOURCE_BLS }) {
                            item { BlsAttribution(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { ListHeader("Open Food Facts") }
                            if (onlineLoading) {
                                CircularProgressIndicator(Modifier.padding(end = 16.dp).size(18.dp), strokeWidth = 2.dp)
                            } else if (query.trim() != onlineQuery) {
                                TextButton(onClick = { searchOnline(query) }, modifier = Modifier.padding(end = 8.dp)) {
                                    Text("Suchen")
                                }
                            }
                        }
                    }
                    onlineError?.let { err ->
                        item {
                            Text(
                                err, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            TextButton(
                                onClick = { onlineQuery = ""; searchOnline(query) },
                                modifier = Modifier.padding(horizontal = 8.dp),
                            ) { Text("Nochmal versuchen") }
                        }
                    }
                    if (!onlineLoading && query.trim() != onlineQuery) {
                        item {
                            Text(
                                "Enter drücken oder „Suchen“ tippen, um in Open Food Facts zu suchen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    if (!onlineLoading && onlineError == null && online.isEmpty() && onlineQuery == query.trim()) {
                        item {
                            Text(
                                "Nichts gefunden. Du kannst das Lebensmittel selbst anlegen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    items(online, key = { "o${it.barcode}${it.name}" }) { FoodItem(it) }
                }
            }
        }
    }

    chosen?.let { food ->
        AmountDialog(
            food = food,
            initialGrams = config.suggestGrams(food),
            title = "Wie viel?",
            confirmLabel = config.confirmLabel,
            hint = config.amountHint,
            isFavorite = favoriteOf(food) != null,
            onToggleFavorite = { toggleFavorite(food) },
            people = people,
            onDismiss = { chosen = null },
            onConfirm = { grams, others ->
                chosen = null
                busy = true
                scope.launchSafe {
                    runCatching { onConfirm(food, grams, others) }
                        .onFailure { snackbar.showSnackbar("Fehler: ${it.message}") }
                    busy = false
                }
            },
        )
    }

    if (scanning) {
        BarcodeScannerDialog(
            onDismiss = { scanning = false },
            onResult = { code ->
                scanning = false
                lookingUp = true
                scope.launchSafe {
                    val result = runCatching { tracking.findBarcode(code) }
                    lookingUp = false
                    result.onSuccess { food ->
                        if (food != null) chosen = food else notFound = code
                    }.onFailure {
                        snackbar.showSnackbar("Suche fehlgeschlagen: ${it.message}")
                        notFound = code
                    }
                }
            },
        )
    }

    notFound?.let { code ->
        AlertDialog(
            onDismissRequest = { notFound = null },
            title = { Text("Produkt nicht gefunden") },
            text = { Text("Barcode $code ist weder bei dir noch bei Open Food Facts bekannt. Selbst anlegen – von Hand oder mit KI aus Fotos der Verpackung?") },
            confirmButton = {
                TextButton(onClick = { notFound = null; editor = Pair(null, code) }) { Text("Anlegen") }
            },
            dismissButton = { TextButton(onClick = { notFound = null }) { Text("Abbrechen") } },
        )
    }

    editor?.let { (initial, barcode) ->
        FoodEditorDialog(
            initial = initial,
            tracking = tracking,
            hasAiKey = hasAiKey,
            barcode = barcode,
            initialName = if (barcode == null) query.trim() else "",
            onDismiss = { editor = null },
            onSaved = { food ->
                editor = null
                chosen = food
            },
        )
    }

    if (quick) {
        QuickEntryDialog(
            onDismiss = { quick = false },
            onSave = { name, n ->
                quick = false
                scope.launchSafe { onQuick(name, n) }
            },
        )
    }

    if (recipePicker) {
        RecipePickerDialog(
            container = container,
            onDismiss = { recipePicker = false },
            onPicked = { recipe, perServing, percent, day, others ->
                recipePicker = false
                scope.launchSafe { onRecipe(recipe, perServing, percent, day, others) }
            },
        )
    }
}

@Composable
private fun ListHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun FoodRow(food: FoodEntity, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    food.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ScoreBadges(food.nutriScore, food.nova, modifier = Modifier.padding(start = 6.dp))
            }
            val details = listOfNotNull(
                food.brand.takeIf { it.isNotBlank() },
                "${formatNumber(food.kcal100)} kcal/100 g",
                food.servingGrams?.let { "Portion ${formatNumber(it)} g" },
                if (food.isCustom) "eigenes" else null,
                if (food.source == FoodEntity.SOURCE_BLS) "BLS" else null,
            )
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
}

/** Rezept auswählen und angeben, wie viel davon gegessen wurde. */
@Composable
fun RecipePickerDialog(
    container: AppContainer,
    onDismiss: () -> Unit,
    onPicked: (RecipeEntity, Nutrition, Double, Long, List<Portion>) -> Unit,
) {
    val people = rememberPeople(container)
    val recipesFlow = remember { container.repository.observeRecipes() }
    val recipes by recipesFlow.collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Pair<RecipeEntity, Nutrition?>?>(null) }
    val scope = rememberCoroutineScope()

    val sel = selected
    if (sel != null) {
        val (recipe, perServing) = sel
        if (perServing == null) {
            AlertDialog(
                onDismissRequest = { selected = null },
                title = { Text("Keine Nährwerte") },
                text = {
                    Text(
                        "„${recipe.title}“ hat noch keine Nährwerte. Trage sie beim Bearbeiten des Rezepts ein " +
                            "oder ordne die Zutaten in der Rezeptansicht unter „Nährwerte“ Lebensmitteln zu.",
                    )
                },
                confirmButton = { TextButton(onClick = { selected = null }) { Text("OK") } },
            )
        } else {
            TrackRecipeDialog(
                title = recipe.title,
                whole = perServing * recipe.servings.toDouble(),
                servings = recipe.servings,
                servingsLabel = recipe.servingsLabel,
                people = people,
                onDismiss = { selected = null },
                onConfirm = { percent, day, others ->
                    onPicked(recipe, perServing * recipe.servings.toDouble(), percent, day, others)
                },
            )
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rezept wählen") },
        text = {
            Column {
                OutlinedTextField(
                    filter, { filter = it }, singleLine = true, placeholder = { Text("Suchen") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                val list = recipes.filter { filter.isBlank() || it.recipe.title.contains(filter.trim(), ignoreCase = true) }
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(list, key = { it.recipe.id }) { r ->
                        Text(
                            r.recipe.title,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    scope.launchSafe {
                                        selected = r.recipe to container.tracking.perServing(r.recipe)
                                    }
                                }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Quellenangabe für Nährwerte aus dem Bundeslebensmittelschlüssel (Lizenz CC BY 4.0 verlangt Namensnennung). */
@Composable
fun BlsAttribution(modifier: Modifier = Modifier) {
    Text(
        "BLS = Bundeslebensmittelschlüssel 4.0, Max Rubner-Institut (CC BY 4.0)",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
