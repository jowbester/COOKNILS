package de.hko.kochbuch.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.data.RecipeEntity
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.util.Bring
import de.hko.kochbuch.util.Links
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecipeDetailScreen(
    container: AppContainer,
    recipeId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCook: (Int) -> Unit,
    onNutrition: () -> Unit,
) {
    val flow = remember(recipeId) { container.repository.observeRecipe(recipeId) }
    val loaded by flow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val plannedFlow = remember { container.repository.observePlannedIds() }
    val plannedIds by plannedFlow.collectAsState(initial = emptyList())
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showBring by remember { mutableStateOf(false) }
    var servings by rememberSaveable(recipeId) { mutableStateOf(0) }

    val data = loaded ?: run {
        Scaffold(topBar = {
            TopAppBar(title = {}, navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            })
        }) { Box(Modifier.padding(it)) }
        return
    }
    val r = data.recipe
    LaunchedEffect(r.id) { if (servings == 0) servings = r.servings }
    val current = if (servings == 0) r.servings else servings
    val factor = current.toDouble() / r.servings.coerceAtLeast(1)
    val ingredients = remember(r.ingredients) { IngredientParser.parseAll(r.ingredients) }
    val numbers = remember(r.steps) { stepNumbers(r.steps) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
                actions = {
                    IconButton(onClick = { scope.launchSafe { container.repository.setFavorite(r.id, !r.favorite) } }) {
                        Icon(
                            if (r.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                            "Favorit",
                            tint = if (r.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Bearbeiten") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Mehr") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Als Text teilen") },
                                onClick = {
                                    menuOpen = false
                                    shareRecipe(context, r, ingredients.map { it.format(factor) }, current)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Löschen") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = { menuOpen = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            if (r.imageFile != null) {
                item {
                    AsyncImage(
                        model = container.images.url(r.imageFile),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(r.title, style = MaterialTheme.typography.headlineSmall)
                    if (r.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(r.description, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (data.categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            data.categories.forEach { SuggestionChip(onClick = {}, label = { Text(it.name) }) }
                        }
                    }
                    val times = listOfNotNull(
                        r.prepTime.takeIf { it.isNotBlank() }?.let { "Vorbereitung $it" },
                        r.cookTime.takeIf { it.isNotBlank() }?.let { "Kochen/Backen $it" },
                        r.totalTime.takeIf { it.isNotBlank() }?.let { "Gesamt $it" },
                    )
                    if (times.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Timer, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            Text(times.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    val onPlan = r.id in plannedIds
                    Button(onClick = { onCook(current) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.RestaurantMenu, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Kochmodus")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showBring = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.ShoppingCart, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Einkaufen")
                        }
                        val planClick = {
                            scope.launchSafe {
                                if (onPlan) {
                                    container.repository.removeRecipeFromPlan(r.id)
                                    snackbar.showSnackbar("Vom Wochenplan entfernt")
                                } else {
                                    container.repository.addToPlan(r.id)
                                    snackbar.showSnackbar("Zum Wochenplan hinzugefügt")
                                }
                            }
                            Unit
                        }
                        if (onPlan) {
                            FilledTonalButton(onClick = planClick, modifier = Modifier.weight(1f)) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAddCheck, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Geplant")
                            }
                        } else {
                            OutlinedButton(onClick = planClick, modifier = Modifier.weight(1f)) {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Planen")
                            }
                        }
                    }
                }
            }
            item {
                SectionTitle("Zutaten")
                ServingsStepper(
                    servings = current,
                    label = r.servingsLabel,
                    onChange = { servings = it },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            itemsIndexed(ingredients) { _, ing ->
                Box(Modifier.padding(horizontal = 16.dp)) { IngredientRow(ing, factor) }
            }
            if (r.steps.isNotEmpty()) {
                item { SectionTitle("Zubereitung") }
                itemsIndexed(r.steps) { index, step ->
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                        StepRow(numbers[index], step)
                    }
                }
            }
            item {
                RecipeNutritionSection(
                    container = container,
                    recipe = r,
                    ingredients = ingredients,
                    servings = current,
                    onManageIngredients = onNutrition,
                    onTracked = { msg -> scope.launchSafe { snackbar.showSnackbar(msg) } },
                )
            }
            if (r.notes.isNotBlank()) {
                item {
                    SectionTitle("Notizen")
                    Text(r.notes, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            r.sourceUrl?.let { source ->
                item {
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    if (Links.isWebUrl(source)) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Links.webUrl(source))))
                                }
                            },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Links.sourceName(source), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Text("Quelle: $source", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Rezept löschen?") },
            text = { Text("„${r.title}“ wird endgültig gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launchSafe {
                        container.repository.deleteRecipe(r.id)
                        onBack()
                    }
                }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }

    if (showBring) {
        BringDialog(
            recipe = r,
            lines = ingredients.filter { !it.isHeader }.map { it.format(factor) },
            servings = current,
            onDismiss = { showBring = false },
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun BringDialog(recipe: RecipeEntity, lines: List<String>, servings: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val selected = remember(lines) { mutableStateListOf(*lines.map { true }.toTypedArray()) }
    val installed = remember { Bring.isInstalled(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auf die Einkaufsliste") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (!installed) {
                    Text(
                        "Bring ist auf diesem Handy nicht installiert – die Liste kann trotzdem geteilt werden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val webSource = recipe.sourceUrl?.takeIf { Links.isWebUrl(it) }?.let { Links.webUrl(it) }
                if (webSource != null) {
                    Text(
                        "Bring-Import übernimmt das Originalrezept von der Webseite (für $servings ${recipe.servingsLabel}). " +
                            "In Bring kannst du dann abwählen, was du schon hast.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            Bring.importFromUrl(context, webSource, recipe.servings, servings)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Mit Bring importieren") }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                }
                Text("Was fehlt dir? Abhaken und als Liste teilen:", style = MaterialTheme.typography.bodySmall)
                lines.forEachIndexed { i, line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = selected[i], onCheckedChange = { selected[i] = it })
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Bring.shareList(context, recipe.title, lines.filterIndexed { i, _ -> selected[i] })
                onDismiss()
            }) { Text("Liste teilen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

private fun shareRecipe(context: android.content.Context, r: RecipeEntity, ingredients: List<String>, servings: Int) {
    val text = buildString {
        appendLine(r.title)
        appendLine()
        appendLine("Zutaten für $servings ${r.servingsLabel}:")
        ingredients.forEach { appendLine("• $it") }
        if (r.steps.isNotEmpty()) {
            appendLine()
            appendLine("Zubereitung:")
            r.steps.forEachIndexed { i, s -> appendLine("${i + 1}. $s") }
        }
        r.sourceUrl?.let { appendLine(); appendLine(if (Links.isWebUrl(it)) it else "Quelle: $it") }
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, r.title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Rezept teilen"))
}
