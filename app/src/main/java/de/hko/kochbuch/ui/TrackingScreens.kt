package de.hko.kochbuch.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.data.DayTotal
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.LogEntry
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.formatNumber
import de.hko.kochbuch.domain.parseDecimal
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// ---------------- Tagesansicht ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackingScreen(
    container: AppContainer,
    onTab: (MainTab) -> Unit,
    onAdd: () -> Unit,
    onCalendar: () -> Unit,
    onGoals: () -> Unit,
    onFoods: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onRecipeCreated: (String) -> Unit = onOpenRecipe,
) {
    val tracking = container.tracking
    val day by container.trackingDay.collectAsState()
    val entriesFlow = remember(day) { tracking.observeDay(day) }
    val entries by entriesFlow.collectAsState(initial = emptyList())
    val goal by container.settings.goal.collectAsState(initial = NutritionGoal())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<LogEntry?>(null) }
    // Auswahl für „Rezept daraus“ (null = keine Auswahl aktiv); gilt nur für den angezeigten Tag
    var selected by remember(day) { mutableStateOf<Set<Long>?>(null) }
    var recipeDialog by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }

    val total = remember(entries) { entries.fold(Nutrition.ZERO) { acc, e -> acc + e.nutrition } }
    val selectedEntries = entries.filter { selected?.contains(it.id) == true }

    BackHandler(enabled = selected != null) { selected = null }

    fun delete(entry: LogEntry) {
        scope.launchSafe {
            tracking.deleteEntry(entry.id)
            val r = snackbar.showSnackbar("„${entry.name}“ gelöscht", actionLabel = "Rückgängig")
            if (r == SnackbarResult.ActionPerformed) tracking.restoreEntry(entry)
        }
    }

    Scaffold(
        topBar = {
            val sel = selected
            if (sel != null) {
                TopAppBar(
                    title = { Text(if (sel.isEmpty()) "Lebensmittel wählen" else "${sel.size} ausgewählt") },
                    navigationIcon = {
                        IconButton(onClick = { selected = null }) { Icon(Icons.Default.Close, "Auswahl beenden") }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Tracking", fontWeight = FontWeight.SemiBold) },
                    actions = {
                        IconButton(onClick = onCalendar) { Icon(Icons.Default.CalendarMonth, "Kalender & Verlauf") }
                        IconButton(onClick = onFoods) { Icon(Icons.Default.Fastfood, "Meine Lebensmittel") }
                        IconButton(onClick = onGoals) { Icon(Icons.Default.Tune, "Ziele") }
                    },
                )
            }
        },
        bottomBar = { MainTabsBar(MainTab.TRACKING, onTab) },
        floatingActionButton = {
            val sel = selected
            if (sel == null) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("Hinzufügen") },
                )
            } else if (sel.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { recipeDialog = true },
                    icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) },
                    text = { Text("Rezept erstellen") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { container.trackingDay.value = day - 1 }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Vorheriger Tag")
                    }
                    Text(
                        dayLabel(day),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onCalendar).padding(vertical = 8.dp),
                    )
                    IconButton(onClick = { container.trackingDay.value = day + 1 }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Nächster Tag")
                    }
                }
                if (day != TrackingRepository.today()) {
                    TextButton(
                        onClick = { container.trackingDay.value = TrackingRepository.today() },
                    ) { Text("Zu heute") }
                }
                }
            }
            item { DaySummaryCard(total, goal, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "Noch nichts eingetragen. Tippe auf „Hinzufügen“, um ein Lebensmittel zu suchen, " +
                            "einen Barcode zu scannen oder ein Rezept einzutragen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionTitle("Gegessen") }
                        if (selected == null && entries.any { it.canGoIntoRecipe }) {
                            TextButton(onClick = { selected = emptySet() }) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Rezept daraus")
                            }
                        }
                    }
                }
                if (selected != null) {
                    item {
                        Text(
                            "Tippe die Lebensmittel an, die ins Rezept sollen. Mengen und Nährwerte werden übernommen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
                items(entries, key = { it.id }) { e ->
                    val sel = selected
                    if (sel == null) {
                        LogEntryRow(e) { editing = e }
                    } else {
                        LogEntryRow(e, selected = e.id in sel, selectable = e.canGoIntoRecipe) {
                            selected = if (e.id in sel) sel - e.id else sel + e.id
                        }
                    }
                }
            }
        }
    }

    if (recipeDialog && selectedEntries.isNotEmpty()) {
        RecipeFromEntriesDialog(
            entries = selectedEntries,
            busy = creating,
            onDismiss = { recipeDialog = false },
            onCreate = { title, servings ->
                creating = true
                scope.launchSafe {
                    try {
                        val id = tracking.recipeFromEntries(selectedEntries, title, servings)
                        recipeDialog = false
                        selected = null
                        onRecipeCreated(id)
                    } finally {
                        creating = false
                    }
                }
            },
        )
    }

    editing?.let { entry ->
        LogEntryDialog(
            entry = entry,
            tracking = tracking,
            onDismiss = { editing = null },
            onSave = { amount -> editing = null; scope.launchSafe { tracking.changeAmount(entry, amount) } },
            onDelete = { editing = null; delete(entry) },
            onOpenRecipe = entry.recipeId?.let { id -> { editing = null; onOpenRecipe(id) } },
        )
    }
}

