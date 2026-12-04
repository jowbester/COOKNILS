package de.hko.kochbuch.importer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import de.hko.kochbuch.data.AiConfig
import de.hko.kochbuch.data.AiProvider
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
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

        val request = when (config.provider) {
            AiProvider.ANTHROPIC -> anthropicRequest(config, model, system, images, text)
            AiProvider.OPENROUTER, AiProvider.OPENAI_COMPATIBLE -> openAiRequest(config, model, system, images, text)
        }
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

        val root = json.parseToJsonElement(responseText).jsonObject
        val answer = when (config.provider) {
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
                    is JsonArray -> content.joinToString("") {
                        it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
                    }
                    else -> content.toString()
                }
            }
        }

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
        )
    }

    private fun anthropicRequest(
        config: AiConfig,
        model: String,
        system: String,
        images: List<String>,
        text: String,
    ): Request {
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

    private fun openAiRequest(
        config: AiConfig,
        model: String,
        system: String,
        images: List<String>,
        text: String,
    ): Request {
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
          "categories": []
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
        - Wenn kein Rezept zu erkennen ist, antworte mit {"error": "kurze Begründung auf Deutsch"}.
    """.trimIndent()
}
