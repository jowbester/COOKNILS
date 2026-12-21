package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.AiProviderInfo
import de.hko.kochbuch.api.AiSettings
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionText
import de.hko.kochbuch.server.BadRequest
import de.hko.kochbuch.server.Images
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.awt.image.BufferedImage
import java.io.IOException
import java.util.Base64

/** Anbieter für die KI-Erkennung. */
enum class AiProvider(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyHint: String,
) {
    ANTHROPIC("anthropic", "Anthropic (Claude)", "https://api.anthropic.com/v1", "claude-sonnet-5-5", "console.anthropic.com"),
    OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "anthropic/claude-sonnet-5.5", "openrouter.ai/keys"),
    OPENAI_COMPATIBLE("openai", "OpenAI-kompatibel (eigene URL)", "https://api.openai.com/v1", "", "z. B. OpenAI, Mistral, Groq, Ollama"),
    ;

    fun info() = AiProviderInfo(id, label, defaultBaseUrl, defaultModel, keyHint)

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: ANTHROPIC
    }
}

data class AiConfig(
    val provider: AiProvider,
    val apiKey: String,
    val model: String,
    val baseUrl: String,
) {
    val effectiveModel get() = model.ifBlank { provider.defaultModel }
    val effectiveBaseUrl get() = baseUrl.ifBlank { provider.defaultBaseUrl }.trimEnd('/')

    /** Für die Anzeige: Schlüssel nur maskiert. */
    fun toSettings() = AiSettings(
        provider = provider.id,
        apiKey = if (apiKey.isBlank()) "" else "…" + apiKey.takeLast(4),
        model = model,
        baseUrl = baseUrl,
        hasKey = apiKey.isNotBlank(),
    )

    companion object {
        const val KEY_PROVIDER = "ai_provider"
        const val KEY_API = "ai_api_key"
        const val KEY_MODEL = "ai_model"
        const val KEY_BASE_URL = "ai_base_url"

        fun from(settings: Map<String, String>): AiConfig {
            val provider = AiProvider.fromId(settings[KEY_PROVIDER])
            return AiConfig(
                provider = provider,
                apiKey = settings[KEY_API].orEmpty(),
                model = settings[KEY_MODEL] ?: provider.defaultModel,
                baseUrl = settings[KEY_BASE_URL].orEmpty(),
            )
        }
    }
}

/**
 * Rezepterkennung per KI (optional, braucht einen eigenen API-Schlüssel pro Person).
 * Unterstützt die Anthropic-API sowie alle OpenAI-kompatiblen APIs (OpenRouter, OpenAI, …).
 */
