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
    /** "custom", "off" (Open Food Facts) oder "bls" (Bundeslebensmittelschlüssel) */
    val source: String = SOURCE_CUSTOM,
    val kcal100: Double,
    val protein100: Double = 0.0,
    val carbs100: Double = 0.0,
    val fat100: Double = 0.0,
    val servingGrams: Double? = null,
    /** Weitere Nährwerte pro 100 g (gesättigte Fettsäuren, Zucker, …), soweit bekannt */
    val extra100: NutritionExtra? = null,
    /** Nutri-Score "a" bis "e" (Open Food Facts) */
    val nutriScore: String? = null,
    /** NOVA-Gruppe 1–4: Verarbeitungsgrad (Open Food Facts) */
    val nova: Int? = null,
    /** Favorit der angemeldeten Person */
    val favorite: Boolean = false,
    /** Zuletzt von der angemeldeten Person genutzt */
    val lastUsed: Long = 0,
    val createdAt: Long = 0,
    /** Schlüssel in der Quelldatenbank, z. B. der BLS-Code „F110100“ */
    val code: String? = null,
) {
    val per100 get() = Nutrition(kcal100, protein100, carbs100, fat100)
    val isCustom get() = source == SOURCE_CUSTOM
    val displayName get() = if (brand.isBlank()) name else "$name ($brand)"

    companion object {
        const val SOURCE_CUSTOM = "custom"
        const val SOURCE_OFF = "off"
        const val SOURCE_BLS = "bls"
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
    /** Weitere Nährwerte für die gegessene Menge (Stand beim Eintragen) */
    val extra: NutritionExtra? = null,
    val nutriScore: String? = null,
    val nova: Int? = null,
    /** Name der Person, die den Eintrag für einen eingetragen hat (null = selbst) */
    val addedBy: String? = null,
) {
    val nutrition get() = Nutrition(kcal, protein, carbs, fat)
}

/**
 * Nährwerte über Kalorien und Makros hinaus, jeweils in Gramm.
 * null = unbekannt (nicht 0).
 */
@Serializable
data class NutritionExtra(
    val saturatedFat: Double? = null,
    val monounsaturatedFat: Double? = null,
    val polyunsaturatedFat: Double? = null,
    val sugar: Double? = null,
    val fiber: Double? = null,
    val salt: Double? = null,
) {
    val isEmpty
        get() = saturatedFat == null && monounsaturatedFat == null && polyunsaturatedFat == null &&
            sugar == null && fiber == null && salt == null

    operator fun times(factor: Double) = NutritionExtra(
        saturatedFat?.times(factor),
        monounsaturatedFat?.times(factor),
        polyunsaturatedFat?.times(factor),
        sugar?.times(factor),
        fiber?.times(factor),
        salt?.times(factor),
    )

    /** Ungesättigte Fettsäuren: aus einfach + mehrfach ungesättigt oder (ungefähr) Fett minus gesättigt. */
    fun unsaturatedFat(fat: Double): Double? = when {
        monounsaturatedFat != null && polyunsaturatedFat != null -> monounsaturatedFat + polyunsaturatedFat
        saturatedFat != null && fat >= saturatedFat -> fat - saturatedFat
        else -> null
    }

    companion object {
        fun orNull(e: NutritionExtra?) = e?.takeUnless { it.isEmpty }
    }
}

/** Ausführliche Angaben zu einem Lebensmittel (bei Produkten von Open Food Facts). */
@Serializable
data class FoodDetails(
    val food: Food,
    /** Zutatenliste wie auf der Packung */
    val ingredients: String? = null,
    /** Allergene, deutsch benannt */
    val allergens: List<String> = emptyList(),
    /** „Kann Spuren enthalten von …“ */
    val traces: List<String> = emptyList(),
    /** Zusatzstoffe, z. B. "E330" */
    val additives: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    /** Packungsgröße, z. B. "500 g" */
    val quantity: String? = null,
    val imageUrl: String? = null,
    /** Ampel pro 100 g: Schlüssel fat, saturated-fat, sugars, salt; Werte low, moderate, high */
    val nutrientLevels: Map<String, String> = emptyMap(),
    /** Seite bei Open Food Facts */
    val url: String? = null,
    /** Wann die Angaben zuletzt von Open Food Facts geholt wurden (0 = nie) */
    val fetchedAt: Long = 0,
    /** Hinweis, wenn Open Food Facts gerade nicht erreichbar war */
    val message: String? = null,
    /** NOVA-Gruppe wurde von der KI anhand der Zutaten geschätzt */
    val novaEstimated: Boolean = false,
) {
    /** Enthält mehr als nur das Lebensmittel selbst */
    val hasContent
        get() = !ingredients.isNullOrBlank() || allergens.isNotEmpty() || traces.isNotEmpty() ||
            additives.isNotEmpty() || labels.isNotEmpty() || !quantity.isNullOrBlank()
}

@Serializable
data class DayTotal(val day: Long, val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

@Serializable
data class LogFoodInput(
    val day: Long,
    val food: Food,
    /** Eigene Menge; 0, wenn nur für andere eingetragen wird */
    val grams: Double,
    /** Mengen für andere Personen (Gramm) */
    val others: List<Portion> = emptyList(),
)

/** Menge für eine andere Person: Gramm bei Lebensmitteln, Prozent des ganzen Rezepts bei Rezepten. */
@Serializable
data class Portion(val userId: Long, val amount: Double)

@Serializable
data class LogRecipeInput(
    val day: Long,
    val recipeId: String,
    /** Eigener gegessener Anteil des ganzen Rezepts in %; 0, wenn nur für andere eingetragen wird */
    val percent: Double,
    /** Für wie viele Portionen gekocht wurde (Standard: wie im Rezept) */
    val servings: Int? = null,
    /** Anteile anderer Personen in % des ganzen Rezepts */
    val others: List<Portion> = emptyList(),
)

/** Neues Rezept aus eigenen Tagebucheinträgen (Lebensmitteln mit Grammangabe). */
@Serializable
data class RecipeFromLogInput(
    val entryIds: List<Long>,
    val title: String,
    /** Wie viele Portionen die eingetragenen Mengen zusammen ergeben */
    val servings: Int = 1,
    val categoryIds: List<Long> = emptyList(),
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

/** Home Assistant per MQTT: gilt für den ganzen Server, nur Admins dürfen sie sehen und ändern. */
@Serializable
data class MqttSettings(
    val enabled: Boolean = false,
    /** Adresse des MQTT-Brokers, z. B. "192.168.178.20", "192.168.178.20:1883" oder "mqtts://ha.local:8883" */
    val server: String = "",
    val username: String = "",
    /** Wird nie zurückgegeben; beim Speichern: leer = unverändert lassen, "-" = löschen */
    val password: String = "",
    val hasPassword: Boolean = false,
    /** Zeitpunkt des letzten Sendeversuchs (ms), 0 = noch nie */
    val lastSent: Long = 0,
    val lastOk: Boolean = false,
    val lastMessage: String = "",
)

@Serializable
data class MqttSendResult(val ok: Boolean, val message: String, val time: Long)

@Serializable
data class BackupImportResult(val added: Int, val updated: Int, val skipped: Int, val logEntries: Int)

@Serializable
data class ErrorResponse(val error: String)