@Composable
private fun DaySummaryCard(total: Nutrition, goal: NutritionGoal, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            val remaining = goal.kcal - total.kcal
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatNumber(total.kcal), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(
                    "/ ${goal.kcal} kcal",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (remaining >= 0) "noch ${formatNumber(remaining)}" else "${formatNumber(-remaining)} drüber",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (remaining >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            GoalBar("Kalorien", total.kcal, goal.kcal.toDouble(), "kcal")
            Spacer(Modifier.height(12.dp))
            GoalBar("Eiweiß", total.protein, goal.proteinGrams, "g")
            Spacer(Modifier.height(8.dp))
            GoalBar("Kohlenhydrate", total.carbs, goal.carbsGrams, "g")
            Spacer(Modifier.height(8.dp))
            GoalBar("Fett", total.fat, goal.fatGrams, "g")
        }
    }
}

private fun amountText(e: LogEntry) = when (e.amountUnit) {
    "g" -> "${formatNumber(e.amount)} g"
    "%" -> "${formatNumber(e.amount)} % vom Rezept"
    else -> ""
}

/** Nur Lebensmittel mit Grammangabe können in ein Rezept übernommen werden. */
private val LogEntry.canGoIntoRecipe get() = foodId != null && amountUnit == "g" && amount > 0

/**
 * [selected] = null: normale Zeile; sonst Auswahlmodus mit Häkchen
 * (nicht auswählbare Einträge sind ausgegraut).
 */
