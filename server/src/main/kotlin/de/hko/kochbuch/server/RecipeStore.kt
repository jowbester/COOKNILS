package de.hko.kochbuch.server

import de.hko.kochbuch.api.Category
import de.hko.kochbuch.api.PlanEntry
import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.api.RecipeFromLogInput
import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.api.ShoppingItem
import de.hko.kochbuch.api.ShoppingRecipe
import de.hko.kochbuch.api.ShoppingState
import de.hko.kochbuch.domain.CategoryGuesser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.RecipeFromFoods
import de.hko.kochbuch.domain.ShoppingList
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.sql.ResultSet
import java.util.UUID

/** Gemeinsame Daten: Rezepte, Kategorien, Wochenplan und Einkaufsliste. */
class RecipeStore(
    private val db: Db,
    private val images: Images,
    private val events: Events,
) {
    lateinit var tracking: TrackingStore

    // ---- Rezepte ----

    fun all(userId: Long): List<Recipe> = db.tx {
        val categories = categoryMap()
        val favorites = favorites(userId)
        val recipes = query("SELECT * FROM recipes ORDER BY title COLLATE NOCASE") { toRecipe(it) }
        val nutrition = tracking.effectiveNutritionAll(recipes)
        recipes.map {
            it.copy(
                categoryIds = categories[it.id].orEmpty(),
                favorite = it.id in favorites,
                effectiveNutrition = nutrition[it.id],
            )
        }
    }

    fun get(userId: Long, id: String): Recipe? = db.tx {
        val recipe = queryOne("SELECT * FROM recipes WHERE id = ?", id) { toRecipe(it) } ?: return@tx null
        recipe.copy(
            categoryIds = query("SELECT category_id FROM recipe_categories WHERE recipe_id = ?", id) { it.getLong(1) },
            favorite = queryOne("SELECT 1 FROM recipe_favorites WHERE user_id = ? AND recipe_id = ?", userId, id) { true } == true,
            effectiveNutrition = tracking.effectiveNutrition(recipe),
        )
    }

    /** Rohdaten ohne personenbezogene Felder. */
    fun raw(id: String): Recipe? = db.tx { queryOne("SELECT * FROM recipes WHERE id = ?", id) { toRecipe(it) } }

    fun findBySourceUrl(url: String): String? =
        db.tx { queryOne("SELECT id FROM recipes WHERE source_url = ? LIMIT 1", url) { it.getString(1) } }

    /**
     * Legt ein Rezept an ([id] = null) oder ändert es. Bilder aus dem Internet werden heruntergeladen.
     * Gibt die ID zurück.
     */
    fun save(userId: Long, id: String?, input: RecipeInput): String {
        // Herunterladen außerhalb der Transaktion, das kann dauern
        val downloaded = input.imageUrl?.takeIf { input.imageFile == null }?.let { images.saveFromUrl(it) }
        val imageFile = downloaded ?: input.imageFile?.takeIf { images.file(it) != null }
        var oldImage: String? = null

        val recipeId = db.tx {
            val old = id?.let { queryOne("SELECT * FROM recipes WHERE id = ?", it) { r -> toRecipe(r) } }
            if (id != null && old == null) throw NotFound("Rezept nicht gefunden")
            if (old != null && input.baseUpdatedAt != null && old.updatedAt != input.baseUpdatedAt) {
                throw Conflict("Das Rezept wurde inzwischen von jemand anderem geändert. Bitte neu laden.")
            }
            val newId = id ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val n = input.nutrition
            val values = arrayOf<Any?>(
                input.title.trim().ifEmpty { "Ohne Titel" },
                input.description.trim(),
                input.servings.coerceAtLeast(1),
                input.servingsLabel.trim().ifEmpty { "Portionen" },
                input.prepTime.trim(), input.cookTime.trim(), input.totalTime.trim(),
                encodeList(input.ingredients.map { it.trim() }.filter { it.isNotEmpty() }),
                encodeList(input.steps.map { it.trim() }.filter { it.isNotEmpty() }),
                input.notes.trim(),
                input.sourceUrl?.trim()?.ifEmpty { null },
                imageFile,
                n?.kcal, n?.protein, n?.carbs, n?.fat,
            )
            if (old == null) {
                exec(
                    "INSERT INTO recipes (title, description, servings, servings_label, prep_time, cook_time, " +
                        "total_time, ingredients, steps, notes, source_url, image_file, kcal, protein, carbs, fat, " +
                        "id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    *values, newId, input.createdAt ?: now, now,
                )
            } else {
                exec(
                    "UPDATE recipes SET title = ?, description = ?, servings = ?, servings_label = ?, prep_time = ?, " +
                        "cook_time = ?, total_time = ?, ingredients = ?, steps = ?, notes = ?, source_url = ?, " +
                        "image_file = ?, kcal = ?, protein = ?, carbs = ?, fat = ?, updated_at = ? WHERE id = ?",
                    *values, maxOf(now, old.updatedAt + 1), newId,
                )
                if (old.imageFile != null && old.imageFile != imageFile) oldImage = old.imageFile
            }
            val categoryIds = input.categoryIds.toSet() + matchCategoryIds(input.categoryNames)
            exec("DELETE FROM recipe_categories WHERE recipe_id = ?", newId)
            categoryIds.forEach {
                exec("INSERT OR IGNORE INTO recipe_categories (recipe_id, category_id) VALUES (?, ?)", newId, it)
            }
            input.favorite?.let { setFavoriteTx(userId, newId, it) }
            newId
        }
        images.delete(oldImage)
        events.emit(Events.RECIPES)
        return recipeId
    }

    /**
     * Legt aus eigenen Tagebucheinträgen ein Rezept an: jede Zutat ist schon dem getrackten
     * Lebensmittel zugeordnet, die Nährwerte stimmen also sofort. Gibt die ID zurück.
     */
    fun createFromLog(userId: Long, input: RecipeFromLogInput): String {
        if (input.title.isBlank()) throw BadRequest("Bitte einen Namen für das Rezept angeben")
        if (input.servings !in 1..100) throw BadRequest("Bitte zwischen 1 und 100 Portionen angeben")
        val lines = db.tx {
            val entries = tracking.ownEntries(userId, input.entryIds)
            if (entries.size != input.entryIds.toSet().size) throw NotFound("Eintrag nicht gefunden")
            val items = entries.map { e ->
                val foodId = e.foodId?.takeIf { e.amountUnit == "g" && e.amount > 0 }
                    ?: throw BadRequest("„${e.name}“ ist kein Lebensmittel mit Grammangabe und kann nicht ins Rezept")
                val food = tracking.food(userId, foodId) ?: throw BadRequest("Das Lebensmittel „${e.name}“ gibt es nicht mehr")
                RecipeFromFoods.Item(foodId, food.displayName, e.amount)
            }
            RecipeFromFoods.build(items)
        }
        if (lines.isEmpty()) throw BadRequest("Bitte mindestens ein Lebensmittel auswählen")
        return db.tx {
            val id = save(
                userId, null,
                RecipeInput(
                    title = input.title,
                    servings = input.servings,
                    ingredients = lines.map { it.text },
                    categoryIds = input.categoryIds,
                ),
            )
            lines.forEach { tracking.putIngredientLink(id, it.key, it.foodId, it.gramsPerUnit) }
            id
        }
    }

    /** Backup-Import: Rezept 1:1 übernehmen (Zeitstempel bleiben erhalten). */
    fun put(recipe: Recipe, categoryIds: Set<Long>) {
        db.tx {
            val n = recipe.nutrition
            exec(
                "INSERT OR REPLACE INTO recipes (id, title, description, servings, servings_label, prep_time, cook_time, " +
                    "total_time, ingredients, steps, notes, source_url, image_file, created_at, updated_at, " +
                    "kcal, protein, carbs, fat, prefer_stated) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                recipe.id, recipe.title, recipe.description, recipe.servings, recipe.servingsLabel, recipe.prepTime,
                recipe.cookTime, recipe.totalTime, encodeList(recipe.ingredients), encodeList(recipe.steps),
                recipe.notes, recipe.sourceUrl, recipe.imageFile, recipe.createdAt, recipe.updatedAt,
                n?.kcal, n?.protein, n?.carbs, n?.fat, recipe.preferStatedNutrition,
            )
            exec("DELETE FROM recipe_categories WHERE recipe_id = ?", recipe.id)
            categoryIds.forEach {
                exec("INSERT OR IGNORE INTO recipe_categories (recipe_id, category_id) VALUES (?, ?)", recipe.id, it)
            }
        }
        events.emit(Events.RECIPES)
    }

    fun delete(id: String) {
        val image = db.tx {
            val image = queryOne("SELECT image_file FROM recipes WHERE id = ?", id) { it.getString(1) }
            exec("DELETE FROM recipes WHERE id = ?", id)
            image
        }
        images.delete(image)
        events.emit(Events.RECIPES, Events.PLAN, Events.SHOPPING)
    }

    fun setFavorite(userId: Long, id: String, favorite: Boolean) {
        db.tx { setFavoriteTx(userId, id, favorite) }
        events.emit(Events.RECIPES, userId = userId)
    }

    private fun Tx.setFavoriteTx(userId: Long, id: String, favorite: Boolean) {
        if (favorite) exec("INSERT OR IGNORE INTO recipe_favorites (user_id, recipe_id) VALUES (?, ?)", userId, id)
        else exec("DELETE FROM recipe_favorites WHERE user_id = ? AND recipe_id = ?", userId, id)
    }

    fun favoriteIds(userId: Long): Set<String> = db.tx { favorites(userId) }

    private fun Tx.favorites(userId: Long) =
        query("SELECT recipe_id FROM recipe_favorites WHERE user_id = ?", userId) { it.getString(1) }.toSet()

    fun setPreferStated(id: String, prefer: Boolean) {
        db.tx { exec("UPDATE recipes SET prefer_stated = ? WHERE id = ?", prefer, id) }
        events.emit(Events.RECIPES)
    }

    fun usedImages(): Set<String> =
        db.tx { query("SELECT image_file FROM recipes WHERE image_file IS NOT NULL") { it.getString(1) }.toSet() }

    private fun Tx.categoryMap(): Map<String, List<Long>> =
        query("SELECT recipe_id, category_id FROM recipe_categories") { it.getString(1) to it.getLong(2) }
            .groupBy({ it.first }, { it.second })

    // ---- Kategorien ----

    fun categories(): List<Category> = db.tx { categoriesTx() }

    private fun Tx.categoriesTx() =
        query("SELECT * FROM categories ORDER BY position, name COLLATE NOCASE") {
            Category(it.getLong("id"), it.getString("name"), it.getInt("position"))
        }

    fun addCategory(name: String): Long {
        val clean = name.trim()
        if (clean.isEmpty()) throw BadRequest("Bitte einen Namen angeben")
        val id = db.tx {
            categoriesTx().firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return@tx it.id }
            val position = queryOne("SELECT COALESCE(MAX(position), -1) + 1 FROM categories") { it.getInt(1) }!!
            insert("INSERT INTO categories (name, position) VALUES (?, ?)", clean, position)
        }
        events.emit(Events.CATEGORIES)
        return id
    }

    fun renameCategory(id: Long, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) throw BadRequest("Bitte einen Namen angeben")
        db.tx { exec("UPDATE categories SET name = ? WHERE id = ?", clean, id) }
        events.emit(Events.CATEGORIES)
    }

    fun deleteCategory(id: Long) {
        db.tx { exec("DELETE FROM categories WHERE id = ?", id) }
        events.emit(Events.CATEGORIES, Events.RECIPES)
    }

    fun moveCategory(id: Long, delta: Int) {
        db.tx {
            val list = categoriesTx().toMutableList()
            val index = list.indexOfFirst { it.id == id }
            val target = index + delta
            if (index < 0 || target !in list.indices) return@tx
            list.add(target, list.removeAt(index))
            list.forEachIndexed { i, c -> exec("UPDATE categories SET position = ? WHERE id = ?", i, c.id) }
        }
        events.emit(Events.CATEGORIES)
    }

    /** Ordnet Kategorienamen (Import/KI) bestehenden Kategorien zu. */
    fun matchCategoryIds(names: List<String>): Set<Long> {
        if (names.isEmpty()) return emptySet()
        val all = categories()
        return names.mapNotNull { n -> all.firstOrNull { it.name.equals(n.trim(), ignoreCase = true) }?.id }.toSet()
    }

    /** Kategorie-Vorschlag für einen frisch importierten Entwurf. */
    fun guessCategoryIds(title: String, sourceCategories: List<String>): List<Long> {
        val existing = categories()
        val names = CategoryGuesser.guess(title, sourceCategories, existing.map { it.name })
        return existing.filter { c -> names.any { it.equals(c.name, ignoreCase = true) } }.map { it.id }
    }

    // ---- Wochenplan ----

    fun plan(): List<PlanEntry> = db.tx { planTx() }

    private fun Tx.planTx() = query("SELECT * FROM plan_entries ORDER BY position, id") {
        PlanEntry(it.getLong("id"), it.getString("recipe_id"), it.getString("note"), it.getInt("position"))
    }

    fun addToPlan(recipeId: String?, note: String): Long {
        if (recipeId == null && note.isBlank()) throw BadRequest("Rezept oder Text angeben")
        val id = db.tx {
            if (recipeId != null && queryOne("SELECT 1 FROM recipes WHERE id = ?", recipeId) { true } == null) {
                throw NotFound("Rezept nicht gefunden")
            }
            val position = queryOne("SELECT COALESCE(MAX(position), -1) + 1 FROM plan_entries") { it.getInt(1) }!!
            insert("INSERT INTO plan_entries (recipe_id, note, position) VALUES (?, ?, ?)", recipeId, note.trim(), position)
        }
        events.emit(Events.PLAN, Events.SHOPPING)
        return id
    }

    fun removeFromPlan(entryId: Long) {
        db.tx { exec("DELETE FROM plan_entries WHERE id = ?", entryId) }
        events.emit(Events.PLAN, Events.SHOPPING)
    }

    fun removeRecipeFromPlan(recipeId: String) {
        db.tx { exec("DELETE FROM plan_entries WHERE recipe_id = ?", recipeId) }
        events.emit(Events.PLAN, Events.SHOPPING)
    }

    fun clearPlan() {
        db.tx {
            exec("DELETE FROM plan_entries")
            exec("DELETE FROM shopping_servings")
            exec("DELETE FROM shopping_checked")
        }
        events.emit(Events.PLAN, Events.SHOPPING)
    }

    fun movePlanEntry(entryId: Long, delta: Int) {
        db.tx {
            val list = planTx().toMutableList()
            val index = list.indexOfFirst { it.id == entryId }
            val target = index + delta
            if (index < 0 || target !in list.indices) return@tx
            list.add(target, list.removeAt(index))
            list.forEachIndexed { i, e -> exec("UPDATE plan_entries SET position = ? WHERE id = ?", i, e.id) }
        }
        events.emit(Events.PLAN)
    }

    // ---- Einkaufsliste (aus dem Wochenplan) ----

    fun shopping(): ShoppingState = db.tx {
        val recipes = query(
            "SELECT r.*, s.servings AS wanted FROM plan_entries p JOIN recipes r ON r.id = p.recipe_id " +
                "LEFT JOIN shopping_servings s ON s.recipe_id = r.id ORDER BY p.position, p.id",
        ) { toRecipe(it) to (it.getInt("wanted").takeIf { _ -> !it.wasNull() }) }
            .distinctBy { it.first.id }
        val checked = query("SELECT item_key FROM shopping_checked") { it.getString(1) }.toSet()
        val items = ShoppingList.build(
            recipes.map { (r, wanted) ->
                ShoppingList.Source(r.title, r.ingredients, (wanted ?: r.servings).toDouble() / r.servings.coerceAtLeast(1))
            },
        )
        ShoppingState(
            recipes = recipes.map { (r, wanted) ->
                ShoppingRecipe(r.id, r.title, wanted ?: r.servings, r.servings, r.servingsLabel)
            },
            items = items.map { ShoppingItem(it.key, it.text, it.recipes, it.key in checked) },
        )
    }

    fun setShoppingServings(recipeId: String, servings: Int) {
        db.tx {
            exec(
                "INSERT OR REPLACE INTO shopping_servings (recipe_id, servings) VALUES (?, ?)",
                recipeId, servings.coerceIn(1, 999),
            )
        }
        events.emit(Events.SHOPPING)
    }

    fun setChecked(key: String, checked: Boolean) {
        db.tx {
            if (checked) exec("INSERT OR IGNORE INTO shopping_checked (item_key) VALUES (?)", key)
            else exec("DELETE FROM shopping_checked WHERE item_key = ?", key)
        }
        events.emit(Events.SHOPPING)
    }

    fun clearChecked() {
        db.tx { exec("DELETE FROM shopping_checked") }
        events.emit(Events.SHOPPING)
    }

    companion object {
        private val listSerializer = ListSerializer(String.serializer())

        fun encodeList(list: List<String>): String = Json.encodeToString(listSerializer, list)
        fun decodeList(json: String?): List<String> =
            if (json.isNullOrBlank()) emptyList() else Json.decodeFromString(listSerializer, json)

        fun toRecipe(rs: ResultSet): Recipe {
            val kcal = rs.getDoubleOrNull("kcal")
            return Recipe(
                id = rs.getString("id"),
                title = rs.getString("title"),
                description = rs.getString("description"),
                servings = rs.getInt("servings"),
                servingsLabel = rs.getString("servings_label"),
                prepTime = rs.getString("prep_time"),
                cookTime = rs.getString("cook_time"),
                totalTime = rs.getString("total_time"),
                ingredients = decodeList(rs.getString("ingredients")),
                steps = decodeList(rs.getString("steps")),
                notes = rs.getString("notes"),
                sourceUrl = rs.getString("source_url"),
                imageFile = rs.getString("image_file"),
                createdAt = rs.getLong("created_at"),
                updatedAt = rs.getLong("updated_at"),
                nutrition = kcal?.let {
                    Nutrition(
                        it, rs.getDoubleOrNull("protein") ?: 0.0,
                        rs.getDoubleOrNull("carbs") ?: 0.0, rs.getDoubleOrNull("fat") ?: 0.0,
                    )
                },
                preferStatedNutrition = rs.getBool("prefer_stated"),
            )
        }
    }
}
