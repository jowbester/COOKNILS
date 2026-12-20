package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.Jsoup

/** Wandelt schema.org/Recipe (JSON-LD) in einen Entwurf um. */
object SchemaRecipe {

    /** Sucht in beliebig verschachteltem JSON-LD das erste Objekt vom Typ Recipe. */
    fun findRecipe(element: JsonElement): JsonObject? {
        when (element) {
            is JsonArray -> element.forEach { findRecipe(it)?.let { r -> return r } }
            is JsonObject -> {
                if (isRecipe(element["@type"])) return element
                element["@graph"]?.let { findRecipe(it)?.let { r -> return r } }
                element["mainEntity"]?.let { findRecipe(it)?.let { r -> return r } }
            }
            else -> Unit
        }
        return null
    }

    private fun isRecipe(type: JsonElement?): Boolean = when (type) {
        is JsonPrimitive -> type.contentOrNull?.endsWith("Recipe", ignoreCase = true) == true
        is JsonArray -> type.any { isRecipe(it) }
        else -> false
    }

    fun toDraft(obj: JsonObject, sourceUrl: String?): RecipeInput {
        val yieldText = text(obj["recipeYield"]) ?: text(obj["yield"])
        val (servings, label) = parseYield(yieldText)
        return RecipeInput(
            title = clean(text(obj["name"]).orEmpty()),
            description = clean(text(obj["description"]).orEmpty()),
            servings = servings ?: 4,
            servingsLabel = label,
            prepTime = duration(text(obj["prepTime"])),
            cookTime = duration(text(obj["cookTime"])),
            totalTime = duration(text(obj["totalTime"])),
            ingredients = strings(obj["recipeIngredient"] ?: obj["ingredients"]).map { clean(it) }
                .filter { it.isNotEmpty() },
            steps = instructions(obj["recipeInstructions"]),
            sourceUrl = sourceUrl ?: text(obj["url"]),
            imageUrl = image(obj["image"]),
            categoryNames = strings(obj["recipeCategory"]).flatMap { it.split(',') }
                .map { it.trim() }.filter { it.isNotEmpty() },
            nutrition = nutrition(obj["nutrition"]),
        )
    }

    /** schema.org/NutritionInformation – Angaben gelten pro Portion. */
    fun nutrition(e: JsonElement?): Nutrition? {
        val o = when (e) {
            is JsonObject -> e
            is JsonArray -> e.firstOrNull() as? JsonObject
            else -> null
        } ?: return null
        val kcal = NutritionText.value(text(o["calories"])) ?: return null
        return Nutrition(
            kcal = kcal,
            protein = NutritionText.value(text(o["proteinContent"])) ?: 0.0,
            carbs = NutritionText.value(text(o["carbohydrateContent"])) ?: 0.0,
            fat = NutritionText.value(text(o["fatContent"])) ?: 0.0,
        )
    }

    // ---- Hilfsfunktionen ----

    fun text(e: JsonElement?): String? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.contentOrNull
        is JsonArray -> e.firstNotNullOfOrNull { text(it) }
        is JsonObject -> text(e["text"]) ?: text(e["name"]) ?: text(e["@value"])
    }

    fun strings(e: JsonElement?): List<String> = when (e) {
        null, is JsonNull -> emptyList()
        is JsonPrimitive -> listOfNotNull(e.contentOrNull)
        is JsonArray -> e.mapNotNull { text(it) }
        is JsonObject -> listOfNotNull(text(e))
    }

    private fun instructions(e: JsonElement?): List<String> {
        val out = mutableListOf<String>()
        fun walk(x: JsonElement?) {
            when (x) {
                null, is JsonNull -> Unit
                is JsonPrimitive -> x.contentOrNull?.let { text ->
                    // Manchmal ein einziger Text mit Zeilenumbrüchen oder HTML
                    val withBreaks = text.replace(Regex("(?i)<br\\s*/?>|</p>|</li>"), "\n")
                    clean(withBreaks, keepNewlines = true).split('\n')
                        .map { it.trim() }.filter { it.isNotEmpty() }
                        .forEach { out += it }
                }
                is JsonArray -> x.forEach { walk(it) }
                is JsonObject -> {
                    val type = text(x["@type"]).orEmpty()
                    if (type.contains("Section", ignoreCase = true)) {
                        text(x["name"])?.let { out += "${clean(it)}:" }
                        walk(x["itemListElement"])
                    } else {
                        val t = text(x["text"]) ?: text(x["name"])
                        if (t != null) walk(JsonPrimitive(t))
                    }
                }
            }
        }
        walk(e)
        return out
    }

    private fun image(e: JsonElement?): String? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.contentOrNull
        is JsonArray -> e.firstNotNullOfOrNull { image(it) }
        is JsonObject -> text(e["url"]) ?: text(e["contentUrl"])
    }

    fun clean(s: String, keepNewlines: Boolean = false): String {
        if (s.isBlank()) return ""
        return if (keepNewlines) {
            s.split('\n').joinToString("\n") { Jsoup.parse(it).text() }
        } else {
            Jsoup.parse(s).text().trim()
        }
    }

    /** "4 Portionen" -> (4, "Portionen"), "12" -> (12, "Portionen") */
    fun parseYield(text: String?): Pair<Int?, String> {
        if (text.isNullOrBlank()) return null to "Portionen"
        val m = Regex("(\\d+)\\s*([\\p{L}.]+)?").find(text) ?: return null to "Portionen"
        val n = m.groupValues[1].toIntOrNull()
        val raw = m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() && it.length > 2 }
        val label = when {
            raw == null -> "Portionen"
            raw.startsWith("Portion", ignoreCase = true) -> "Portionen"
            raw.startsWith("Person", ignoreCase = true) -> "Personen"
            else -> raw
        }
        return n to label
    }

    /** ISO-8601 "PT1H30M" -> "1 Std. 30 Min." (sonst Text unverändert). */
    fun duration(iso: String?): String {
        if (iso.isNullOrBlank()) return ""
        val m = Regex("^P(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$", RegexOption.IGNORE_CASE)
            .find(iso.trim()) ?: return iso
        val d = m.groupValues[1].toIntOrNull() ?: 0
        var h = m.groupValues[2].toIntOrNull() ?: 0
        var min = m.groupValues[3].toIntOrNull() ?: 0
        h += d * 24
        if (min >= 60) { h += min / 60; min %= 60 }
        return buildList {
            if (h > 0) add("$h Std.")
            if (min > 0) add("$min Min.")
        }.joinToString(" ")
    }
}