@Composable
private fun LogEntryRow(e: LogEntry, selected: Boolean? = null, selectable: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = selectable, onClick = onClick)
            .then(if (selectable) Modifier else Modifier.alpha(0.45f))
            .padding(start = if (selected != null) 4.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = null, enabled = selectable, modifier = Modifier.padding(horizontal = 12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ScoreBadges(e.nutriScore, e.nova, modifier = Modifier.padding(start = 6.dp))
            }
            Text(
                listOf(
                    amountText(e),
                    e.addedBy?.let { "von $it" }.orEmpty(),
                    "E ${gramText(e.protein)} · KH ${gramText(e.carbs)} · F ${gramText(e.fat)}",
                ).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(kcalText(e.kcal), style = MaterialTheme.typography.titleSmall)
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
}

@Composable
private fun LogEntryDialog(
    entry: LogEntry,
    tracking: TrackingRepository,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit,
    onDelete: () -> Unit,
    onOpenRecipe: (() -> Unit)?,
) {
    val editable = entry.amountUnit == "g" || entry.amountUnit == "%"
    var amount by remember { mutableStateOf(formatNumber(entry.amount, 1)) }
    val value = parseDecimal(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                entry.addedBy?.let {
                    Text(
                        "Eingetragen von $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (editable) {
                    DecimalField(
                        amount, { amount = it },
                        if (entry.amountUnit == "g") "Menge" else "Anteil vom Rezept",
                        Modifier.fillMaxWidth(), suffix = entry.amountUnit,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                val preview = if (editable && value != null && entry.amount > 0) {
                    entry.nutrition * (value / entry.amount)
                } else entry.nutrition
                NutritionValues(preview)
                FoodInfoSection(
                    entry,
                    if (editable && value != null && value > 0 && entry.amount > 0) value / entry.amount else 1.0,
                    tracking,
                )
                Spacer(Modifier.height(12.dp))
                Row {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Löschen")
                    }
                    if (onOpenRecipe != null) {
                        TextButton(onClick = onOpenRecipe) { Text("Rezept öffnen") }
                    }
                }
            }
        },
        confirmButton = {
            if (editable) {
                TextButton(onClick = { value?.let(onSave) }, enabled = value != null && value > 0) { Text("Speichern") }
            } else {
                TextButton(onClick = onDismiss) { Text("Schließen") }
            }
        },
        dismissButton = {
            if (editable) TextButton(onClick = onDismiss) { Text("Abbrechen") }
        },
    )
}

@Composable
private fun RecipeFromEntriesDialog(
    entries: List<LogEntry>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (title: String, servings: Int) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var servings by rememberSaveable { mutableStateOf(1) }
    val total = entries.fold(Nutrition.ZERO) { acc, e -> acc + e.nutrition }
    val perServing = total * (1.0 / servings)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Neues Rezept") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    title, { title = it },
                    label = { Text("Name") },
                    placeholder = { Text("z. B. Porridge") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Die Mengen ergeben zusammen",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ServingsStepper(servings, if (servings == 1) "Portion" else "Portionen", { servings = it.coerceIn(1, 100) })
                Spacer(Modifier.height(8.dp))
                entries.forEach { e ->
                    Text(
                        "• ${formatNumber(e.amount)} g ${e.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Pro Portion: ${kcalText(perServing.kcal)} · E ${gramText(perServing.protein)} · " +
                        "KH ${gramText(perServing.carbs)} · F ${gramText(perServing.fat)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Schritte, Bild, Kategorien usw. kannst du danach wie bei jedem Rezept ergänzen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && !busy,
                onClick = { onCreate(title, servings) },
            ) { Text("Erstellen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

// ---------------- Ziele ----------------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GoalsScreen(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        container.settings.goal.collect { g ->
            if (!loaded) {
                kcal = g.kcal.toString(); protein = g.proteinPct.toString()
                carbs = g.carbsPct.toString(); fat = g.fatPct.toString()
                loaded = true
            }
        }
    }

    val goal = NutritionGoal(
        kcal = kcal.toIntOrNull() ?: 0,
        proteinPct = protein.toIntOrNull() ?: 0,
        carbsPct = carbs.toIntOrNull() ?: 0,
        fatPct = fat.toIntOrNull() ?: 0,
    )
    val valid = goal.kcal in 500..10000 && goal.pctSum == 100

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ziele") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
                actions = {
                    TextButton(
                        enabled = valid,
                        onClick = { scope.launchSafe { container.settings.setGoal(goal); onBack() } },
                    ) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Speichern")
                    }
                },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = kcal,
                onValueChange = { v -> kcal = v.filter { it.isDigit() }.take(5) },
                label = { Text("Maximale Kalorien pro Tag") },
                suffix = { Text("kcal") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Makros (Anteil an den Kalorien)", style = MaterialTheme.typography.titleSmall)
            MacroPctRow("Eiweiß", protein, { protein = it }, goal.proteinGrams)
            MacroPctRow("Kohlenhydrate", carbs, { carbs = it }, goal.carbsGrams)
            MacroPctRow("Fett", fat, { fat = it }, goal.fatGrams)
            Text(
                "Summe: ${goal.pctSum} %" + if (goal.pctSum != 100) " – muss 100 % ergeben" else "",
                color = if (goal.pctSum == 100) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Vorlagen", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Ausgewogen" to Triple(30, 40, 30),
                    "Viel Eiweiß" to Triple(40, 35, 25),
                    "Wenig Kohlenhydrate" to Triple(30, 20, 50),
                    "DGE-Empfehlung" to Triple(15, 55, 30),
                ).forEach { (label, t) ->
                    FilterChip(
                        selected = goal.proteinPct == t.first && goal.carbsPct == t.second && goal.fatPct == t.third,
                        onClick = { protein = "${t.first}"; carbs = "${t.second}"; fat = "${t.third}" },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                "Umrechnung: 1 g Eiweiß bzw. Kohlenhydrate = 4 kcal, 1 g Fett = 9 kcal.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MacroPctRow(label: String, value: String, onChange: (String) -> Unit, grams: Double) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value,
            onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(3)) },
            label = { Text(label) },
            suffix = { Text("%") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            "= ${formatNumber(grams)} g",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(96.dp),
        )
    }
}

// ---------------- Kalender & Verlauf ----------------

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMAN)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(container: AppContainer, onBack: () -> Unit, onDay: (Long) -> Unit) {
    val selectedDay by container.trackingDay.collectAsState()
    var monthIndex by rememberSaveable {
        mutableStateOf(YearMonth.from(LocalDate.ofEpochDay(selectedDay)).let { it.year * 12 + it.monthValue - 1 })
    }
    val month = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
    val from = month.atDay(1).toEpochDay()
    val to = month.atEndOfMonth().toEpochDay()
    val totalsFlow = remember(from, to) { container.tracking.observeTotals(from, to) }
    val totals by totalsFlow.collectAsState(initial = emptyList())
    val goal by container.settings.goal.collectAsState(initial = NutritionGoal())
    val byDay = remember(totals) { totals.associateBy { it.day } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kalender & Verlauf") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { monthIndex-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Vorheriger Monat") }
                Text(
                    month.format(monthFormat).replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { monthIndex++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Nächster Monat") }
            }
            MonthGrid(month, byDay, goal, selectedDay, onDay, Modifier.padding(horizontal = 12.dp))
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendSwatch(MaterialTheme.colorScheme.tertiaryContainer, "im Ziel")
                LegendSwatch(MaterialTheme.colorScheme.errorContainer, "über Ziel")
            }
            MonthStats(month, totals, goal, Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun LegendSwatch(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(MaterialTheme.shapes.extraSmall).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    byDay: Map<Long, DayTotal>,
    goal: NutritionGoal,
    selected: Long,
    onDay: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = LocalDate.now().toEpochDay()
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1 // Montag = 0
    val cells = offset + month.lengthOfMonth()
    val rows = (cells + 6) / 7
    Column(modifier) {
        Row {
            DayOfWeek.values().forEach { d ->
                Text(
                    d.getDisplayName(TextStyle.SHORT, Locale.GERMAN).take(2),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                )
            }
        }
        for (r in 0 until rows) {
            Row {
                for (c in 0 until 7) {
                    val index = r * 7 + c - offset
                    Box(Modifier.weight(1f).aspectRatio(0.85f).padding(2.dp)) {
                        if (index in 0 until month.lengthOfMonth()) {
                            val date = first.plusDays(index.toLong())
                            val epoch = date.toEpochDay()
                            val total = byDay[epoch]
                            val bg = when {
                                total == null -> MaterialTheme.colorScheme.surface
                                total.kcal > goal.kcal -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.tertiaryContainer
                            }
                            var m = Modifier.fillMaxSize().clip(MaterialTheme.shapes.small).background(bg)
                            if (epoch == selected) m = m.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                            else if (epoch == today) m = m.border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                            Column(
                                m.clickable { onDay(epoch) }.padding(2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    "${date.dayOfMonth}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (epoch == today) FontWeight.Bold else null,
                                )
                                if (total != null) {
                                    Text(
                                        formatNumber(total.kcal),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthStats(month: YearMonth, totals: List<DayTotal>, goal: NutritionGoal, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("Verlauf", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        if (totals.isEmpty()) {
            Text(
                "In diesem Monat wurde noch nichts eingetragen.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val n = totals.size
        val avg = Nutrition(
            totals.sumOf { it.kcal } / n, totals.sumOf { it.protein } / n,
            totals.sumOf { it.carbs } / n, totals.sumOf { it.fat } / n,
        )
        val inGoal = totals.count { it.kcal <= goal.kcal }
        Text(
            "$n Tage eingetragen · $inGoal davon im Ziel",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text("Durchschnitt pro eingetragenem Tag", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        NutritionValues(avg)
        Spacer(Modifier.height(20.dp))
        Text("Kalorien pro Tag", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        KcalChart(month, totals, goal.kcal)
    }
}

/** Balken pro Tag, gestrichelte Linie = Ziel. Antippen zeigt den Wert. */
@Composable
private fun KcalChart(month: YearMonth, totals: List<DayTotal>, goalKcal: Int) {
    val byDay = totals.associateBy { it.day }
    val days = month.lengthOfMonth()
    val first = month.atDay(1).toEpochDay()
    val max = maxOf(goalKcal.toDouble(), totals.maxOf { it.kcal }) * 1.1
    var tapped by remember(month) { mutableStateOf<Int?>(null) }
    val barColor = MaterialTheme.colorScheme.primary
    val overColor = MaterialTheme.colorScheme.error
    val goalColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.surfaceVariant

    val info = tapped?.let { i ->
        val t = byDay[first + i]
        "${i + 1}. ${month.format(DateTimeFormatter.ofPattern("MMMM", Locale.GERMAN))}: " +
            (t?.let { kcalText(it.kcal) } ?: "nichts eingetragen")
    } ?: "Ziel: $goalKcal kcal (gestrichelt)"
    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    Canvas(
        Modifier.fillMaxWidth().height(160.dp).pointerInput(month) {
            detectTapGestures { pos ->
                val i = (pos.x / (size.width / days.toFloat())).toInt().coerceIn(0, days - 1)
                tapped = if (tapped == i) null else i
            }
        },
    ) {
        val slot = size.width / days
        val barW = (slot - 2.dp.toPx()).coerceAtLeast(1f)
        // Grundlinie
        drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        for (i in 0 until days) {
            val t = byDay[first + i] ?: continue
            val h = (t.kcal / max * size.height).toFloat()
            val color = if (t.kcal > goalKcal) overColor else barColor
            drawRoundRect(
                color = if (tapped == null || tapped == i) color else color.copy(alpha = 0.4f),
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(minOf(4.dp.toPx(), barW / 2)),
            )
        }
        val gy = (size.height - goalKcal / max * size.height).toFloat()
        drawLine(
            goalColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())),
        )
    }
    Row(Modifier.fillMaxWidth()) {
        Text("1.", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text("$days.", style = MaterialTheme.typography.labelSmall)
    }
}

// ---------------- Eigene Lebensmittel ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodsScreen(container: AppContainer, onBack: () -> Unit) {
    val foodsFlow = remember { container.tracking.observeOwnAndFavoriteFoods() }
    val foods by foodsFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<FoodEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<FoodEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Meine Lebensmittel") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) { Icon(Icons.Default.Add, "Neues Lebensmittel") }
        },
    ) { padding ->
        if (foods.isEmpty()) {
            Box(Modifier.padding(padding)) {
                EmptyState(
                    "Noch keine eigenen Lebensmittel",
                    "Lege Lebensmittel mit eigenen Nährwerten an, z. B. von einer Verpackung oder aus einem Kochbuch. " +
                        "Gesuchte oder gescannte Lebensmittel kannst du mit dem Stern als Favorit merken – sie erscheinen dann hier.",
                )
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                items(foods, key = { it.id }) { f ->
                    FoodRow(
                        f,
                        trailing = {
                            FavoriteButton(f.favorite) {
                                scope.launchSafe { container.tracking.setFavorite(f, !f.favorite) }
                            }
                            IconButton(onClick = { confirmDelete = f }) { Icon(Icons.Default.Delete, "Löschen") }
                        },
                    ) { editing = f }
                }
            }
        }
    }

    if (creating || editing != null) {
        val hasAiKey by container.settings.hasAiKey.collectAsState(initial = false)
        FoodEditorDialog(
            initial = editing,
            tracking = container.tracking,
            hasAiKey = hasAiKey,
            onDismiss = { creating = false; editing = null },
            onSaved = { creating = false; editing = null },
        )
    }
    confirmDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Löschen?") },
            text = {
                Text("„${f.name}“ wird gelöscht. Einträge im Tagebuch bleiben erhalten, Zuordnungen zu Rezeptzutaten werden entfernt.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launchSafe { container.tracking.deleteFood(f.id) }
                }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } },
        )
    }
}
