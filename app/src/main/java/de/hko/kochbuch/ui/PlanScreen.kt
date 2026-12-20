package de.hko.kochbuch.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.data.PlanItem
import kotlinx.coroutines.launch

/**
 * Einfacher Wochenplan: eine Liste der nächsten Gerichte, ohne Kalender.
 * Nach dem Kochen abhaken – dann verschwindet der Eintrag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onShoppingList: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val planFlow = remember { container.repository.observePlan() }
    val plan by planFlow.collectAsState(initial = null)
    var note by remember { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun addNote() {
        val text = note.trim()
        if (text.isEmpty()) return
        note = ""
        scope.launchSafe { container.repository.addToPlan(null, text) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wochenplan") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
                actions = {
                    if (!plan.isNullOrEmpty()) {
                        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Default.DeleteSweep, "Alle entfernen") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val items = plan.orEmpty()
                if (plan != null && items.isEmpty()) {
                    item {
                        Text(
                            "Noch nichts geplant. Füge hier oder im Rezept über das Listen-Symbol " +
                                "die Gerichte hinzu, die du als Nächstes kochen willst.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(items, key = { _, it -> it.entry.id }) { index, item ->
                    PlanRow(
                        container = container,
                        item = item,
                        canMoveUp = index > 0,
                        canMoveDown = index < items.lastIndex,
                        onOpen = { item.recipe?.let { onOpenRecipe(it.id) } },
                        onUp = { scope.launchSafe { container.repository.movePlanEntry(item.entry.id, -1) } },
                        onDown = { scope.launchSafe { container.repository.movePlanEntry(item.entry.id, 1) } },
                        onDone = { scope.launchSafe { container.repository.removeFromPlan(item.entry.id) } },
                    )
                }
            }
            HorizontalDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Rezept")
                    }
                    Button(
                        onClick = onShoppingList,
                        enabled = plan.orEmpty().any { it.recipe != null },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.ShoppingCart, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Einkaufsliste")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("Oder freier Eintrag, z. B. „Reste“") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { addNote() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(onClick = { addNote() }, enabled = note.isNotBlank()) {
                        Icon(Icons.Default.Add, "Eintrag hinzufügen")
                    }
                }
            }
        }
    }

    if (showPicker) {
        RecipePickerDialog(
            container = container,
            onDismiss = { showPicker = false },
            onPick = { id ->
                showPicker = false
                scope.launchSafe { container.repository.addToPlan(id) }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Plan leeren?") },
            text = { Text("Alle Einträge werden aus dem Wochenplan entfernt. Die Rezepte bleiben erhalten.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launchSafe { container.repository.clearPlan() }
                }) { Text("Leeren") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun PlanRow(
    container: AppContainer,
    item: PlanItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpen: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDone: () -> Unit,
) {
    val recipe = item.recipe
    Card(Modifier.fillMaxWidth().clickable(enabled = recipe != null, onClick = onOpen)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(56.dp).clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val image = recipe?.imageFile
                if (image != null) {
                    AsyncImage(
                        model = container.images.url(image),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        if (recipe != null) Icons.Default.Restaurant else Icons.AutoMirrored.Filled.Notes,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                recipe?.title ?: item.entry.note,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Column {
                IconButton(onClick = onUp, enabled = canMoveUp, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.KeyboardArrowUp, "Nach oben")
                }
                IconButton(onClick = onDown, enabled = canMoveDown, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.KeyboardArrowDown, "Nach unten")
                }
            }
            FilledTonalIconButton(onClick = onDone) {
                Icon(Icons.Default.Check, "Gekocht – entfernen")
            }
        }
    }
}

@Composable
private fun RecipePickerDialog(container: AppContainer, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val flow = remember { container.repository.observeRecipes() }
    val recipes by flow.collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    val filtered = recipes.filter { query.isBlank() || it.recipe.title.contains(query.trim(), ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rezept wählen") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Suchen") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(filtered, key = { it.recipe.id }) { r ->
                        ListItem(
                            headlineContent = { Text(r.recipe.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = if (r.categories.isNotEmpty()) {
                                { Text(r.categories.joinToString(" · ") { it.name }) }
                            } else null,
                            modifier = Modifier.clickable { onPick(r.recipe.id) },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
