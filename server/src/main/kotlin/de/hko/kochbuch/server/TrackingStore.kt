package de.hko.kochbuch.server

import de.hko.kochbuch.api.DayTotal
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.IngredientInfo
import de.hko.kochbuch.api.IngredientLink
import de.hko.kochbuch.api.LogEntry
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.api.Portion
import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.api.RecipeNutrition
import de.hko.kochbuch.domain.FoodSearch
import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.RecipeNutritionCalc
import de.hko.kochbuch.server.importer.Bls
import java.io.IOException
import java.sql.ResultSet

/**
 * Lebensmittel (gemeinsam), Ernährungstagebuch und Ziele (pro Person)
 * sowie die Nährwerte von Rezepten.
 */
class TrackingStore(
    private val db: Db,
    private val events: Events,
    private val bls: Bls? = null,
) {
    // ---- Lebensmittel ----

    private fun foodSelect(where: String, order: String = "f.name COLLATE NOCASE", limit: String = "") =
        "SELECT f.*, COALESCE(u.favorite, 0) AS fav, COALESCE(u.last_used, 0) AS used FROM foods f " +
            "LEFT JOIN food_usage u ON u.food_id = f.id AND u.user_id = ? WHERE $where ORDER BY $order $limit"

    fun customFoods(userId: Long) = db.tx { query(foodSelect("f.source = 'custom'"), userId) { toFood(it) } }

    fun allFoods(userId: Long) = db.tx { query(foodSelect("1 = 1"), userId) { toFood(it) } }

    fun recentFoods(userId: Long) =
        db.tx { query(foodSelect("u.last_used > 0", "u.last_used DESC", "LIMIT 30"), userId) { toFood(it) } }

    fun favoriteFoods(userId: Long) = db.tx { query(foodSelect("u.favorite = 1"), userId) { toFood(it) } }

    fun ownAndFavoriteFoods(userId: Long) = db.tx {
        query(foodSelect("f.source = 'custom' OR u.favorite = 1", "fav DESC, f.name COLLATE NOCASE"), userId) { toFood(it) }
    }

    /**
     * Gespeicherte Lebensmittel und Grundnahrungsmittel aus dem BLS, die zu [query] passen.
     * Favoriten zuerst, dann nach Passung (genauer Name vor „beginnt mit“ vor „enthält“), bei gleicher
     * Passung zuletzt Genutztes zuerst. Noch nicht gespeicherte BLS-Lebensmittel haben id = 0.
     */
    fun searchFoods(userId: Long, query: String): List<Food> {
        val q = FoodSearch.Query(query)
        if (q.isEmpty) return emptyList()
        val order = compareByDescending<Pair<Food, FoodSearch.Rank>> { it.first.favorite }
            .thenBy { it.second.score }
            .thenByDescending { it.first.lastUsed > 0 }
            .thenBy { it.second }
            .thenByDescending { it.first.lastUsed }
            .thenByDescending { it.first.isCustom }
        // Gespeicherte und BLS getrennt begrenzen, damit eigene Lebensmittel nicht verdrängt werden
        val saved = allFoods(userId)
            .mapNotNull { f ->
                FoodSearch.rank(q, f.name, f.brand, if (f.source == Food.SOURCE_BLS) Bls.penalty(f) else 0)?.let { f to it }
            }
            .sortedWith(order)
            .take(MAX_SAVED_HITS)
        val savedCodes = saved.mapNotNullTo(HashSet()) { (f, _) -> f.code.takeIf { f.source == Food.SOURCE_BLS } }
        val basic = bls?.search(query, MAX_BLS_HITS + savedCodes.size)?.filter { (f, _) -> f.code !in savedCodes }.orEmpty()
            .take(MAX_BLS_HITS)
        return (saved + basic).sortedWith(order).map { it.first }
    }

    fun food(userId: Long, id: Long): Food? = db.tx { queryOne(foodSelect("f.id = ?"), userId, id) { toFood(it) } }

    fun foodByBarcode(userId: Long, code: String): Food? = db.tx {
        queryOne(foodSelect("f.barcode = ?", "(f.source = 'custom') DESC", "LIMIT 1"), userId, code) { toFood(it) }
    }

    /**
     * Speichert ein Lebensmittel und gibt seine ID zurück.
     * Produkte von Open Food Facts werden nur einmal pro Barcode abgelegt.
     */
    fun saveFood(userId: Long, food: Food): Long {
        if (food.name.isBlank()) throw BadRequest("Bitte einen Namen angeben")
        val id = db.tx { saveFoodTx(userId, food) }
        events.emit(Events.FOODS)
        return id
    }

    private fun Tx.saveFoodTx(userId: Long, food: Food): Long {
        val values = arrayOf<Any?>(
            food.name.trim(), food.brand.trim(), food.barcode?.trim()?.ifEmpty { null }, food.source,
            food.kcal100, food.protein100, food.carbs100, food.fat100, food.servingGrams,
            food.code?.trim()?.ifEmpty { null },
        )
        val x = food.extra100
        val extras = arrayOf<Any?>(
            x?.saturatedFat, x?.monounsaturatedFat, x?.polyunsaturatedFat, x?.sugar, x?.fiber, x?.salt,
            food.nutriScore?.lowercase()?.takeIf { it in NUTRI_SCORES }, food.nova?.takeIf { it in 1..4 },
        )
        var id = food.id
        if (id == 0L && food.source == Food.SOURCE_OFF && food.barcode != null) {
            id = queryOne("SELECT id FROM foods WHERE barcode = ? AND source = 'off'", food.barcode) { it.getLong(1) } ?: 0L
        }
        if (id == 0L && food.source == Food.SOURCE_BLS && food.code != null) {
            id = queryOne("SELECT id FROM foods WHERE code = ? AND source = 'bls'", food.code) { it.getLong(1) } ?: 0L
        }
        if (id != 0L) {
            // Eigene Lebensmittel: Zusatzwerte wie eingegeben (auch leeren); Open Food Facts: Bekanntes behalten
            val set = if (food.source == Food.SOURCE_CUSTOM) {
                listOf("sat_fat100", "mono_fat100", "poly_fat100", "sugar100", "fiber100", "salt100", "nutriscore", "nova")
                    .joinToString(", ") { "$it = ?" }
            } else {
                listOf("sat_fat100", "mono_fat100", "poly_fat100", "sugar100", "fiber100", "salt100", "nutriscore", "nova")
                    .joinToString(", ") { "$it = COALESCE(?, $it)" }
            }
            val updated = exec(
                "UPDATE foods SET name = ?, brand = ?, barcode = ?, source = ?, kcal100 = ?, protein100 = ?, " +
                    "carbs100 = ?, fat100 = ?, serving_grams = ?, code = COALESCE(?, code), $set WHERE id = ?",
                *values, *extras, id,
            )
            if (updated == 0) throw NotFound("Lebensmittel nicht gefunden")
        } else {
            id = insert(
                "INSERT INTO foods (name, brand, barcode, source, kcal100, protein100, carbs100, fat100, " +
                    "serving_grams, code, sat_fat100, mono_fat100, poly_fat100, sugar100, fiber100, salt100, nutriscore, nova, " +
                    "created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                *values, *extras, if (food.createdAt > 0) food.createdAt else System.currentTimeMillis(),
            )
        }
        if (food.favorite) setFoodFavoriteTx(userId, id, true)
        return id
    }

    /**
     * Ausführliche Angaben (Zutaten, Allergene, …). Produkte von Open Food Facts werden beim ersten Mal
     * und danach höchstens alle [DETAILS_MAX_AGE] ms über [fetch] (per Barcode) neu geholt.
     * Dabei werden auch Zusatznährwerte, Nutri-Score und NOVA nachgetragen – im Lebensmittel und in
     * bisherigen Tagebucheinträgen, denen sie noch fehlen.
     */
    fun foodDetails(userId: Long, id: Long, fetch: (String) -> FoodDetails?): FoodDetails {
        val food = food(userId, id) ?: throw NotFound("Lebensmittel nicht gefunden")
        val barcode = food.barcode
        val (cachedJson, cachedAt) = db.tx {
            queryOne("SELECT details_json, details_at FROM foods WHERE id = ?", id) { it.getString(1) to it.getLong(2) }
        } ?: (null to 0L)
        val cached = cachedJson?.let { runCatching { apiJson.decodeFromString(FoodDetails.serializer(), it) }.getOrNull() }
        // Eigene Lebensmittel: nur, was beim Anlegen (z. B. per KI) gespeichert wurde
        if (food.source != Food.SOURCE_OFF || barcode.isNullOrBlank()) {
            return cached?.copy(food = food, fetchedAt = 0, message = null) ?: FoodDetails(food)
        }
        if (cached != null && System.currentTimeMillis() - cachedAt < DETAILS_MAX_AGE) return cached.copy(food = food)

        val fetched = try {
            fetch(barcode)
        } catch (e: IOException) {
            return (cached ?: FoodDetails(food)).copy(
                food = food,
                message = "Open Food Facts ist gerade nicht erreichbar – ${if (cached != null) "das sind die zuletzt geladenen Angaben" else "bitte später nochmal öffnen"}.",
            )
        } ?: return (cached ?: FoodDetails(food)).copy(food = food, message = "Dieses Produkt gibt es bei Open Food Facts nicht mehr.")

        val now = System.currentTimeMillis()
        val f = fetched.food
        val backfilled = db.tx {
            val x = f.extra100
            exec(
                "UPDATE foods SET sat_fat100 = COALESCE(?, sat_fat100), mono_fat100 = COALESCE(?, mono_fat100), " +
                    "poly_fat100 = COALESCE(?, poly_fat100), sugar100 = COALESCE(?, sugar100), fiber100 = COALESCE(?, fiber100), " +
                    "salt100 = COALESCE(?, salt100), nutriscore = COALESCE(?, nutriscore), nova = COALESCE(?, nova), " +
                    "details_json = ?, details_at = ? WHERE id = ?",
                x?.saturatedFat, x?.monounsaturatedFat, x?.polyunsaturatedFat, x?.sugar, x?.fiber, x?.salt,
                f.nutriScore, f.nova,
                apiJson.encodeToString(FoodDetails.serializer(), fetched.copy(food = Food(name = "", kcal100 = 0.0))),
                now, id,
            )
            val updated = queryOne(foodSelect("f.id = ?"), userId, id) { toFood(it) }!!
            backfillLog(updated)
        }
        events.emit(Events.FOODS)
        if (backfilled > 0) events.emit(Events.LOG)
        return fetched.copy(food = food(userId, id)!!, fetchedAt = now)
    }

    /**
     * Eigenes Lebensmittel samt Zutaten, Allergenen usw. speichern (z. B. von der KI aus Fotos ausgelesen).
     * Gibt die ID zurück.
     */
    fun saveFoodWithDetails(userId: Long, details: FoodDetails): Long {
        val food = details.food
        if (food.name.isBlank()) throw BadRequest("Bitte einen Namen angeben")
        val id = db.tx {
            val id = saveFoodTx(userId, food)
            if (food.source == Food.SOURCE_CUSTOM) {
                val json = if (details.hasContent || details.novaEstimated) {
                    apiJson.encodeToString(
                        FoodDetails.serializer(),
                        details.copy(food = Food(name = "", kcal100 = 0.0), message = null, url = null, imageUrl = null),
                    )
                } else {
                    null
                }
                exec("UPDATE foods SET details_json = ?, details_at = ? WHERE id = ?", json, System.currentTimeMillis(), id)
            }
            id
        }
        events.emit(Events.FOODS)
        return id
    }

    /** Einträgen dieses Lebensmittels, denen Zusatzangaben noch ganz fehlen, diese nachtragen. */
    private fun Tx.backfillLog(food: Food): Int {
        val x = NutritionExtra.orNull(food.extra100)
        if (x == null && food.nutriScore == null && food.nova == null) return 0
        val rows = query(
            "SELECT id, amount FROM log_entries WHERE food_id = ? AND amount_unit = 'g' AND sat_fat IS NULL AND " +
                "mono_fat IS NULL AND poly_fat IS NULL AND sugar IS NULL AND fiber IS NULL AND salt IS NULL AND " +
                "nutriscore IS NULL AND nova IS NULL",
            food.id,
        ) { it.getLong(1) to it.getDouble(2) }
        rows.forEach { (entryId, grams) ->
            val e = x?.times(grams / 100.0)
            exec(
                "UPDATE log_entries SET sat_fat = ?, mono_fat = ?, poly_fat = ?, sugar = ?, fiber = ?, salt = ?, " +
                    "nutriscore = ?, nova = ? WHERE id = ?",
                e?.saturatedFat, e?.monounsaturatedFat, e?.polyunsaturatedFat, e?.sugar, e?.fiber, e?.salt,
                food.nutriScore, food.nova, entryId,
            )
        }
        return rows.size
    }

    fun deleteFood(id: Long) {
        db.tx { exec("DELETE FROM foods WHERE id = ?", id) }
        events.emit(Events.FOODS, Events.RECIPES)
    }

    /** Favorit setzen; noch nicht gespeicherte Treffer werden dabei gespeichert. */
    fun setFoodFavorite(userId: Long, food: Food, favorite: Boolean): Food {
        val result = db.tx {
            val id = if (food.id == 0L) saveFoodTx(userId, food.copy(favorite = false)) else food.id
            setFoodFavoriteTx(userId, id, favorite)
            queryOne(foodSelect("f.id = ?"), userId, id) { toFood(it) }!!
        }
        events.emit(Events.FOODS, userId = userId)
        return result
    }

    private fun Tx.setFoodFavoriteTx(userId: Long, foodId: Long, favorite: Boolean) {
        exec("INSERT OR IGNORE INTO food_usage (user_id, food_id) VALUES (?, ?)", userId, foodId)
        exec("UPDATE food_usage SET favorite = ? WHERE user_id = ? AND food_id = ?", favorite, userId, foodId)
    }

    private fun Tx.touch(userId: Long, foodId: Long, time: Long = System.currentTimeMillis()) {
        exec("INSERT OR IGNORE INTO food_usage (user_id, food_id) VALUES (?, ?)", userId, foodId)
        exec("UPDATE food_usage SET last_used = MAX(last_used, ?) WHERE user_id = ? AND food_id = ?", time, userId, foodId)
    }

    // ---- Tagebuch (pro Person) ----

    fun day(userId: Long, day: Long): List<LogEntry> = db.tx {
        query("SELECT * FROM log_entries WHERE user_id = ? AND day = ? ORDER BY time, id", userId, day) { toLog(it) }
    }

    fun allLogEntries(userId: Long): List<LogEntry> = db.tx {
        query("SELECT * FROM log_entries WHERE user_id = ? ORDER BY day, time, id", userId) { toLog(it) }
    }

    fun totals(userId: Long, from: Long, to: Long): List<DayTotal> = db.tx {
        query(
            "SELECT day, SUM(kcal) AS kcal, SUM(protein) AS protein, SUM(carbs) AS carbs, SUM(fat) AS fat " +
                "FROM log_entries WHERE user_id = ? AND day BETWEEN ? AND ? GROUP BY day ORDER BY day",
            userId, from, to,
        ) { DayTotal(it.getLong("day"), it.getDouble("kcal"), it.getDouble("protein"), it.getDouble("carbs"), it.getDouble("fat")) }
    }

    /**
     * [grams] für [userId] eintragen und die Mengen in [others] für andere Personen – dort mit dem
     * Hinweis „von [byName]“. Die anderen können ihre Einträge danach wie eigene ändern oder löschen.
     */
    fun logFood(userId: Long, day: Long, food: Food, grams: Double, others: List<Portion> = emptyList(), byName: String? = null) {
        val targets = targets(userId, grams, others)
        if (targets.isEmpty()) throw BadRequest("Bitte eine Menge angeben")
        db.tx {
            checkUsers(targets.keys)
            val id = if (food.id == 0L) saveFoodTx(userId, food) else food.id
            targets.forEach { (target, g) ->
                // Gespeicherte Angaben bevorzugen (enthalten ggf. nachgetragene Zusatzwerte)
                val f = queryOne(foodSelect("f.id = ?"), target, id) { toFood(it) } ?: food
                val n = Nutrition.per100(f.per100, g)
                insertLog(target, LogEntry(day = day, name = f.displayName, amount = g, amountUnit = "g",
                    kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat, foodId = id,
                    extra = f.extra100?.times(g / 100.0), nutriScore = f.nutriScore, nova = f.nova,
                    addedBy = byName.takeIf { target != userId }))
                touch(target, id)
            }
        }
        targets.keys.forEach { events.emit(Events.LOG, Events.FOODS, userId = it) }
    }

    /**
     * Anteil [percent] des ganzen gekochten Rezepts ([servings] Portionen) für [userId] eintragen,
     * die Anteile in [others] für andere Personen.
     */
    fun logRecipe(
        userId: Long, day: Long, recipe: Recipe, percent: Double, servings: Int? = null,
        others: List<Portion> = emptyList(), byName: String? = null,
    ) {
        val perServing = effectiveNutrition(recipe) ?: throw BadRequest("Für dieses Rezept sind keine Nährwerte bekannt")
        val targets = targets(userId, percent, others)
        if (targets.isEmpty()) throw BadRequest("Bitte einen Anteil angeben")
        val whole = perServing * (servings ?: recipe.servings).coerceAtLeast(1).toDouble()
        db.tx {
            checkUsers(targets.keys)
            targets.forEach { (target, p) ->
                val n = whole * (p / 100.0)
                insertLog(target, LogEntry(day = day, name = recipe.title, amount = p, amountUnit = "%",
                    kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat, recipeId = recipe.id,
                    addedBy = byName.takeIf { target != userId }))
            }
        }
        targets.keys.forEach { events.emit(Events.LOG, userId = it) }
    }

    /** Menge je Person: eigene zuerst; mehrfach genannte Personen werden zusammengezählt, Mengen ≤ 0 entfallen. */
    private fun targets(userId: Long, own: Double, others: List<Portion>): Map<Long, Double> {
        val result = LinkedHashMap<Long, Double>()
        (listOf(Portion(userId, own)) + others).forEach { p ->
            if (p.amount > 0 && p.amount.isFinite()) result[p.userId] = (result[p.userId] ?: 0.0) + p.amount
        }
        return result
    }

    private fun Tx.checkUsers(ids: Collection<Long>) {
        ids.forEach { id ->
            if ((queryOne("SELECT COUNT(*) FROM users WHERE id = ?", id) { it.getInt(1) } ?: 0) == 0) {
                throw BadRequest("Diese Person gibt es nicht (mehr)")
            }
        }
    }

    fun logQuick(userId: Long, day: Long, name: String, n: Nutrition) {
        db.tx {
            insertLog(userId, LogEntry(day = day, name = name.trim().ifBlank { "Schnelleintrag" },
                kcal = n.kcal, protein = n.protein, carbs = n.carbs, fat = n.fat))
        }
        events.emit(Events.LOG, userId = userId)
    }

    /** Menge ändern: Nährwerte werden anteilig umgerechnet. */
    fun changeAmount(userId: Long, id: Long, amount: Double) {
        db.tx {
            val e = ownEntry(userId, id)
            if (e.amount <= 0.0 || amount <= 0.0) return@tx
            val factor = amount / e.amount
            val n = e.nutrition * factor
            val x = e.extra?.times(factor)
            exec(
                "UPDATE log_entries SET amount = ?, kcal = ?, protein = ?, carbs = ?, fat = ?, sat_fat = ?, " +
                    "mono_fat = ?, poly_fat = ?, sugar = ?, fiber = ?, salt = ? WHERE id = ?",
                amount, n.kcal, n.protein, n.carbs, n.fat, x?.saturatedFat, x?.monounsaturatedFat,
                x?.polyunsaturatedFat, x?.sugar, x?.fiber, x?.salt, id,
            )
        }
        events.emit(Events.LOG, userId = userId)
    }

    fun moveEntry(userId: Long, id: Long, day: Long) {
        db.tx {
            ownEntry(userId, id)
            exec("UPDATE log_entries SET day = ? WHERE id = ?", day, id)
        }
        events.emit(Events.LOG, userId = userId)
    }

    fun deleteEntry(userId: Long, id: Long) {
        db.tx { exec("DELETE FROM log_entries WHERE id = ? AND user_id = ?", id, userId) }
        events.emit(Events.LOG, userId = userId)
    }

    /** Gelöschten Eintrag wiederherstellen (Rückgängig). */
    fun restoreEntry(userId: Long, entry: LogEntry) {
        db.tx { insertLog(userId, entry.copy(id = 0)) }
        events.emit(Events.LOG, userId = userId)
    }

    /** Backup-Import: doppelte Einträge überspringen. */
    fun importEntry(userId: Long, entry: LogEntry): Boolean = db.tx {
        val exists = queryOne(
            "SELECT COUNT(*) FROM log_entries WHERE user_id = ? AND day = ? AND time = ? AND name = ?",
            userId, entry.day, entry.time, entry.name,
        ) { it.getInt(1) }!! > 0
        if (exists) return@tx false
        insertLog(userId, entry)
        entry.foodId?.let { touch(userId, it, entry.time) }
        true
    }

    /** Eigene Einträge mit diesen IDs, in der Reihenfolge, in der sie eingetragen wurden. */
    fun ownEntries(userId: Long, ids: Collection<Long>): List<LogEntry> = db.tx {
        ids.toSet().mapNotNull { id ->
            queryOne("SELECT * FROM log_entries WHERE id = ? AND user_id = ?", id, userId) { toLog(it) }
        }.sortedWith(compareBy({ it.day }, { it.time }, { it.id }))
    }

    private fun Tx.ownEntry(userId: Long, id: Long): LogEntry =
        queryOne("SELECT * FROM log_entries WHERE id = ? AND user_id = ?", id, userId) { toLog(it) }
            ?: throw NotFound("Eintrag nicht gefunden")

    private fun Tx.insertLog(userId: Long, e: LogEntry) {
        val x = NutritionExtra.orNull(e.extra)
        insert(
            "INSERT INTO log_entries (user_id, day, time, name, amount, amount_unit, kcal, protein, carbs, fat, " +
                "food_id, recipe_id, sat_fat, mono_fat, poly_fat, sugar, fiber, salt, nutriscore, nova, added_by) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, " +
                "(SELECT id FROM foods WHERE id = ?), (SELECT id FROM recipes WHERE id = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            userId, e.day, if (e.time > 0) e.time else System.currentTimeMillis(), e.name, e.amount, e.amountUnit,
            e.kcal, e.protein, e.carbs, e.fat, e.foodId, e.recipeId,
            x?.saturatedFat, x?.monounsaturatedFat, x?.polyunsaturatedFat, x?.sugar, x?.fiber, x?.salt,
            e.nutriScore?.lowercase()?.takeIf { it in NUTRI_SCORES }, e.nova?.takeIf { it in 1..4 },
            e.addedBy?.trim()?.ifEmpty { null },
        )
    }

    // ---- Ziele und Einstellungen (pro Person) ----

    fun goal(userId: Long): NutritionGoal {
        val s = settings(userId)
        val d = NutritionGoal()
        return NutritionGoal(
            kcal = s["goal_kcal"]?.toIntOrNull() ?: d.kcal,
            proteinPct = s["goal_protein_pct"]?.toIntOrNull() ?: d.proteinPct,
            carbsPct = s["goal_carbs_pct"]?.toIntOrNull() ?: d.carbsPct,
            fatPct = s["goal_fat_pct"]?.toIntOrNull() ?: d.fatPct,
        )
    }

    fun setGoal(userId: Long, goal: NutritionGoal) {
        if (goal.kcal !in 500..10000) throw BadRequest("Tagesziel bitte zwischen 500 und 10000 kcal")
        if (goal.pctSum != 100) throw BadRequest("Die Makros müssen zusammen 100 % ergeben")
        putSettings(
            userId,
            mapOf(
                "goal_kcal" to goal.kcal.toString(),
                "goal_protein_pct" to goal.proteinPct.toString(),
                "goal_carbs_pct" to goal.carbsPct.toString(),
                "goal_fat_pct" to goal.fatPct.toString(),
            ),
        )
        events.emit(Events.LOG, userId = userId)
    }

    fun settings(userId: Long): Map<String, String> = db.tx {
        query("SELECT key, value FROM user_settings WHERE user_id = ?", userId) { it.getString(1) to it.getString(2) }.toMap()
    }

    fun putSettings(userId: Long, values: Map<String, String>) = db.tx {
        values.forEach { (k, v) ->
            exec("INSERT OR REPLACE INTO user_settings (user_id, key, value) VALUES (?, ?, ?)", userId, k, v)
        }
    }

    // ---- Nährwerte von Rezepten ----

    private class LinkRow(val ingredientKey: String, val food: Food, val gramsPerUnit: Double)

    private fun Tx.links(recipeId: String, userId: Long = 0): List<LinkRow> = query(
        "SELECT l.ingredient_key, l.grams_per_unit, f.*, COALESCE(u.favorite, 0) AS fav, COALESCE(u.last_used, 0) AS used " +
            "FROM ingredient_foods l JOIN foods f ON f.id = l.food_id " +
            "LEFT JOIN food_usage u ON u.food_id = f.id AND u.user_id = ? WHERE l.recipe_id = ?",
        userId, recipeId,
    ) { LinkRow(it.getString("ingredient_key"), toFood(it), it.getDouble("grams_per_unit")) }

    /** Nährwerte pro Portion, wie sie gelten: berechnet oder laut Rezept. */
    fun effectiveNutrition(recipe: Recipe): Nutrition? = db.tx {
        choose(recipe, calc(recipe, links(recipe.id).associate { it.ingredientKey to RecipeNutritionCalc.Link(it.food.per100, it.gramsPerUnit) }))
    }

    fun effectiveNutritionAll(recipes: List<Recipe>): Map<String, Nutrition?> = db.tx {
        val all = query(
            "SELECT l.recipe_id, l.ingredient_key, l.grams_per_unit, f.kcal100, f.protein100, f.carbs100, f.fat100 " +
                "FROM ingredient_foods l JOIN foods f ON f.id = l.food_id",
        ) {
            it.getString(1) to (it.getString(2) to RecipeNutritionCalc.Link(
                Nutrition(it.getDouble(4), it.getDouble(5), it.getDouble(6), it.getDouble(7)), it.getDouble(3),
            ))
        }.groupBy({ it.first }, { it.second })
        recipes.associate { r -> r.id to choose(r, calc(r, all[r.id].orEmpty().toMap())) }
    }

    fun recipeNutrition(userId: Long, recipe: Recipe): RecipeNutrition = db.tx {
        val links = links(recipe.id, userId).associateBy { it.ingredientKey }
        val parsed = IngredientParser.parseAll(recipe.ingredients)
        val result = calc(recipe, links.mapValues { RecipeNutritionCalc.Link(it.value.food.per100, it.value.gramsPerUnit) })
        RecipeNutrition(
            perServing = choose(recipe, result),
            computedPerServing = if (result.hasAny) result.perServing(recipe.servings) else null,
            stated = recipe.nutrition,
            preferStated = recipe.preferStatedNutrition,
            mapped = result.mapped,
            ingredientCount = result.ingredients,
            ingredients = parsed.mapIndexed { index, ing ->
                val key = GramEstimator.key(ing)
                val link = if (ing.isHeader) null else links[key]
                val grams = link?.let { GramEstimator.units(ing) * it.gramsPerUnit } ?: GramEstimator.grams(ing)
                IngredientInfo(
                    index = index, raw = ing.raw, key = key, isHeader = ing.isHeader,
                    amount = ing.amount, unit = ing.unit, name = ing.name,
                    link = link?.let { IngredientLink(it.food, it.gramsPerUnit) },
                    grams = grams,
                    nutrition = link?.let { Nutrition.per100(it.food.per100, grams ?: 0.0) },
                    units = GramEstimator.units(ing),
                    gramsPerUnit = GramEstimator.gramsPerUnit(ing),
                )
            },
        )
    }

    /** Ordnet die Zutat Nr. [index] einem Lebensmittel zu; [grams] gilt für die Menge im Rezept. */
    fun linkIngredient(userId: Long, recipe: Recipe, index: Int, food: Food, grams: Double) {
        val line = recipe.ingredients.filter { it.isNotBlank() }.getOrNull(index) ?: throw NotFound("Zutat nicht gefunden")
        if (grams <= 0) throw BadRequest("Bitte eine Menge in Gramm angeben")
        val ing = IngredientParser.parse(line)
        db.tx {
            val id = if (food.id == 0L) saveFoodTx(userId, food) else food.id
            exec(
                "INSERT OR REPLACE INTO ingredient_foods (recipe_id, ingredient_key, food_id, grams_per_unit) VALUES (?, ?, ?, ?)",
                recipe.id, GramEstimator.key(ing), id, grams / GramEstimator.units(ing),
            )
            touch(userId, id)
        }
        events.emit(Events.RECIPES, Events.FOODS)
    }

    fun unlinkIngredient(recipe: Recipe, index: Int) {
        val line = recipe.ingredients.filter { it.isNotBlank() }.getOrNull(index) ?: throw NotFound("Zutat nicht gefunden")
        db.tx {
            exec(
                "DELETE FROM ingredient_foods WHERE recipe_id = ? AND ingredient_key = ?",
                recipe.id, GramEstimator.key(IngredientParser.parse(line)),
            )
        }
        events.emit(Events.RECIPES)
    }

    /** Backup-Import: Zuordnung 1:1 übernehmen. */
    fun putIngredientLink(recipeId: String, key: String, foodId: Long, gramsPerUnit: Double) = db.tx {
        exec(
            "INSERT OR REPLACE INTO ingredient_foods (recipe_id, ingredient_key, food_id, grams_per_unit) VALUES (?, ?, ?, ?)",
            recipeId, key, foodId, gramsPerUnit,
        )
    }

    data class LinkExport(val recipeId: String, val ingredientKey: String, val foodId: Long, val gramsPerUnit: Double)

    fun allIngredientLinks(): List<LinkExport> = db.tx {
        query("SELECT * FROM ingredient_foods") {
            LinkExport(it.getString("recipe_id"), it.getString("ingredient_key"), it.getLong("food_id"), it.getDouble("grams_per_unit"))
        }
    }

    companion object {
        private fun calc(recipe: Recipe, links: Map<String, RecipeNutritionCalc.Link>) =
            RecipeNutritionCalc.compute(IngredientParser.parseAll(recipe.ingredients), links)

        /** Welche Werte gelten: berechnete, außer die Rezeptangabe ist gewünscht (oder nichts zugeordnet). */
        fun choose(recipe: Recipe, result: RecipeNutritionCalc.Result): Nutrition? {
            val computed = if (result.hasAny) result.perServing(recipe.servings) else null
            val stated = recipe.nutrition
            return when {
                computed == null -> stated
                stated == null -> computed
                recipe.preferStatedNutrition -> stated
                else -> computed
            }
        }

        fun toFood(rs: ResultSet) = Food(
            id = rs.getLong("id"),
            name = rs.getString("name"),
            brand = rs.getString("brand"),
            barcode = rs.getString("barcode"),
            source = rs.getString("source"),
            kcal100 = rs.getDouble("kcal100"),
            protein100 = rs.getDouble("protein100"),
            carbs100 = rs.getDouble("carbs100"),
            fat100 = rs.getDouble("fat100"),
            servingGrams = rs.getDoubleOrNull("serving_grams"),
            extra100 = extra(rs, "sat_fat100", "mono_fat100", "poly_fat100", "sugar100", "fiber100", "salt100"),
            nutriScore = rs.getString("nutriscore"),
            nova = rs.getLongOrNull("nova")?.toInt(),
            favorite = rs.getBool("fav"),
            lastUsed = rs.getLong("used"),
            createdAt = rs.getLong("created_at"),
            code = rs.getString("code"),
        )

        fun toLog(rs: ResultSet) = LogEntry(
            id = rs.getLong("id"),
            day = rs.getLong("day"),
            time = rs.getLong("time"),
            name = rs.getString("name"),
            amount = rs.getDouble("amount"),
            amountUnit = rs.getString("amount_unit"),
            kcal = rs.getDouble("kcal"),
            protein = rs.getDouble("protein"),
            carbs = rs.getDouble("carbs"),
            fat = rs.getDouble("fat"),
            foodId = rs.getLongOrNull("food_id"),
            recipeId = rs.getString("recipe_id"),
            extra = extra(rs, "sat_fat", "mono_fat", "poly_fat", "sugar", "fiber", "salt"),
            nutriScore = rs.getString("nutriscore"),
            nova = rs.getLongOrNull("nova")?.toInt(),
            addedBy = rs.getString("added_by"),
        )

        private fun extra(rs: ResultSet, vararg columns: String): NutritionExtra? = NutritionExtra.orNull(
            NutritionExtra(
                saturatedFat = rs.getDoubleOrNull(columns[0]),
                monounsaturatedFat = rs.getDoubleOrNull(columns[1]),
                polyunsaturatedFat = rs.getDoubleOrNull(columns[2]),
                sugar = rs.getDoubleOrNull(columns[3]),
                fiber = rs.getDoubleOrNull(columns[4]),
                salt = rs.getDoubleOrNull(columns[5]),
            ),
        )

        val NUTRI_SCORES = setOf("a", "b", "c", "d", "e")

        /** Höchstzahl Suchtreffer: gespeicherte und noch nicht gespeicherte aus dem BLS */
        private const val MAX_SAVED_HITS = 40
        private const val MAX_BLS_HITS = 30

        /** Ausführliche Angaben von Open Food Facts nach 30 Tagen neu holen. */
        const val DETAILS_MAX_AGE = 30L * 24 * 60 * 60 * 1000
    }
}
