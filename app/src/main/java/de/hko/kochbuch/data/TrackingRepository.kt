package de.hko.kochbuch.data

import android.net.Uri
import de.hko.kochbuch.api.AmountInput
import de.hko.kochbuch.api.DayInput
import de.hko.kochbuch.api.FavoriteFoodInput
import de.hko.kochbuch.api.FlagInput
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.IdResponse
import de.hko.kochbuch.api.LinkIngredientInput
import de.hko.kochbuch.api.LogFoodInput
import de.hko.kochbuch.api.LogQuickInput
import de.hko.kochbuch.api.LogRecipeInput
import de.hko.kochbuch.api.Portion
import de.hko.kochbuch.api.RecipeFromLogInput
import de.hko.kochbuch.api.RecipeNutrition
import de.hko.kochbuch.api.UnlinkIngredientInput
import de.hko.kochbuch.api.User
import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.Ingredient
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.RecipeNutritionCalc
import kotlinx.coroutines.flow.Flow
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate

/** Lebensmittel, Ernährungstagebuch (je Person) und Nährwerte von Rezepten – alles auf dem Server. */
class TrackingRepository(
    private val api: Api,
    private val live: Live,
) {
    // ---- Lebensmittel ----

    private fun foodList(list: String): Flow<List<FoodEntity>> =
        live.watch(Live.FOODS) { api.get<List<FoodEntity>>("api/foods?list=$list") }

    fun observeCustomFoods() = foodList("custom")
    fun observeRecentFoods() = foodList("recent")
    fun observeFavoriteFoods() = foodList("favorites")
    fun observeOwnAndFavoriteFoods() = foodList("own")

    suspend fun getFood(id: Long): FoodEntity? = try {
        api.get<FoodEntity>("api/foods/$id")
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    /** Ausführliche Angaben (bei Produkten von Open Food Facts beim ersten Mal vom Server nachgeladen). */
    suspend fun foodDetails(id: Long): FoodDetails = api.get("api/foods/$id/details")

    /** Fotos einer Verpackung (JPEG) von der KI auslesen lassen; das Ergebnis ist noch nicht gespeichert. */
    suspend fun foodFromPhotos(jpegs: List<ByteArray>, barcode: String?): FoodDetails {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        barcode?.takeIf { it.isNotBlank() }?.let { body.addFormDataPart("barcode", it) }
        jpegs.forEachIndexed { i, bytes ->
            body.addFormDataPart("file", "foto${i + 1}.jpg", bytes.toRequestBody(Api.JPEG))
        }
        return api.upload("api/foods/ai", body.build())
    }

    /** Eigenes Lebensmittel mit Zutaten, Allergenen usw. speichern. */
    suspend fun saveFoodWithDetails(details: FoodDetails): FoodEntity {
        val saved: FoodEntity = api.post("api/foods/details", details)
        live.touch(Live.FOODS)
        return saved
    }

    suspend fun searchLocal(query: String): List<FoodEntity> =
        if (query.isBlank()) emptyList() else api.get("api/foods?q=${Uri.encode(query.trim())}")

    suspend fun searchOnline(query: String): List<FoodEntity> = api.get("api/off/search?q=${Uri.encode(query.trim())}")

    /** Sucht einen Barcode erst unter den gespeicherten, dann bei Open Food Facts (dann noch nicht gespeichert, id = 0). */
    suspend fun findBarcode(code: String): FoodEntity? = try {
        api.get<FoodEntity>("api/foods/barcode/${Uri.encode(code)}")
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    /** Speichert ein Lebensmittel und gibt seine ID zurück (Open-Food-Facts-Produkte nur einmal pro Barcode). */
    suspend fun saveFood(food: FoodEntity): Long {
        val saved: FoodEntity = api.post("api/foods", food)
        live.touch(Live.FOODS)
        return saved.id
    }

    suspend fun deleteFood(id: Long) {
        api.delete("api/foods/$id")
        live.touch(Live.FOODS, Live.RECIPES)
    }

    /** Markiert ein Lebensmittel als Favorit; noch nicht gespeicherte Treffer werden dabei gespeichert. */
    suspend fun setFavorite(food: FoodEntity, favorite: Boolean): FoodEntity {
        val saved: FoodEntity = api.put("api/foods/favorite", FavoriteFoodInput(food, favorite))
        live.touch(Live.FOODS)
        return saved
    }

    // ---- Tagebuch ----

    fun observeDay(day: Long): Flow<List<LogEntry>> = live.watch(Live.LOG) { api.get<List<LogEntry>>("api/log?day=$day") }

    fun observeTotals(from: Long, to: Long): Flow<List<DayTotal>> =
        live.watch(Live.LOG) { api.get<List<DayTotal>>("api/log/totals?from=$from&to=$to") }

    /** Alle Personen auf dem Server (zum Mittracken). */
    suspend fun users(): List<User> = api.get("api/users")

    /** [grams] = eigene Menge (0 = nur für andere), [others] = Mengen für andere Personen. */
    suspend fun logFood(day: Long, food: FoodEntity, grams: Double, others: List<Portion> = emptyList()) {
        api.send("POST", "api/log/food", LogFoodInput(day, food, grams, others))
        live.touch(Live.LOG, Live.FOODS)
    }

    /** [percent] = gegessener Anteil des ganzen Rezepts, gekocht für [servings] Portionen. */
    suspend fun logRecipe(day: Long, recipe: RecipeEntity, percent: Double, servings: Int, others: List<Portion> = emptyList()) {
        api.send("POST", "api/log/recipe", LogRecipeInput(day, recipe.id, percent, servings, others))
        live.touch(Live.LOG)
    }

    suspend fun logQuick(day: Long, name: String, n: Nutrition) {
        api.send("POST", "api/log/quick", LogQuickInput(day, name.ifBlank { "Schnelleintrag" }, n))
        live.touch(Live.LOG)
    }

    /** Menge ändern: Nährwerte werden anteilig umgerechnet. */
    suspend fun changeAmount(entry: LogEntry, amount: Double) {
        if (entry.amount <= 0.0 || amount <= 0.0) return
        api.send("PUT", "api/log/${entry.id}/amount", AmountInput(amount))
        live.touch(Live.LOG)
    }

    suspend fun moveEntry(entry: LogEntry, day: Long) {
        api.send("PUT", "api/log/${entry.id}/day", DayInput(day))
        live.touch(Live.LOG)
    }

    suspend fun deleteEntry(id: Long) {
        api.delete("api/log/$id")
        live.touch(Live.LOG)
    }

    suspend fun restoreEntry(entry: LogEntry) {
        api.send("POST", "api/log/restore", entry)
        live.touch(Live.LOG)
    }

    /** Neues Rezept aus getrackten Lebensmitteln; die Zutaten sind schon zugeordnet. Gibt die ID zurück. */
    suspend fun recipeFromEntries(entries: List<LogEntry>, title: String, servings: Int): String {
        val id = api.post<RecipeFromLogInput, IdResponse>(
            "api/recipes/from-log", RecipeFromLogInput(entries.map { it.id }, title.trim(), servings),
        ).id
        live.touch(Live.RECIPES)
        return id
    }

    // ---- Nährwerte von Rezepten ----

    private suspend fun nutrition(recipeId: String): RecipeNutrition =
        api.get("api/recipes/${Uri.encode(recipeId)}/nutrition")

    /** Zuordnungen der Zutaten eines Rezepts zu Lebensmitteln (gemeinsam für alle). */
    fun observeIngredientFoods(recipeId: String): Flow<List<IngredientFoodWithFood>> =
        live.watch(Live.RECIPES, Live.FOODS) {
            nutrition(recipeId).ingredients.mapNotNull { info ->
                info.link?.let {
                    IngredientFoodWithFood(IngredientFood(recipeId, info.key, it.food.id, it.gramsPerUnit), it.food)
                }
            }
        }

    /** Nummer der Zutat, wie der Server sie zählt (leere Zeilen nicht mitgezählt). */
    private suspend fun indexOf(recipeId: String, ingredient: Ingredient): Int {
        val lines = api.get<de.hko.kochbuch.api.Recipe>("api/recipes/${Uri.encode(recipeId)}").ingredients
        val key = GramEstimator.key(ingredient)
        val index = IngredientParser.parseAll(lines).indexOfFirst { GramEstimator.key(it) == key }
        if (index < 0) throw ApiException(404, "Zutat nicht gefunden – wurde das Rezept inzwischen geändert?")
        return index
    }

    /** Ordnet eine Zutat einem Lebensmittel zu; [grams] gilt für die Menge, die im Rezept steht. */
    suspend fun linkIngredient(recipeId: String, ingredient: Ingredient, food: FoodEntity, grams: Double) {
        api.put<LinkIngredientInput, RecipeNutrition>(
            "api/recipes/${Uri.encode(recipeId)}/ingredients/link",
            LinkIngredientInput(indexOf(recipeId, ingredient), food, grams),
        )
        live.touch(Live.RECIPES, Live.FOODS)
    }

    suspend fun unlinkIngredient(recipeId: String, ingredient: Ingredient) {
        api.put<UnlinkIngredientInput, RecipeNutrition>(
            "api/recipes/${Uri.encode(recipeId)}/ingredients/unlink",
            UnlinkIngredientInput(indexOf(recipeId, ingredient)),
        )
        live.touch(Live.RECIPES)
    }

    suspend fun setPreferStated(recipeId: String, prefer: Boolean) {
        api.send("PUT", "api/recipes/${Uri.encode(recipeId)}/prefer-stated", FlagInput(prefer))
        live.touch(Live.RECIPES)
    }

    /** Nährwerte pro Portion: berechnet aus Zutaten oder laut Rezept (je nach Auswahl), null wenn keine. */
    suspend fun perServing(recipe: RecipeEntity): Nutrition? =
        runCatching { nutrition(recipe.id).perServing }.getOrElse { recipe.effectiveNutrition }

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
