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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.RecipeEntity
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.Ingredient
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.formatNumber
import kotlinx.coroutines.launch

/** "pro Portion", "pro Stück" … */
fun perLabel(servingsLabel: String): String = when {
    servingsLabel.startsWith("Portion", true) || servingsLabel.startsWith("Person", true) -> "pro Portion"
    servingsLabel.isBlank() -> "pro Portion"
    else -> "pro $servingsLabel"
}

/** Nährwert-Bereich unter dem Rezept. */
@Composable
fun RecipeNutritionSection(
    container: AppContainer,
    recipe: RecipeEntity,
    ingredients: List<Ingredient>,
    servings: Int,
    onManageIngredients: () -> Unit,
    onTracked: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val linksFlow = remember(recipe.id) { container.tracking.observeIngredientFoods(recipe.id) }
    val links by linksFlow.collectAsState(initial = emptyList())
    val result = remember(links, ingredients) { TrackingRepository.calc(ingredients, links) }
    val stated = recipe.statedNutrition
    val computed = if (result.hasAny) result.perServing(recipe.servings) else null
    val perServing = TrackingRepository.choose(recipe, result)
    val usingComputed = computed != null && (stated == null || !recipe.preferStatedNutrition)
    var track by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 16.dp)) {
        SectionTitleInline("Nährwerte")
        if (stated != null && computed != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !recipe.preferStatedNutrition,
                    onClick = { scope.launchSafe { container.tracking.setPreferStated(recipe.id, false) } },
                    label = { Text("Aus Zutaten") },
                )
                FilterChip(
                    selected = recipe.preferStatedNutrition,
                    onClick = { scope.launchSafe { container.tracking.setPreferStated(recipe.id, true) } },
                    label = { Text("Laut Rezept") },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (perServing == null) {
            Text(
                "Für dieses Rezept sind keine Nährwerte hinterlegt. Trage sie beim Bearbeiten ein " +
                    "(z. B. aus dem Kochbuch) oder ordne die Zutaten Lebensmitteln zu – dann rechnet die App selbst.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        perLabel(recipe.servingsLabel),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    NutritionValues(perServing)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Ganzes Rezept ($servings ${recipe.servingsLabel}): ${kcalText(perServing.kcal * servings)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (usingComputed) {
                        Text(
                            "Berechnet aus ${result.mapped} von ${result.ingredients} Zutaten" +
                                if (result.mapped < result.ingredients) " – fehlende Zutaten zählen nicht mit" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (result.mapped < result.ingredients) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "Angabe aus dem Rezept",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { track = true }, enabled = perServing != null, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.LocalFireDepartment, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Gegessen")
            }
            OutlinedButton(onClick = onManageIngredients, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Zutaten")
            }
        }
    }

    if (track && perServing != null) {
        val whole = perServing * servings.toDouble()
        TrackRecipeDialog(
            title = recipe.title,
            whole = whole,
            servings = servings,
            servingsLabel = recipe.servingsLabel,
            people = rememberPeople(container),
            onDismiss = { track = false },
            onConfirm = { percent, day, others ->
                track = false
                scope.launchSafe {
                    container.tracking.logRecipe(day, recipe, percent, servings, others)
                    onTracked(trackedText(whole.kcal * percent / 100, others, day))
                }
            },
        )
    }
}

@Composable
private fun SectionTitleInline(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

/** Zutaten eines Rezepts Lebensmitteln (eigene oder Open Food Facts) zuordnen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IngredientNutritionScreen(
    container: AppContainer,
    recipeId: String,
    onBack: () -> Unit,
    onPick: (ingredientIndex: Int) -> Unit,
) {
    val recipeFlow = remember(recipeId) { container.repository.observeRecipe(recipeId) }
    val data by recipeFlow.collectAsState(initial = null)
    val linksFlow = remember(recipeId) { container.tracking.observeIngredientFoods(recipeId) }
    val links by linksFlow.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var changing by remember { mutableStateOf<Pair<Ingredient, FoodEntity>?>(null) }

    val r = data?.recipe
    val ingredients = remember(r?.ingredients) { IngredientParser.parseAll(r?.ingredients.orEmpty()) }
    val byKey = remember(links) { links.associateBy { it.link.ingredientKey } }
    val result = remember(links, ingredients) { TrackingRepository.calc(ingredients, links) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Zutaten zuordnen") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (r == null) {
            Box(Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "${perLabel(r.servingsLabel).replaceFirstChar { it.uppercase() }} " +
                                "(Rezept für ${r.servings} ${r.servingsLabel})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        NutritionValues(result.perServing(r.servings))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "${result.mapped} von ${result.ingredients} Zutaten zugeordnet",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Text(
                    "Tippe auf eine Zutat und wähle das passende Lebensmittel. Die Menge wird aus dem Rezept " +
                        "übernommen und kann angepasst werden. Kleinigkeiten wie Salz kannst du weglassen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            items(ingredients.withIndex().toList(), key = { it.index }) { (index, ing) ->
                if (ing.isHeader) {
                    Text(
                        ing.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                    )
                    return@items
                }
                val link = byKey[GramEstimator.key(ing)]
                val food = link?.food
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            if (food != null) changing = ing to food else onPick(index)
                        }
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(ing.raw, style = MaterialTheme.typography.bodyLarge)
                        if (food != null) {
                            val grams = GramEstimator.units(ing) * (link?.link?.gramsPerUnit ?: 0.0)
                            val n = Nutrition.per100(food.per100, grams)
                            Text(
                                "→ ${food.displayName}, ${formatNumber(grams)} g · ${kcalText(n.kcal)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                "nicht zugeordnet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { onPick(index) }) {
                        Icon(Icons.Default.Search, if (food != null) "Anderes Lebensmittel" else "Lebensmittel suchen")
                    }
                    if (food != null) {
                        IconButton(onClick = {
                            scope.launchSafe { container.tracking.unlinkIngredient(recipeId, ing) }
                        }) { Icon(Icons.Default.Close, "Zuordnung entfernen") }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }

    changing?.let { (ing, food) ->
        val link = byKey[GramEstimator.key(ing)]
        AmountDialog(
            food = food,
            initialGrams = link?.let { GramEstimator.units(ing) * it.link.gramsPerUnit },
            title = "Menge im Rezept",
            confirmLabel = "Übernehmen",
            hint = "Laut Rezept: ${ing.raw}",
            onDismiss = { changing = null },
            onConfirm = { grams, _ ->
                changing = null
                scope.launchSafe { container.tracking.linkIngredient(recipeId, ing, food, grams) }
            },
        )
    }
}

/** Vorschlag in Gramm für eine Rezeptzutat und ein gewähltes Lebensmittel. */
fun suggestIngredientGrams(ing: Ingredient, food: FoodEntity): Double? =
    GramEstimator.grams(ing, food.servingGrams)