class AiClient(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun recipeFromImages(config: AiConfig, images: List<BufferedImage>, categories: List<String>): RecipeInput {
        val encoded = images.map { Base64.getEncoder().encodeToString(Images.toJpeg(Images.scale(it, 1568))) }
        val text = if (encoded.size > 1) {
            "Die Fotos zeigen zusammen EIN Rezept (z. B. mehrere Seiten). Lies es vollständig aus."
        } else {
            "Lies das Rezept auf dem Foto vollständig aus."
        }
        return ask(config, encoded, text, categories)
    }

    fun recipeFromText(config: AiConfig, pageText: String, categories: List<String>): RecipeInput =
        ask(config, emptyList(), "Hier ist der Text einer Webseite. Lies das Rezept daraus aus.\n\n$pageText", categories)

    private fun ask(config: AiConfig, images: List<String>, text: String, categories: List<String>): RecipeInput =
        parseAnswer(complete(config, systemPrompt(categories), images, text))

    /** Fotos einer Verpackung (vorne, hinten, Nährwerttabelle) → eigenes Lebensmittel mit Zutaten usw. */
    fun foodFromImages(config: AiConfig, images: List<BufferedImage>): FoodDetails {
        val encoded = images.map { Base64.getEncoder().encodeToString(Images.toJpeg(Images.scale(it, 1568))) }
        val text = "Die Fotos zeigen dieselbe Lebensmittelverpackung von verschiedenen Seiten. Lies das Produkt aus."
        return parseFood(complete(config, FOOD_PROMPT, encoded, text))
    }

    /** Fragt die KI und gibt den Antworttext zurück. */
    private fun complete(config: AiConfig, system: String, images: List<String>, text: String): String {
        if (config.apiKey.isBlank()) throw BadRequest("Kein KI-API-Schlüssel hinterlegt (Einstellungen)")
        val model = config.effectiveModel
        if (model.isBlank()) throw BadRequest("Kein KI-Modell eingetragen (Einstellungen)")
        val request = AiProtocol.buildRequest(config, model, system, images, text)
        val name = config.provider.label

        val responseText = http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    json.parseToJsonElement(body).jsonObject["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
                }.getOrDefault(body.take(200))
                throw IOException(
                    when (response.code) {
                        401 -> "API-Schlüssel für $name ist ungültig"
                        402 -> "Kein Guthaben mehr bei $name"
                        404 -> "Modell \"$model\" nicht gefunden – bitte in den Einstellungen prüfen ($message)"
                        429 -> "Zu viele Anfragen – bitte kurz warten"
                        529, 503 -> "$name ist gerade überlastet – bitte später nochmal"
                        else -> "KI-Fehler ${response.code}: $message"
                    },
                )
            }
            body
        }
        return AiProtocol.extractAnswer(config.provider, responseText)
    }

    fun parseFood(answer: String): FoodDetails {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("Die KI hat kein Lebensmittel erkannt")
        val obj = json.parseToJsonElement(answer.substring(start, end + 1)).jsonObject
        obj["error"]?.let { if (it !is JsonNull) throw IOException(it.jsonPrimitive.content) }

        fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }
        fun num(o: JsonObject?, k: String): Double? {
            val p = o?.get(k) as? JsonPrimitive ?: return null
            if (p is JsonNull) return null
            return p.content.replace(',', '.').replace(Regex("[^0-9.]"), "").toDoubleOrNull()?.takeIf { it >= 0 }
        }
        fun list(k: String) = SchemaRecipe.strings(obj[k]).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val name = str(obj, "name") ?: throw IOException("Die KI konnte keinen Produktnamen erkennen")
        val n = obj["per100"] as? JsonObject
        val kcal = num(n, "kcal") ?: num(n, "kj")?.let { it / 4.184 }
            ?: throw IOException("Keine Nährwerttabelle erkannt – bitte auch die Seite mit den Nährwerten fotografieren")
        val nova = num(obj, "nova")?.toInt()?.takeIf { it in 1..4 }
        val food = Food(
            name = name,
            brand = str(obj, "brand").orEmpty(),
            barcode = str(obj, "barcode")?.filter { it.isDigit() }?.takeIf { it.length in 8..14 },
            source = Food.SOURCE_CUSTOM,
            kcal100 = kcal,
            protein100 = num(n, "protein") ?: 0.0,
            carbs100 = num(n, "carbs") ?: 0.0,
            fat100 = num(n, "fat") ?: 0.0,
            servingGrams = num(obj, "servingGrams")?.takeIf { it > 0 },
            extra100 = NutritionExtra.orNull(
                NutritionExtra(
                    saturatedFat = num(n, "saturatedFat"),
                    monounsaturatedFat = num(n, "monounsaturatedFat"),
                    polyunsaturatedFat = num(n, "polyunsaturatedFat"),
                    sugar = num(n, "sugar"),
                    fiber = num(n, "fiber"),
                    salt = num(n, "salt"),
                ),
            ),
            nutriScore = str(obj, "nutriScore")?.lowercase()?.takeIf { it in setOf("a", "b", "c", "d", "e") },
            nova = nova,
        )
        return FoodDetails(
            food = food,
            ingredients = str(obj, "ingredients"),
            allergens = list("allergens"),
            traces = list("traces"),
            additives = list("additives"),
            labels = list("labels"),
            quantity = str(obj, "quantity"),
            novaEstimated = nova != null,
        )
    }

    fun parseAnswer(answer: String): RecipeInput {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("Antwort der KI war kein Rezept")
        val obj = json.parseToJsonElement(answer.substring(start, end + 1)).jsonObject
        obj["error"]?.let { throw IOException(it.jsonPrimitive.content) }

        fun str(name: String) = SchemaRecipe.text(obj[name]).orEmpty().trim()
        return RecipeInput(
            title = str("title"),
            description = str("description"),
            servings = obj["servings"]?.jsonPrimitive?.intOrNull ?: 4,
            servingsLabel = str("servingsLabel").ifEmpty { "Portionen" },
            prepTime = str("prepTime"),
            cookTime = str("cookTime"),
            totalTime = str("totalTime"),
            ingredients = SchemaRecipe.strings(obj["ingredients"]),
            steps = SchemaRecipe.strings(obj["steps"]),
            notes = str("notes"),
            categoryNames = SchemaRecipe.strings(obj["categories"]),
            nutrition = (obj["nutrition"] as? JsonObject)?.let { n ->
                fun num(k: String) = NutritionText.value(SchemaRecipe.text(n[k]))
                num("kcal")?.let { Nutrition(it, num("protein") ?: 0.0, num("carbs") ?: 0.0, num("fat") ?: 0.0) }
            },
        )
    }

    private val FOOD_PROMPT = """
        Du liest Lebensmittelverpackungen von Fotos aus (Vorderseite, Rückseite, Nährwerttabelle, Zutatenliste).
        Antworte AUSSCHLIESSLICH mit einem JSON-Objekt, ohne weiteren Text, in diesem Format:
        {
          "name": "Produktname auf Deutsch, z. B. Vollkorn-Haferflocken",
          "brand": "Marke oder leer",
          "quantity": "Packungsinhalt, z. B. 500 g, oder null",
          "servingGrams": 40,
          "barcode": "EAN-Ziffern unter dem Strichcode oder null",
          "per100": {"kcal": 372, "protein": 13.5, "carbs": 58.7, "sugar": 1.2, "fat": 7.0,
                     "saturatedFat": 1.3, "monounsaturatedFat": null, "polyunsaturatedFat": null,
                     "fiber": 10.0, "salt": 0.02},
          "ingredients": "Zutatenliste wie aufgedruckt oder null",
          "allergens": ["Gluten"],
          "traces": ["Schalenfrüchte (Nüsse)"],
          "additives": ["E322 Lecithine"],
          "labels": ["Bio"],
          "nutriScore": null,
          "nova": 1
        }
        Regeln:
        - "per100": Werte pro 100 g (bei Getränken pro 100 ml) genau aus der Nährwerttabelle übernehmen, in Gramm,
          kcal als Zahl. Steht nur kJ da, in kcal umrechnen (kJ / 4,184). Steht die Tabelle nur pro Portion da,
          mit dem Portionsgewicht auf 100 g umrechnen. Fehlende Werte: null. Nichts schätzen.
          "carbs" sind die gesamten Kohlenhydrate, "sugar" der Teil „davon Zucker“;
          "saturatedFat" ist „davon gesättigte Fettsäuren“.
        - "servingGrams": Gewicht einer Portion/eines Stücks in Gramm, wenn angegeben, sonst null.
        - "ingredients": Zutatenliste vollständig und wörtlich (auf Deutsch, ggf. übersetzen), ohne „Zutaten:“ am Anfang.
        - "allergens": Allergene aus der Zutatenliste (meist fett gedruckt) oder „Enthält …“, deutsche Namen der
          14 Hauptallergene (Gluten, Krebstiere, Eier, Fisch, Erdnüsse, Soja, Milch, Schalenfrüchte (Nüsse), Sellerie,
          Senf, Sesam, Schwefeldioxid/Sulfite, Lupinen, Weichtiere).
        - "traces": nur aus „Kann Spuren von … enthalten“.
        - "additives": Zusatzstoffe mit E-Nummer und Namen, soweit in der Zutatenliste erkennbar.
        - "labels": aufgedruckte Siegel wie Bio, Vegan, Vegetarisch, Glutenfrei, Laktosefrei, Fairtrade, Ohne Gentechnik.
        - "nutriScore": Buchstabe "a" bis "e" nur, wenn das Nutri-Score-Logo zu sehen ist (hervorgehobener Buchstabe), sonst null.
        - "nova": Verarbeitungsgrad nach NOVA anhand der Zutaten einschätzen: 1 = unverarbeitet/minimal verarbeitet
          (z. B. Obst, Gemüse, Milch, Haferflocken, Nüsse ohne Zusätze), 2 = verarbeitete Küchenzutat (Öl, Butter,
          Zucker, Salz, Mehl), 3 = verarbeitetes Lebensmittel (wenige Zutaten wie Salz, Zucker, Öl zugesetzt: z. B.
          Käse, Brot vom Bäcker, Gemüsekonserven), 4 = hochverarbeitet (industrielle Zutaten wie Aromen, Emulgatoren,
          Süßstoffe, Geschmacksverstärker, modifizierte Stärke, Glukosesirup, Farbstoffe). Ohne Zutatenliste: null.
        - Wenn keine Lebensmittelverpackung zu erkennen ist, antworte mit {"error": "kurze Begründung auf Deutsch"}.
    """.trimIndent()

    private fun systemPrompt(categories: List<String>) = """
        Du liest Kochrezepte aus Fotos oder Texten aus und gibst sie strukturiert zurück.
        Antworte AUSSCHLIESSLICH mit einem JSON-Objekt, ohne weiteren Text, in diesem Format:
        {
          "title": "Name des Rezepts",
          "description": "kurze Beschreibung oder leer",
          "servings": 4,
          "servingsLabel": "Portionen",
          "prepTime": "z. B. 20 Min. oder leer",
          "cookTime": "",
          "totalTime": "",
          "ingredients": ["200 g Mehl", "1 ½ EL Olivenöl", "Für die Soße:", "1 Zwiebel"],
          "steps": ["Erster Arbeitsschritt.", "Zweiter Arbeitsschritt."],
          "notes": "Tipps oder leer",
          "categories": [],
          "nutrition": {"kcal": 450, "protein": 20, "carbs": 50, "fat": 15}
        }
        Regeln:
        - Jede Zutat ist ein eigener Eintrag im Format "Menge Einheit Zutat" (Menge zuerst!),
          damit Mengen später umgerechnet werden können. Mengen genau übernehmen, nicht umrechnen.
        - Zwischenüberschriften bei Zutaten als eigener Eintrag mit Doppelpunkt am Ende ("Für den Teig:").
        - "servings" ist die Anzahl Portionen/Stück, für die das Rezept geschrieben ist (Zahl). Wenn nicht angegeben: 4.
          "servingsLabel" ist die Einheit dazu (z. B. "Portionen", "Stück", "Personen").
        - Arbeitsschritte vollständig und sinngemäß wörtlich übernehmen, ein Schritt pro Eintrag, ohne Nummerierung.
          Offensichtliche Erkennungs- oder Tippfehler korrigieren.
        - Sprache: Deutsch (wenn das Rezept in einer anderen Sprache ist, ins Deutsche übersetzen).
        - "categories": wähle passende aus dieser Liste (oder leer lassen): ${categories.joinToString(", ") { "\"$it\"" }}
        - "nutrition": Nährwerte PRO PORTION (kcal, Eiweiß/Kohlenhydrate/Fett in Gramm), nur wenn sie im
          Rezept angegeben sind (z. B. "Pro Portion: 450 kcal, 20 g E, 15 g F, 50 g KH"). Sonst null. Nicht schätzen.
        - Wenn kein Rezept zu erkennen ist, antworte mit {"error": "kurze Begründung auf Deutsch"}.
    """.trimIndent()
}

