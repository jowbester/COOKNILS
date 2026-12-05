package de.hko.kochbuch.importer

import android.content.Context
import android.net.Uri
import de.hko.kochbuch.data.RecipeEntity
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.IngredientFood
import de.hko.kochbuch.data.LogEntry
import de.hko.kochbuch.data.RecipeRepository
import de.hko.kochbuch.data.Settings
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.formatNumber
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sicherung als ZIP:
 *   recipes.json  – alle Rezepte im schema.org/Recipe-Format (+ App-eigene Zusatzfelder)
 *   images/…      – die Rezeptfotos
 *   Tracking (Ziele, Lebensmittel, Tagebuch, Zutat-Zuordnungen) steht unter "tracking" in recipes.json
 */
class BackupManager(
    private val context: Context,
    private val repository: RecipeRepository,
    private val tracking: TrackingRepository,
    private val settings: Settings,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    data class ImportResult(val added: Int, val updated: Int, val skipped: Int)

    suspend fun export(target: Uri): Int = withContext(Dispatchers.IO) {
        val recipes = repository.getAllRecipes()
        val categories = repository.getCategories()
        val plan = repository.getPlan()
        val foods = tracking.getAllFoods()
        val logEntries = tracking.getAllLogEntries()
        val links = tracking.getAllIngredientFoods()
        val goal = settings.goal.first()
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT)

        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("exportedAt", iso.format(Date()))
            putJsonArray("categories") { categories.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) } }
            putJsonArray("plan") {
                plan.forEach { p ->
                    addJsonObject {
                        p.entry.recipeId?.let { put("recipeId", it) }
                        put("note", p.entry.note)
                    }
                }
            }
            putJsonObject("tracking") {
                putJsonObject("goal") {
                    put("kcal", goal.kcal)
                    put("proteinPct", goal.proteinPct)
                    put("carbsPct", goal.carbsPct)
                    put("fatPct", goal.fatPct)
                }
                putJsonArray("foods") {
                    foods.forEach { f ->
                        addJsonObject {
                            put("id", f.id)
                            put("name", f.name)
                            put("brand", f.brand)
                            f.barcode?.let { put("barcode", it) }
                            put("source", f.source)
                            put("kcal100", f.kcal100)
                            put("protein100", f.protein100)
                            put("carbs100", f.carbs100)
                            put("fat100", f.fat100)
                            f.servingGrams?.let { put("servingGrams", it) }
                            put("lastUsed", f.lastUsed)
                            put("createdAt", f.createdAt)
                            if (f.favorite) put("favorite", true)
                        }
                    }
                }
                putJsonArray("log") {
                    logEntries.forEach { e ->
                        addJsonObject {
                            put("date", LocalDate.ofEpochDay(e.day).toString())
                            put("time", e.time)
                            put("name", e.name)
                            put("amount", e.amount)
                            put("amountUnit", e.amountUnit)
                            put("kcal", e.kcal)
                            put("protein", e.protein)
                            put("carbs", e.carbs)
                            put("fat", e.fat)
                            e.foodId?.let { put("foodId", it) }
                            e.recipeId?.let { put("recipeId", it) }
                        }
                    }
                }
                putJsonArray("ingredientFoods") {
                    links.forEach { l ->
                        addJsonObject {
                            put("recipeId", l.recipeId)
                            put("ingredientKey", l.ingredientKey)
                            put("foodId", l.foodId)
                            put("gramsPerUnit", l.gramsPerUnit)
                        }
                    }
                }
            }
            putJsonArray("recipes") {
                recipes.forEach { rc ->
                    val r = rc.recipe
                    addJsonObject {
                        put("@context", "https://schema.org")
                        put("@type", "Recipe")
                        put("identifier", r.id)
                        put("name", r.title)
                        put("description", r.description)
                        put("recipeYield", "${r.servings} ${r.servingsLabel}")
                        put("prepTime", r.prepTime)
                        put("cookTime", r.cookTime)
                        put("totalTime", r.totalTime)
                        putJsonArray("recipeIngredient") { r.ingredients.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
                        putJsonArray("recipeInstructions") {
                            r.steps.forEach { step ->
                                addJsonObject {
                                    put("@type", "HowToStep")
                                    put("text", step)
                                }
                            }
                        }
                        putJsonArray("recipeCategory") { rc.categories.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) } }
                        r.sourceUrl?.let { put("url", it) }
                        r.imageFile?.let { put("image", "images/$it") }
                        r.kcal?.let { kcal ->
                            putJsonObject("nutrition") {
                                put("@type", "NutritionInformation")
                                put("calories", "${formatNumber(kcal, 1).replace(',', '.')} kcal")
                                r.protein?.let { put("proteinContent", "${formatNumber(it, 1).replace(',', '.')} g") }
                                r.carbs?.let { put("carbohydrateContent", "${formatNumber(it, 1).replace(',', '.')} g") }
                                r.fat?.let { put("fatContent", "${formatNumber(it, 1).replace(',', '.')} g") }
                            }
                        }
                        put("dateCreated", iso.format(Date(r.createdAt)))
                        put("dateModified", iso.format(Date(r.updatedAt)))
                        putJsonObject("x_kochbuch") {
                            put("servings", r.servings)
                            put("servingsLabel", r.servingsLabel)
                            put("notes", r.notes)
                            put("favorite", r.favorite)
                            put("createdAt", r.createdAt)
                            put("updatedAt", r.updatedAt)
                            put("preferStatedNutrition", r.preferStatedNutrition)
                        }
                    }
                }
            }
        }

        val out = context.contentResolver.openOutputStream(target)
            ?: throw IOException("Datei konnte nicht geschrieben werden")
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("recipes.json"))
            zip.write(json.encodeToString(JsonObject.serializer(), root).toByteArray())
            zip.closeEntry()
            recipes.mapNotNull { it.recipe.imageFile }.forEach { name ->
                val file = repository.images.file(name)
                if (file.exists()) {
                    zip.putNextEntry(ZipEntry("images/$name"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        recipes.size
    }

    suspend fun import(source: Uri): ImportResult = withContext(Dispatchers.IO) {
        var recipesJson: String? = null
        val input = context.contentResolver.openInputStream(source)
            ?: throw IOException("Datei konnte nicht geöffnet werden")
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == "recipes.json" -> recipesJson = zip.readBytes().decodeToString()
                    name.startsWith("images/") && !entry.isDirectory -> {
                        val fileName = name.removePrefix("images/")
                        // Nur einfache Dateinamen zulassen
                        if (fileName.isNotEmpty() && !fileName.contains('/') && !fileName.contains("..")) {
                            repository.images.saveBytes(fileName, zip.readBytes())
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val text = recipesJson ?: throw IOException("Keine Kochbuch-Sicherung (recipes.json fehlt)")
        val root = json.parseToJsonElement(text).jsonObject
        if (root["format"]?.jsonPrimitive?.content != FORMAT) throw IOException("Unbekanntes Dateiformat")

        (root["categories"] as? JsonArray)?.forEach { repository.addCategory(it.jsonPrimitive.content) }

        var added = 0
        var updated = 0
        var skipped = 0
        root["recipes"]!!.jsonArray.forEach { element ->
            val obj = element.jsonObject
            val extra = obj["x_kochbuch"]?.jsonObject
            val draft = SchemaRecipe.toDraft(obj, null)
            val id = SchemaRecipe.text(obj["identifier"]) ?: UUID.randomUUID().toString()
            val updatedAt = extra?.get("updatedAt")?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()

            val existing = repository.getRecipe(id)
            if (existing != null && existing.recipe.updatedAt >= updatedAt) {
                skipped++
                return@forEach
            }
            val image = SchemaRecipe.text(obj["image"])?.removePrefix("images/")
                ?.takeIf { repository.images.file(it).exists() }

            val entity = RecipeEntity(
                id = id,
                title = draft.title,
                description = draft.description,
                servings = extra?.get("servings")?.jsonPrimitive?.intOrNull ?: draft.servings,
                servingsLabel = extra?.get("servingsLabel")?.jsonPrimitive?.content ?: draft.servingsLabel,
                // Zeiten wurden als Klartext exportiert
                prepTime = SchemaRecipe.text(obj["prepTime"]).orEmpty(),
                cookTime = SchemaRecipe.text(obj["cookTime"]).orEmpty(),
                totalTime = SchemaRecipe.text(obj["totalTime"]).orEmpty(),
                ingredients = SchemaRecipe.strings(obj["recipeIngredient"]),
                steps = draft.steps,
                notes = extra?.get("notes")?.jsonPrimitive?.content.orEmpty(),
                sourceUrl = SchemaRecipe.text(obj["url"]),
                imageFile = image,
                favorite = extra?.get("favorite")?.jsonPrimitive?.booleanOrNull ?: false,
                createdAt = extra?.get("createdAt")?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                updatedAt = updatedAt,
                kcal = draft.nutrition?.kcal,
                protein = draft.nutrition?.protein,
                carbs = draft.nutrition?.carbs,
                fat = draft.nutrition?.fat,
                preferStatedNutrition = extra?.get("preferStatedNutrition")?.jsonPrimitive?.booleanOrNull ?: false,
            )
            val categoryIds = SchemaRecipe.strings(obj["recipeCategory"])
                .map { repository.addCategory(it) }.toSet()
            repository.putRecipe(entity, categoryIds)
            if (existing != null) updated++ else added++
        }
        // Wochenplan: fehlende Einträge ergänzen
        val existingPlan = repository.getPlan()
        (root["plan"] as? JsonArray)?.forEach { element ->
            val obj = element.jsonObject
            val recipeId = SchemaRecipe.text(obj["recipeId"])
            val note = SchemaRecipe.text(obj["note"]).orEmpty()
            val already = existingPlan.any {
                (recipeId != null && it.entry.recipeId == recipeId) ||
                    (recipeId == null && it.entry.recipeId == null && it.entry.note == note)
            }
            val recipeExists = recipeId == null || repository.getRecipe(recipeId) != null
            if (!already && recipeExists && (recipeId != null || note.isNotBlank())) {
                repository.addToPlan(recipeId, note)
            }
        }

        (root["tracking"] as? JsonObject)?.let { importTracking(it) }

        ImportResult(added, updated, skipped)
    }

    private suspend fun importTracking(t: JsonObject) {
        fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

        (t["goal"] as? JsonObject)?.let { g ->
            val d = NutritionGoal()
            settings.setGoal(
                NutritionGoal(
                    kcal = g.d("kcal")?.toInt() ?: d.kcal,
                    proteinPct = g.d("proteinPct")?.toInt() ?: d.proteinPct,
                    carbsPct = g.d("carbsPct")?.toInt() ?: d.carbsPct,
                    fatPct = g.d("fatPct")?.toInt() ?: d.fatPct,
                ),
            )
        }

        // Lebensmittel: gleiche (Name, Marke, Barcode) nicht doppelt anlegen; alte -> neue IDs merken
        val existing = tracking.getAllFoods()
        val idMap = mutableMapOf<Long, Long>()
        (t["foods"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val name = o.s("name") ?: return@forEach
            val food = FoodEntity(
                name = name,
                brand = o.s("brand").orEmpty(),
                barcode = o.s("barcode"),
                source = o.s("source") ?: FoodEntity.SOURCE_CUSTOM,
                kcal100 = o.d("kcal100") ?: 0.0,
                protein100 = o.d("protein100") ?: 0.0,
                carbs100 = o.d("carbs100") ?: 0.0,
                fat100 = o.d("fat100") ?: 0.0,
                servingGrams = o.d("servingGrams"),
                lastUsed = o.l("lastUsed") ?: 0,
                createdAt = o.l("createdAt") ?: System.currentTimeMillis(),
                favorite = (o["favorite"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
            val same = existing.firstOrNull {
                it.name == food.name && it.brand == food.brand && it.barcode == food.barcode && it.source == food.source
            }
            val newId = same?.id ?: tracking.saveFood(food)
            if (food.favorite && same != null && !same.favorite) tracking.setFavorite(same, true)
            o.l("id")?.let { idMap[it] = newId }
        }

        (t["log"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val day = runCatching { LocalDate.parse(o.s("date")).toEpochDay() }.getOrNull() ?: return@forEach
            tracking.importEntry(
                LogEntry(
                    day = day,
                    time = o.l("time") ?: 0,
                    name = o.s("name") ?: return@forEach,
                    amount = o.d("amount") ?: 1.0,
                    amountUnit = o.s("amountUnit").orEmpty(),
                    kcal = o.d("kcal") ?: 0.0,
                    protein = o.d("protein") ?: 0.0,
                    carbs = o.d("carbs") ?: 0.0,
                    fat = o.d("fat") ?: 0.0,
                    foodId = o.l("foodId")?.let { idMap[it] },
                    recipeId = o.s("recipeId")?.takeIf { repository.getRecipe(it) != null },
                ),
            )
        }

        (t["ingredientFoods"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val recipeId = o.s("recipeId") ?: return@forEach
            val foodId = o.l("foodId")?.let { idMap[it] } ?: return@forEach
            if (repository.getRecipe(recipeId) == null) return@forEach
            tracking.putIngredientLink(
                IngredientFood(
                    recipeId = recipeId,
                    ingredientKey = o.s("ingredientKey") ?: return@forEach,
                    foodId = foodId,
                    gramsPerUnit = o.d("gramsPerUnit") ?: return@forEach,
                ),
            )
        }
    }

    companion object {
        const val FORMAT = "kochbuch-backup"
    }
}
