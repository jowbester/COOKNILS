package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.BackupImportResult
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.LogEntry
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.formatNumber
import de.hko.kochbuch.server.BadRequest
import de.hko.kochbuch.server.Images
import de.hko.kochbuch.server.RecipeStore
import de.hko.kochbuch.server.TrackingStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sicherung als ZIP im selben Format wie die Android-App:
 *   recipes.json  – alle Rezepte im schema.org/Recipe-Format (+ eigene Zusatzfelder)
 *   images/…      – die Rezeptfotos
 *   Tracking (Ziele, Lebensmittel, Tagebuch, Zutat-Zuordnungen) unter "tracking";
 *   Tagebuch, Ziele und Favoriten gehören der Person, die sichert bzw. einspielt.
 */
class Backup(
    private val recipes: RecipeStore,
    private val tracking: TrackingStore,
    private val images: Images,
) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun export(userId: Long, out: OutputStream): Int {
        val all = recipes.all(userId)
        val categories = recipes.categories()
        val categoryNames = categories.associate { it.id to it.name }
        val plan = recipes.plan()
        val foods = tracking.allFoods(userId)
        val logEntries = tracking.allLogEntries(userId)
        val links = tracking.allIngredientLinks()
        val goal = tracking.goal(userId)
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT)

        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("exportedAt", iso.format(Date()))
            putJsonArray("categories") { categories.forEach { add(JsonPrimitive(it.name)) } }
            putJsonArray("plan") {
                plan.forEach { p ->
                    addJsonObject {
                        p.recipeId?.let { put("recipeId", it) }
                        put("note", p.note)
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
                            f.code?.let { put("code", it) }
                            put("source", f.source)
                            put("kcal100", f.kcal100)
                            put("protein100", f.protein100)
                            put("carbs100", f.carbs100)
                            put("fat100", f.fat100)
                            f.servingGrams?.let { put("servingGrams", it) }
                            f.extra100?.let { put("extra100", json.encodeToJsonElement(NutritionExtra.serializer(), it)) }
                            f.nutriScore?.let { put("nutriScore", it) }
                            f.nova?.let { put("nova", it) }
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
                            e.extra?.let { put("extra", json.encodeToJsonElement(NutritionExtra.serializer(), it)) }
                            e.nutriScore?.let { put("nutriScore", it) }
                            e.nova?.let { put("nova", it) }
                            e.addedBy?.let { put("addedBy", it) }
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
                all.forEach { r ->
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
                        putJsonArray("recipeIngredient") { r.ingredients.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("recipeInstructions") {
                            r.steps.forEach { step ->
                                addJsonObject {
                                    put("@type", "HowToStep")
                                    put("text", step)
                                }
                            }
                        }
                        putJsonArray("recipeCategory") {
                            r.categoryIds.mapNotNull { categoryNames[it] }.forEach { add(JsonPrimitive(it)) }
                        }
                        r.sourceUrl?.let { put("url", it) }
                        r.imageFile?.let { put("image", "images/$it") }
                        r.nutrition?.let { n ->
                            putJsonObject("nutrition") {
                                put("@type", "NutritionInformation")
                                put("calories", "${num(n.kcal)} kcal")
                                put("proteinContent", "${num(n.protein)} g")
                                put("carbohydrateContent", "${num(n.carbs)} g")
                                put("fatContent", "${num(n.fat)} g")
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

        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("recipes.json"))
            zip.write(json.encodeToString(JsonObject.serializer(), root).toByteArray())
            zip.closeEntry()
            all.mapNotNull { it.imageFile }.distinct().forEach { name ->
                val file = images.file(name) ?: return@forEach
                zip.putNextEntry(ZipEntry("images/$name"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return all.size
    }

    private fun extra(e: JsonElement?): NutritionExtra? =
        (e as? JsonObject)?.let { runCatching { json.decodeFromJsonElement(NutritionExtra.serializer(), it) }.getOrNull() }

    fun import(userId: Long, input: InputStream): BackupImportResult {
        var recipesJson: String? = null
        // Bildnamen in der Sicherung -> gespeicherter Name
        val imageNames = mutableMapOf<String, String>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == "recipes.json" -> recipesJson = zip.readBytes().decodeToString()
                    name.startsWith("images/") && !entry.isDirectory -> {
                        val fileName = name.removePrefix("images/")
                        if (fileName.isNotEmpty() && !fileName.contains('/') && !fileName.contains("..")) {
                            val bytes = zip.readBytes()
                            runCatching {
                                imageNames[fileName] = if (Images.NAME.matches(fileName)) {
                                    java.io.File(images.dir, fileName).writeBytes(bytes)
                                    fileName
                                } else {
                                    images.save(bytes)
                                }
                            }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val text = recipesJson ?: throw BadRequest("Keine Kochbuch-Sicherung (recipes.json fehlt)")
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw BadRequest("recipes.json ist beschädigt") }
        if (root["format"]?.jsonPrimitive?.content != FORMAT) throw BadRequest("Unbekanntes Dateiformat")

        (root["categories"] as? JsonArray)?.forEach { recipes.addCategory(it.jsonPrimitive.content) }

        var added = 0
        var updated = 0
        var skipped = 0
        root["recipes"]?.jsonArray?.forEach { element ->
            val obj = element.jsonObject
            val extra = obj["x_kochbuch"]?.jsonObject
            val draft = SchemaRecipe.toDraft(obj, null)
            val id = SchemaRecipe.text(obj["identifier"]) ?: UUID.randomUUID().toString()
            val updatedAt = extra?.get("updatedAt")?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
            val favorite = extra?.get("favorite")?.jsonPrimitive?.booleanOrNull ?: false

            val existing = recipes.raw(id)
            if (existing != null && existing.updatedAt >= updatedAt) {
                skipped++
                if (favorite) recipes.setFavorite(userId, id, true)
                return@forEach
            }
            val image = SchemaRecipe.text(obj["image"])?.removePrefix("images/")?.let { imageNames[it] }
            val recipe = Recipe(
                id = id,
                title = draft.title.ifBlank { "Ohne Titel" },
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
                imageFile = image ?: existing?.imageFile,
                createdAt = extra?.get("createdAt")?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                updatedAt = updatedAt,
                nutrition = draft.nutrition,
                preferStatedNutrition = extra?.get("preferStatedNutrition")?.jsonPrimitive?.booleanOrNull ?: false,
            )
            val categoryIds = SchemaRecipe.strings(obj["recipeCategory"]).map { recipes.addCategory(it) }.toSet()
            recipes.put(recipe, categoryIds)
            if (favorite) recipes.setFavorite(userId, id, true)
            if (existing != null) updated++ else added++
        }

        // Wochenplan: fehlende Einträge ergänzen
        val existingPlan = recipes.plan()
        (root["plan"] as? JsonArray)?.forEach { element ->
            val obj = element.jsonObject
            val recipeId = SchemaRecipe.text(obj["recipeId"])
            val note = SchemaRecipe.text(obj["note"]).orEmpty()
            val already = existingPlan.any {
                (recipeId != null && it.recipeId == recipeId) || (recipeId == null && it.recipeId == null && it.note == note)
            }
            val recipeExists = recipeId == null || recipes.raw(recipeId) != null
            if (!already && recipeExists && (recipeId != null || note.isNotBlank())) recipes.addToPlan(recipeId, note)
        }

        val logEntries = (root["tracking"] as? JsonObject)?.let { importTracking(userId, it) } ?: 0
        return BackupImportResult(added, updated, skipped, logEntries)
    }

    private fun importTracking(userId: Long, t: JsonObject): Int {
        fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

        (t["goal"] as? JsonObject)?.let { g ->
            val d = NutritionGoal()
            runCatching {
                tracking.setGoal(
                    userId,
                    NutritionGoal(
                        kcal = g.d("kcal")?.toInt() ?: d.kcal,
                        proteinPct = g.d("proteinPct")?.toInt() ?: d.proteinPct,
                        carbsPct = g.d("carbsPct")?.toInt() ?: d.carbsPct,
                        fatPct = g.d("fatPct")?.toInt() ?: d.fatPct,
                    ),
                )
            }
        }

        // Lebensmittel: gleiche (Name, Marke, Barcode, Quelle) nicht doppelt anlegen; alte -> neue IDs merken
        val existing = tracking.allFoods(userId)
        val idMap = mutableMapOf<Long, Long>()
        (t["foods"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val name = o.s("name") ?: return@forEach
            val food = Food(
                name = name,
                brand = o.s("brand").orEmpty(),
                barcode = o.s("barcode"),
                source = o.s("source") ?: Food.SOURCE_CUSTOM,
                kcal100 = o.d("kcal100") ?: 0.0,
                protein100 = o.d("protein100") ?: 0.0,
                carbs100 = o.d("carbs100") ?: 0.0,
                fat100 = o.d("fat100") ?: 0.0,
                servingGrams = o.d("servingGrams"),
                extra100 = extra(o["extra100"]),
                nutriScore = o.s("nutriScore"),
                nova = o.d("nova")?.toInt(),
                createdAt = o.l("createdAt") ?: System.currentTimeMillis(),
                favorite = (o["favorite"] as? JsonPrimitive)?.booleanOrNull ?: false,
                code = o.s("code"),
            )
            val same = existing.firstOrNull {
                it.name == food.name && it.brand == food.brand && it.barcode == food.barcode && it.source == food.source &&
                    it.code == food.code
            }
            val newId = same?.id ?: tracking.saveFood(userId, food)
            if (food.favorite && same != null && !same.favorite) tracking.setFoodFavorite(userId, same, true)
            o.l("id")?.let { idMap[it] = newId }
        }

        var imported = 0
        (t["log"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val day = runCatching { LocalDate.parse(o.s("date")).toEpochDay() }.getOrNull() ?: return@forEach
            val ok = tracking.importEntry(
                userId,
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
                    recipeId = o.s("recipeId"),
                    extra = extra(o["extra"]),
                    nutriScore = o.s("nutriScore"),
                    nova = o.d("nova")?.toInt(),
                    addedBy = o.s("addedBy"),
                ),
            )
            if (ok) imported++
        }

        (t["ingredientFoods"] as? JsonArray)?.forEach { el ->
            val o = el as? JsonObject ?: return@forEach
            val recipeId = o.s("recipeId") ?: return@forEach
            val foodId = o.l("foodId")?.let { idMap[it] } ?: return@forEach
            if (recipes.raw(recipeId) == null) return@forEach
            tracking.putIngredientLink(
                recipeId, o.s("ingredientKey") ?: return@forEach, foodId, o.d("gramsPerUnit") ?: return@forEach,
            )
        }
        return imported
    }

    private fun num(v: Double) = formatNumber(v, 1).replace(',', '.')

    companion object {
        const val FORMAT = "kochbuch-backup"
    }
}
