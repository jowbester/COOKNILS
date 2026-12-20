package de.hko.kochbuch.api

import de.hko.kochbuch.domain.Nutrition
import kotlinx.serialization.Serializable

/*
 * Datenformat der Server-API (JSON). Wird vom Server und von der Android-App genutzt;
 * die Weboberfläche hat dieselben Typen in web/src/lib/types.ts.
 */

// ---- Anmeldung ----

@Serializable
data class User(val id: Long, val name: String, val admin: Boolean)

@Serializable
data class LoginRequest(
    val name: String,
    val password: String,
    /** "web" = Cookie, "android" = Token in der Antwort */
    val client: String = "web",
)

@Serializable
data class LoginResponse(val user: User, val token: String? = null)

@Serializable
data class SetupState(val needsSetup: Boolean, val version: String)

@Serializable
data class NewUser(val name: String, val password: String, val admin: Boolean = false)

@Serializable
data class PasswordChange(val oldPassword: String = "", val newPassword: String)

// ---- Rezepte ----

@Serializable
data class Recipe(
    val id: String,
    val title: String,
    val description: String = "",
    val servings: Int = 4,
    val servingsLabel: String = "Portionen",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val sourceUrl: String? = null,
    /** Dateiname, abrufbar unter /images/<name> */
    val imageFile: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** Nährwerte pro Portion laut Rezept */
    val nutrition: Nutrition? = null,
    val preferStatedNutrition: Boolean = false,
    val categoryIds: List<Long> = emptyList(),
    /** Favorit der angemeldeten Person */
    val favorite: Boolean = false,
    /** Nährwerte pro Portion, wie sie gelten (berechnet oder laut Rezept) */
    val effectiveNutrition: Nutrition? = null,
)

/** Rezept zum Anlegen/Ändern, auch Ergebnis eines Imports (Entwurf). */
@Serializable
data class RecipeInput(
    val title: String = "",
    val description: String = "",
    val servings: Int = 4,
    val servingsLabel: String = "Portionen",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val sourceUrl: String? = null,
    /** Bereits gespeichertes oder hochgeladenes Bild (POST /api/images) */
    val imageFile: String? = null,
    /** Bild aus dem Internet, wird beim Speichern heruntergeladen */
    val imageUrl: String? = null,
    val categoryIds: List<Long> = emptyList(),
    /** Kategorienamen aus dem Import (werden bestehenden Kategorien zugeordnet) */
    val categoryNames: List<String> = emptyList(),
    val nutrition: Nutrition? = null,
    val favorite: Boolean? = null,
    /** updatedAt des Stands, der bearbeitet wurde: verhindert, dass Änderungen anderer überschrieben werden */
    val baseUpdatedAt: Long? = null,
    val createdAt: Long? = null,
)

@Serializable
data class Category(val id: Long, val name: String, val position: Int = 0)

@Serializable
data class NameInput(val name: String)

@Serializable
data class MoveInput(val delta: Int)

@Serializable
data class FlagInput(val value: Boolean)

@Serializable
data class IdResponse(val id: String)

@Serializable
data class ImageResponse(val file: String)

// ---- Wochenplan und Einkaufsliste (gemeinsam) ----

@Serializable
data class PlanEntry(val id: Long, val recipeId: String? = null, val note: String = "", val position: Int = 0)

@Serializable
data class PlanInput(val recipeId: String? = null, val note: String = "")

@Serializable
data class ShoppingRecipe(
    val id: String,
    val title: String,
    val servings: Int,
    val defaultServings: Int,
    val servingsLabel: String,
)

@Serializable
data class ShoppingItem(
    /** Stabiler Schlüssel zum Abhaken */
    val key: String,
    val text: String,
    val recipes: List<String>,
    val checked: Boolean = false,
)

@Serializable
data class ShoppingState(val recipes: List<ShoppingRecipe>, val items: List<ShoppingItem>)

@Serializable
data class ServingsInput(val servings: Int)

@Serializable
data class CheckInput(val key: String, val checked: Boolean)

// ---- Lebensmittel und Tagebuch ----

