package de.hko.kochbuch.data

import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.domain.Nutrition

/*
 * Datenklassen, mit denen die Bildschirme arbeiten. Die Daten liegen auf dem Kochbuch-Server;
 * Lebensmittel, Tagebuch-Einträge, Kategorien und Plan-Einträge kommen 1:1 aus der API.
 */

typealias FoodEntity = de.hko.kochbuch.api.Food
typealias LogEntry = de.hko.kochbuch.api.LogEntry
typealias CategoryEntity = de.hko.kochbuch.api.Category
typealias PlanEntry = de.hko.kochbuch.api.PlanEntry
typealias DayTotal = de.hko.kochbuch.api.DayTotal

data class RecipeEntity(
    val id: String,
    val title: String,
    val description: String = "",
    /** Anzahl Portionen, für die das Rezept geschrieben ist */
    val servings: Int = 4,
    /** z. B. "Portionen", "Stück", "Kuchen" */
    val servingsLabel: String = "Portionen",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    /** Eine Zutat pro Eintrag, z. B. "200 g Mehl" */
    val ingredients: List<String> = emptyList(),
    /** Ein Arbeitsschritt pro Eintrag */
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val sourceUrl: String? = null,
    /** Dateiname auf dem Server (/images/<name>) */
    val imageFile: String? = null,
    /** Favorit der angemeldeten Person */
    val favorite: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** Nährwerte pro Portion laut Rezept (Import oder selbst eingetragen) */
    val statedNutrition: Nutrition? = null,
    /** true = Angabe aus dem Rezept statt der aus den Zutaten berechneten Werte nutzen */
    val preferStatedNutrition: Boolean = false,
    /** Nährwerte pro Portion, wie sie gelten (vom Server berechnet) */
    val effectiveNutrition: Nutrition? = null,
    val categoryIds: List<Long> = emptyList(),
)

fun Recipe.toEntity() = RecipeEntity(
    id = id,
    title = title,
    description = description,
    servings = servings,
    servingsLabel = servingsLabel,
    prepTime = prepTime,
    cookTime = cookTime,
    totalTime = totalTime,
    ingredients = ingredients,
    steps = steps,
    notes = notes,
    sourceUrl = sourceUrl,
    imageFile = imageFile,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
    statedNutrition = nutrition,
    preferStatedNutrition = preferStatedNutrition,
    effectiveNutrition = effectiveNutrition,
    categoryIds = categoryIds,
)

data class RecipeWithCategories(
    val recipe: RecipeEntity,
    val categories: List<CategoryEntity>,
)

/** Eintrag im Wochenplan mit dem zugehörigen Rezept (falls es kein freier Text ist). */
data class PlanItem(
    val entry: PlanEntry,
    val recipe: RecipeEntity?,
)

/** Zuordnung einer Rezeptzutat zu einem Lebensmittel. */
data class IngredientFood(
    val recipeId: String,
    /** Zutatenname in Kleinbuchstaben, siehe GramEstimator.key */
    val ingredientKey: String,
    val foodId: Long,
    /** Gramm pro Mengeneinheit der Zutat (z. B. 1 bei "200 g", 80 bei "2 Zwiebeln") */
    val gramsPerUnit: Double,
)

data class IngredientFoodWithFood(
    val link: IngredientFood,
    val food: FoodEntity?,
)
