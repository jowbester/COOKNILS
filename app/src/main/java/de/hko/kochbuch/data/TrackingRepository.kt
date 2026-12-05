package de.hko.kochbuch.data

import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.Ingredient
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.RecipeNutritionCalc
import de.hko.kochbuch.importer.OpenFoodFacts
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Lebensmittel, Ernährungstagebuch und Nährwerte von Rezepten. */
class TrackingRepository(
    private val db: KochbuchDatabase,
    private val off: OpenFoodFacts,
) {
    private val foods = db.foodDao()
    private val log = db.logDao()
    private val links = db.ingredientFoodDao()

    // ---- Lebensmittel ----

    fun observeCustomFoods() = foods.observeCustom()
    fun observeRecentFoods() = foods.observeRecent()
    fun observeFavoriteFoods() = foods.observeFavorites()
    fun observeOwnAndFavoriteFoods() = foods.observeOwnAndFavorites()
    suspend fun getAllFoods() = foods.getAll()
    suspend fun getFood(id: Long) = foods.get(id)
    suspend fun searchLocal(query: String) = if (query.isBlank()) emptyList() else foods.search(query.trim())
    suspend fun searchOnline(query: String) = off.search(query)

    /** Sucht einen Barcode erst lokal, dann bei Open Food Facts. Ergebnis ist ggf. noch nicht gespeichert (id = 0). */
    suspend fun findBarcode(code: String): FoodEntity? = foods.byBarcode(code) ?: off.byBarcode(code)

    /**
     * Speichert ein Lebensmittel und gibt seine ID zurück.
     * Produkte von Open Food Facts werden nur einmal pro Barcode abgelegt.
     */
    suspend fun saveFood(food: FoodEntity): Long {
        if (food.id != 0L) {
            foods.update(food)
            return food.id
        }
        if (food.source == FoodEntity.SOURCE_OFF && food.barcode != null) {
            val existing = foods.byBarcode(food.barcode)
            if (existing != null && existing.source == FoodEntity.SOURCE_OFF) {
                foods.update(
                    food.copy(
                        id = existing.id, lastUsed = existing.lastUsed, createdAt = existing.createdAt,
                        favorite = food.favorite || existing.favorite,
                    ),
                )
                return existing.id
            }
        }
        return foods.insert(food)
    }

    suspend fun deleteFood(id: Long) = foods.delete(id)

    /**
     * Markiert ein Lebensmittel als Favorit (oder entfernt die Markierung). Noch nicht gespeicherte
     * Treffer von Open Food Facts werden dabei lokal abgelegt, damit sie auch offline verfügbar sind.
     * Gibt das gespeicherte Lebensmittel zurück.
     */
    suspend fun setFavorite(food: FoodEntity, favorite: Boolean): FoodEntity {
        val id = if (food.id == 0L) saveFood(food.copy(favorite = favorite)) else food.id
        foods.setFavorite(id, favorite)
        return foods.get(id) ?: food.copy(id = id, favorite = favorite)
    }

    // ---- Tagebuch ----

    fun observeDay(day: Long): Flow<List<LogEntry>> = log.observeDay(day)
    fun observeTotals(from: Long, to: Long): Flow<List<DayTotal>> = log.observeTotals(from, to)
    suspend fun getAllLogEntries() = log.getAll()

    suspend fun logFood(day: Long, food: FoodEntity, grams: Double) {
        val id = if (food.id == 0L) saveFood(food) else food.id
        val n = Nutrition.per100(food.per100, grams)
        log.insert(
            LogEntry(
                day = day, name = food.displayName, amount = grams, amountUnit = "g",
                kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat, foodId = id,
            ),
        )
        foods.touch(id, System.currentTimeMillis())
    }

    /** [whole] = Nährwerte des ganzen gekochten Rezepts, [percent] = gegessener Anteil. */
    suspend fun logRecipe(day: Long, recipe: RecipeEntity, whole: Nutrition, percent: Double) {
        val n = whole * (percent / 100.0)
        log.insert(
            LogEntry(
                day = day, name = recipe.title, amount = percent, amountUnit = "%",
                kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat, recipeId = recipe.id,
            ),
        )
    }

    suspend fun logQuick(day: Long, name: String, n: Nutrition) {
        log.insert(
            LogEntry(
                day = day, name = name.ifBlank { "Schnelleintrag" }, amount = 1.0, amountUnit = "",
                kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat,
            ),
        )
    }

    /** Menge ändern: Nährwerte werden anteilig umgerechnet. */
    suspend fun changeAmount(entry: LogEntry, amount: Double) {
        if (entry.amount <= 0.0 || amount <= 0.0) return
        val n = entry.nutrition * (amount / entry.amount)
        log.update(entry.copy(amount = amount, kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat))
    }

    suspend fun moveEntry(entry: LogEntry, day: Long) = log.update(entry.copy(day = day))
    suspend fun deleteEntry(id: Long) = log.delete(id)
    suspend fun restoreEntry(entry: LogEntry) = log.insert(entry.copy(id = 0))

    /** Für den Backup-Import: doppelte Einträge überspringen. */
    suspend fun importEntry(entry: LogEntry): Boolean {
        if (log.count(entry.day, entry.time, entry.name) > 0) return false
        log.insert(entry.copy(id = 0))
        return true
    }

    // ---- Nährwerte von Rezepten ----

    fun observeIngredientFoods(recipeId: String) = links.observeForRecipe(recipeId)
    suspend fun getIngredientFoods(recipeId: String) = links.getForRecipe(recipeId)
    suspend fun getAllIngredientFoods() = links.getAll()

    /** Ordnet eine Zutat einem Lebensmittel zu; [grams] gilt für die Menge, die im Rezept steht. */
    suspend fun linkIngredient(recipeId: String, ingredient: Ingredient, food: FoodEntity, grams: Double) {
        val id = if (food.id == 0L) saveFood(food) else food.id
        links.upsert(
            IngredientFood(
                recipeId = recipeId,
                ingredientKey = GramEstimator.key(ingredient),
                foodId = id,
                gramsPerUnit = grams / GramEstimator.units(ingredient),
            ),
        )
        foods.touch(id, System.currentTimeMillis())
    }

    suspend fun putIngredientLink(link: IngredientFood) = links.upsert(link)

    suspend fun unlinkIngredient(recipeId: String, ingredient: Ingredient) =
        links.delete(recipeId, GramEstimator.key(ingredient))

    suspend fun setPreferStated(recipeId: String, prefer: Boolean) =
        db.recipeDao().setPreferStatedNutrition(recipeId, prefer)

    /** Nährwerte pro Portion: berechnet aus Zutaten oder laut Rezept (je nach Auswahl), null wenn keine. */
    suspend fun perServing(recipe: RecipeEntity): Nutrition? {
        val result = calc(IngredientParser.parseAll(recipe.ingredients), links.getForRecipe(recipe.id))
        return choose(recipe, result)
    }

    companion object {
        /** Welche Werte gelten: berechnete, außer die Rezeptangabe ist gewünscht (oder nichts zugeordnet). */
        fun choose(recipe: RecipeEntity, result: RecipeNutritionCalc.Result): Nutrition? {
            val computed = if (result.hasAny) result.perServing(recipe.servings) else null
            val stated = recipe.statedNutrition
            return when {
                computed == null -> stated
                stated == null -> computed
                recipe.preferStatedNutrition -> stated
                else -> computed
            }
        }

        fun today(): Long = LocalDate.now().toEpochDay()

        fun calc(ingredients: List<Ingredient>, list: List<IngredientFoodWithFood>): RecipeNutritionCalc.Result =
            RecipeNutritionCalc.compute(
                ingredients,
                list.mapNotNull { l ->
                    l.food?.let { l.link.ingredientKey to RecipeNutritionCalc.Link(it.per100, l.link.gramsPerUnit) }
                }.toMap(),
            )
    }
}
