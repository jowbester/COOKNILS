package de.hko.kochbuch.importer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.data.Settings
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Rezepterkennung per KI (optional, braucht eigenen API-Schlüssel).
 * Unterstützt die Anthropic-API sowie alle OpenAI-kompatiblen APIs (OpenRouter, OpenAI, …).
 */
class AiClient(
    private val context: Context,
    private val http: OkHttpClient,
    private val settings: Settings,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun isConfigured() = settings.aiNow().apiKey.isNotBlank()

    suspend fun recipeFromImages(uris: List<Uri>, categories: List<String>): RecipeDraft {
        val images = withContext(Dispatchers.IO) {
            uris.map { uri ->
                val bmp = ImageStore.decodeScaled(context, uri, 1568)
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }
        val text = if (images.size > 1) {
            "Die Fotos zeigen zusammen EIN Rezept (z. B. mehrere Seiten). Lies es vollständig aus."
        } else {
            "Lies das Rezept auf dem Foto vollständig aus."
        }
        return ask(images, text, categories)
    }

    suspend fun recipeFromText(pageText: String, categories: List<String>): RecipeDraft =
        ask(emptyList(), "Hier ist der Text einer Webseite. Lies das Rezept daraus aus.\n\n$pageText", categories)

    private suspend fun ask(images: List<String>, text: String, categories: List<String>): RecipeDraft {
        val config = settings.aiNow()
        if (config.apiKey.isBlank()) throw IOException("Kein KI-API-Schlüssel hinterlegt (Einstellungen)")
        val model = config.effectiveModel
        if (model.isBlank()) throw IOException("Kein KI-Modell eingetragen (Einstellungen)")
        val system = systemPrompt(categories)

        val request = AiProtocol.buildRequest(config, model, system, images, text)
        val name = config.provider.label

        val responseText = withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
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
        }

        val answer = AiProtocol.extractAnswer(config.provider, responseText)

        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) throw IOException("Antwort der KI war kein Rezept")
        val obj = json.parseToJsonElement(answer.substring(start, end + 1)).jsonObject

        obj["error"]?.let { throw IOException(it.jsonPrimitive.content) }

        fun str(name: String) = SchemaRecipe.text(obj[name]).orEmpty().trim()
        return RecipeDraft(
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
            nutrition = (obj["nutrition"] as? kotlinx.serialization.json.JsonObject)?.let { n ->
                fun num(k: String) = NutritionText.value(SchemaRecipe.text(n[k]))
                num("kcal")?.let { Nutrition(it, num("protein") ?: 0.0, num("carbs") ?: 0.0, num("fat") ?: 0.0) }
            },
        )
    }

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
