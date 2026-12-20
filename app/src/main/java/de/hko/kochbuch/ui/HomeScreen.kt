package de.hko.kochbuch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.data.RecipeWithCategories
import de.hko.kochbuch.util.Links
import kotlinx.coroutines.launch

private const val FAVORITES = -1L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onImportUrl: () -> Unit,
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onPlan: () -> Unit,
    onBatch: () -> Unit,
    onPdf: () -> Unit,
    onTab: (MainTab) -> Unit,
) {
    val recipesFlow = remember { container.repository.observeRecipes() }
    val categoriesFlow = remember { container.repository.observeCategories() }
    val recipes by recipesFlow.collectAsState(initial = null)
    val categories by categoriesFlow.collectAsState(initial = emptyList())
    val plannedFlow = remember { container.repository.observePlan() }
    val planned by plannedFlow.collectAsState(initial = emptyList())
    val plannedIds = remember(planned) { planned.mapNotNull { it.entry.recipeId }.toSet() }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    // null = alle Quellen, "" = ohne Link, sonst Webseite (z. B. "chefkoch.de")
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var sourceMenu by remember { mutableStateOf(false) }
    val sources = remember(recipes) {
        recipes.orEmpty().groupingBy { Links.sourceName(it.recipe.sourceUrl) }.eachCount()
            .toList().sortedWith(compareBy({ it.first.isEmpty() }, { -it.second }, { it.first }))
    }
    var menuOpen by remember { mutableStateOf(false) }

    val filtered = remember(recipes, query, selected, source) {
        val q = query.trim()
        recipes.orEmpty().filter { r ->
            val matchesCategory = when (selected) {
                null -> true
                FAVORITES -> r.recipe.favorite
                else -> r.categories.any { it.id == selected }
            }
            val matchesQuery = q.isEmpty() ||
                r.recipe.title.contains(q, ignoreCase = true) ||
                r.recipe.ingredients.any { it.contains(q, ignoreCase = true) }
            val matchesSource = source == null || Links.sourceName(r.recipe.sourceUrl) == source
            matchesCategory && matchesQuery && matchesSource
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kochbuch", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onPlan) {
                        BadgedBox(badge = {
                            if (planned.isNotEmpty()) Badge { Text("${planned.size}") }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ListAlt, "Wochenplan")
                        }
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Einstellungen") }
                },
            )
        },
        bottomBar = { MainTabsBar(MainTab.RECIPES, onTab) },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    onClick = { menuOpen = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("Rezept") },
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Foto scannen") },
                        leadingIcon = { Icon(Icons.Default.PhotoCamera, null) },
                        onClick = { menuOpen = false; onScan() },
                    )
                    DropdownMenuItem(
                        text = { Text("Von Webseite (Link)") },
                        leadingIcon = { Icon(Icons.Default.Link, null) },
                        onClick = { menuOpen = false; onImportUrl() },
                    )
                    DropdownMenuItem(
                        text = { Text("PDFs einlesen") },
                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                        onClick = { menuOpen = false; onPdf() },
                    )
                    DropdownMenuItem(
                        text = { Text("Mehrere Links auf einmal") },
                        leadingIcon = { Icon(Icons.Default.Link, null) },
                        onClick = { menuOpen = false; onBatch() },
                    )
                    DropdownMenuItem(
                        text = { Text("Selbst eintippen") },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menuOpen = false; onNew() },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Rezept oder Zutat suchen") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "Leeren") }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = selected == null && source == null,
                        onClick = { selected = null; source = null },
                        label = { Text("Alle") },
                    )
                }
                if (sources.size > 1) {
                    item {
                        Box {
                            FilterChip(
                                selected = source != null,
                                onClick = { sourceMenu = true },
                                label = {
                                    Text(
                                        when (source) {
                                            null -> "Quelle"
                                            "" -> "Ohne Quelle"
                                            else -> source!!
                                        },
                                    )
                                },
                                leadingIcon = { Icon(Icons.Default.Public, null, Modifier.size(18.dp)) },
                                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) },
                            )
                            DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Alle Quellen") },
                                    onClick = { source = null; sourceMenu = false },
                                )
                                sources.forEach { (name, count) ->
                                    DropdownMenuItem(
                                        text = { Text("${if (name.isEmpty()) "Ohne Quelle" else name}  ($count)") },
                                        onClick = { source = name; sourceMenu = false },
                                        trailingIcon = if (source == name) {
                                            { Icon(Icons.Default.Check, null) }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    FilterChip(
                        selected = selected == FAVORITES,
                        onClick = { selected = if (selected == FAVORITES) null else FAVORITES },
                        label = { Text("Favoriten") },
                        leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) },
                    )
                }
                items(categories, key = { it.id }) { c ->
                    FilterChip(
                        selected = selected == c.id,
                        onClick = { selected = if (selected == c.id) null else c.id },
                        label = { Text(c.name) },
                    )
                }
            }

            when {
                recipes == null -> Unit
                recipes!!.isEmpty() -> EmptyState(
                    "Noch keine Rezepte",
                    "Tippe unten rechts auf „Rezept“, um ein Foto zu scannen, einen Link zu importieren oder ein Rezept einzutippen.",
                )
                filtered.isEmpty() -> EmptyState("Nichts gefunden", "Andere Kategorie oder Suchbegriff probieren.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(165.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(filtered, key = { it.recipe.id }) { r ->
                        val isPlanned = r.recipe.id in plannedIds
                        RecipeCard(
                            container, r,
                            planned = isPlanned,
                            onTogglePlan = {
                                scope.launchSafe {
                                    if (isPlanned) container.repository.removeRecipeFromPlan(r.recipe.id)
                                    else container.repository.addToPlan(r.recipe.id)
                                }
                            },
                            onClick = { onOpen(r.recipe.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipeCard(
    container: AppContainer,
    item: RecipeWithCategories,
    planned: Boolean,
    onTogglePlan: () -> Unit,
    onClick: () -> Unit,
) {
    val r = item.recipe
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (r.imageFile != null) {
                AsyncImage(
                    model = container.images.url(r.imageFile),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Default.Restaurant, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(40.dp),
                )
            }
            // Zum Wochenplan
            IconButton(
                onClick = onTogglePlan,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(36.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(
                        if (planned) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    ),
            ) {
                Icon(
                    if (planned) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                    if (planned) "Vom Wochenplan entfernen" else "Zum Wochenplan",
                    tint = if (planned) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (r.favorite) {
                Icon(
                    Icons.Default.Star, "Favorit",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
                        .padding(3.dp).size(18.dp),
                )
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                r.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.categories.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    item.categories.joinToString(" · ") { it.name },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun EmptyState(title: String, text: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Default.Restaurant, null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

