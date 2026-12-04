package de.hko.kochbuch.importer

import de.hko.kochbuch.data.AiConfig
import de.hko.kochbuch.data.AiProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Anfrage- und Antwortformat der KI-Anbieter (Anthropic Messages API bzw. OpenAI Chat Completions). */
internal object AiProtocol {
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
                    is JsonArray -> content.joinToString("") {
                        it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
                    }
                    else -> content.toString()
                }
            }
        }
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
}