@Serializable
data class Food(
    /** 0 = noch nicht gespeichert (z. B. Treffer von Open Food Facts) */
    val id: Long = 0,
    val name: String,
    val brand: String = "",
    val barcode: String? = null,
    /** "custom" oder "off" (Open Food Facts) */
    val source: String = SOURCE_CUSTOM,
    val kcal100: Double,
    val protein100: Double = 0.0,
    val carbs100: Double = 0.0,
    val fat100: Double = 0.0,
    val servingGrams: Double? = null,
    /** Favorit der angemeldeten Person */
    val favorite: Boolean = false,
    /** Zuletzt von der angemeldeten Person genutzt */
    val lastUsed: Long = 0,
    val createdAt: Long = 0,
) {
    val per100 get() = Nutrition(kcal100, protein100, carbs100, fat100)
    val isCustom get() = source == SOURCE_CUSTOM
    val displayName get() = if (brand.isBlank()) name else "$name ($brand)"

    companion object {
        const val SOURCE_CUSTOM = "custom"
        const val SOURCE_OFF = "off"
    }
}

@Serializable
data class FavoriteFoodInput(val food: Food, val favorite: Boolean)

@Serializable
data class LogEntry(
    val id: Long = 0,
    /** LocalDate.toEpochDay() */
    val day: Long,
    val time: Long = 0,
    val name: String,
    val amount: Double = 1.0,
    val amountUnit: String = "",
    val kcal: Double,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val foodId: Long? = null,
    val recipeId: String? = null,
) {
    val nutrition get() = Nutrition(kcal, protein, carbs, fat)
}

@Serializable
data class DayTotal(val day: Long, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

@Serializable
data class LogFoodInput(val day: Long, val food: Food, val grams: Double)

@Serializable
data class LogRecipeInput(
    val day: Long,
    val recipeId: String,
    /** Gegessener Anteil des ganzen Rezepts in % */
    val percent: Double,
    /** Für wie viele Portionen gekocht wurde (Standard: wie im Rezept) */
    val servings: Int? = null,
)

@Serializable
data class LogQuickInput(val day: Long, val name: String, val nutrition: Nutrition)

@Serializable
data class AmountInput(val amount: Double)

@Serializable
data class DayInput(val day: Long)

// ---- Nährwerte von Rezepten ----

@Serializable
data class IngredientLink(val food: Food, val gramsPerUnit: Double)

@Serializable
data class IngredientInfo(
    val index: Int,
    val raw: String,
    val key: String,
    val isHeader: Boolean,
    val amount: Double? = null,
    val unit: String = "",
    val name: String = "",
    /** Zugeordnetes Lebensmittel */
    val link: IngredientLink? = null,
    /** Gramm der Zutat in der Grundmenge (aus Zuordnung oder geschätzt) */
    val grams: Double? = null,
    /** Nährwerte der Zutat in der Grundmenge */
    val nutrition: Nutrition? = null,
    /** Menge, mit der Gramm pro Einheit multipliziert werden (für Vorschläge) */
    val units: Double = 1.0,
    /** Geschätzte Gramm pro Einheit; null bei Stück-Angaben (dann Portionsgröße des Lebensmittels nehmen) */
    val gramsPerUnit: Double? = null,
)

@Serializable
data class RecipeNutrition(
    val perServing: Nutrition? = null,
    val computedPerServing: Nutrition? = null,
    val stated: Nutrition? = null,
    val preferStated: Boolean = false,
    val mapped: Int = 0,
    val ingredientCount: Int = 0,
    val ingredients: List<IngredientInfo> = emptyList(),
)

@Serializable
data class LinkIngredientInput(val index: Int, val food: Food, val grams: Double)

@Serializable
data class UnlinkIngredientInput(val index: Int)

// ---- Import ----

@Serializable
data class UrlImportInput(val url: String)

@Serializable
data class TextImportInput(val text: String, val useAi: Boolean = false)

@Serializable
data class ImportResult(
    val draft: RecipeInput,
    /** Gibt es schon ein Rezept mit diesem Link? */
    val existingId: String? = null,
)

@Serializable
data class BatchInput(val links: List<String>, val useAi: Boolean = false)

@Serializable
data class BatchItem(
    val label: String,
    /** WAITING, RUNNING, DONE, SKIPPED, FAILED */
    val status: String,
    val message: String = "",
    val recipeId: String? = null,
)

@Serializable
data class BatchState(val running: Boolean, val items: List<BatchItem>)

@Serializable
data class AiSettings(
    val provider: String = "anthropic",
    /** Beim Lesen nur maskiert ("…abcd"); beim Speichern: leer = unverändert lassen */
    val apiKey: String = "",
    val model: String = "",
    val baseUrl: String = "",
    val hasKey: Boolean = false,
)

@Serializable
data class AiProviderInfo(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyHint: String,
)

@Serializable
data class BackupImportResult(val added: Int, val updated: Int, val skipped: Int, val logEntries: Int)

@Serializable
data class ErrorResponse(val error: String)