/** Anfrage- und Antwortformat der KI-Anbieter (Anthropic Messages API bzw. OpenAI Chat Completions). */
object AiProtocol {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** [images] sind Base64-kodierte JPEGs. */
    fun buildRequest(config: AiConfig, model: String, system: String, images: List<String>, text: String): Request =
        when (config.provider) {
            AiProvider.ANTHROPIC -> anthropicRequest(config, model, system, images, text)
            AiProvider.OPENROUTER, AiProvider.OPENAI_COMPATIBLE -> openAiRequest(config, model, system, images, text)
        }

    /** Holt den Antworttext aus einer erfolgreichen API-Antwort. */
    fun extractAnswer(provider: AiProvider, responseText: String): String {
        val root = json.parseToJsonElement(responseText).jsonObject
        return when (provider) {
            AiProvider.ANTHROPIC -> root["content"]!!.jsonArray
                .map { it.jsonObject }
                .filter { it["type"]?.jsonPrimitive?.content == "text" }
                .joinToString("") { it["text"]!!.jsonPrimitive.content }
            else -> {
                root["error"]?.let { err ->
                    val msg = runCatching { err.jsonObject["message"]!!.jsonPrimitive.content }.getOrDefault(err.toString())
                    throw IOException("KI-Fehler: $msg")
                }
                val content = root["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject?.get("content")
                when (content) {
                    null, is JsonNull -> ""
                    is JsonPrimitive -> content.content
                    is JsonArray -> content.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
                    else -> content.toString()
                }
            }
        }
    }

    private fun anthropicRequest(config: AiConfig, model: String, system: String, images: List<String>, text: String): Request {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 8000)
            put("system", system)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        images.forEach { data ->
                            addJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64")
                                    put("media_type", "image/jpeg")
                                    put("data", data)
                                }
                            }
                        }
                        addJsonObject {
                            put("type", "text")
                            put("text", text)
                        }
                    }
                }
            }
        }.toString()
        return Request.Builder()
            .url("${config.effectiveBaseUrl}/messages")
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
    }

    private fun openAiRequest(config: AiConfig, model: String, system: String, images: List<String>, text: String): Request {
        val baseUrl = config.effectiveBaseUrl
        // Die offizielle OpenAI-API will bei neueren Modellen "max_completion_tokens"
        val tokenParam = if (baseUrl.contains("api.openai.com")) "max_completion_tokens" else "max_tokens"
        val body = buildJsonObject {
            put("model", model)
            put(tokenParam, 8000)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", system)
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        images.forEach { data ->
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") { put("url", "data:image/jpeg;base64,$data") }
                            }
                        }
                        addJsonObject {
                            put("type", "text")
                            put("text", text)
                        }
                    }
                }
            }
        }.toString()
        return Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer ${config.apiKey}")
            .apply {
                if (config.provider == AiProvider.OPENROUTER) {
                    header("HTTP-Referer", "https://github.com/jowbester/cooknils")
                    header("X-Title", "Kochbuch")
                }
            }
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
    }
}
