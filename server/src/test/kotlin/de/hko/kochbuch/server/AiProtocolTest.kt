package de.hko.kochbuch.server

import de.hko.kochbuch.server.importer.AiClient
import de.hko.kochbuch.server.importer.AiConfig
import de.hko.kochbuch.server.importer.AiProtocol
import de.hko.kochbuch.server.importer.AiProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AiProtocolTest {

    private fun body(request: Request): JsonObject {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        return Json.parseToJsonElement(buffer.readUtf8()).jsonObject
    }

    @Test
    fun providerFromIdFallsBackToAnthropic() {
        assertEquals(AiProvider.OPENROUTER, AiProvider.fromId("openrouter"))
        assertEquals(AiProvider.OPENAI_COMPATIBLE, AiProvider.fromId("openai"))
        // Alte Installationen haben noch keinen Anbieter gespeichert
        assertEquals(AiProvider.ANTHROPIC, AiProvider.fromId(null))
        assertEquals(AiProvider.ANTHROPIC, AiProvider.fromId("gibtsnicht"))
    }

    @Test
    fun configDefaults() {
        val c = AiConfig(AiProvider.OPENROUTER, "k", "", "")
        assertEquals(AiProvider.OPENROUTER.defaultModel, c.effectiveModel)
        assertEquals("https://openrouter.ai/api/v1", c.effectiveBaseUrl)
        val custom = AiConfig(AiProvider.OPENAI_COMPATIBLE, "k", "llama3", "http://192.168.0.5:11434/v1/")
        assertEquals("http://192.168.0.5:11434/v1", custom.effectiveBaseUrl)
        assertEquals("llama3", custom.effectiveModel)
    }

    @Test
    fun anthropicRequest() {
        val config = AiConfig(AiProvider.ANTHROPIC, "sk-ant-x", "claude-sonnet-5-5", "")
        val request = AiProtocol.buildRequest(config, config.effectiveModel, "SYS", listOf("AAAA"), "Lies das")
        assertEquals("https://api.anthropic.com/v1/messages", request.url.toString())
        assertEquals("sk-ant-x", request.header("x-api-key"))
        assertNull(request.header("Authorization"))
        val json = body(request)
        assertEquals("SYS", json["system"]!!.jsonPrimitive.content)
        assertEquals(8000, json["max_tokens"]!!.jsonPrimitive.int)
        val content = json["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("image", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("AAAA", content[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals("Lies das", content[1].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun openRouterRequest() {
        val config = AiConfig(AiProvider.OPENROUTER, "sk-or-x", "google/gemini-2.5-flash", "")
        val request = AiProtocol.buildRequest(config, config.effectiveModel, "SYS", listOf("AAAA"), "Lies das")
        assertEquals("https://openrouter.ai/api/v1/chat/completions", request.url.toString())
        assertEquals("Bearer sk-or-x", request.header("Authorization"))
        assertEquals("Kochbuch", request.header("X-Title"))
        val json = body(request)
        assertEquals("google/gemini-2.5-flash", json["model"]!!.jsonPrimitive.content)
        assertEquals(8000, json["max_tokens"]!!.jsonPrimitive.int)
        val messages = json["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("SYS", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        val content = messages[1].jsonObject["content"]!!.jsonArray
        assertEquals("image_url", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,AAAA",
            content[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
        )
        assertEquals("text", content[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun openAiUsesMaxCompletionTokens() {
        val official = AiConfig(AiProvider.OPENAI_COMPATIBLE, "sk-x", "gpt-5-mini", "")
        val json = body(AiProtocol.buildRequest(official, "gpt-5-mini", "S", emptyList(), "T"))
        assertTrue(json.containsKey("max_completion_tokens"))
        assertFalse(json.containsKey("max_tokens"))
        assertNull(AiProtocol.buildRequest(official, "gpt-5-mini", "S", emptyList(), "T").header("X-Title"))

        val local = AiConfig(AiProvider.OPENAI_COMPATIBLE, "x", "llama3", "http://localhost:11434/v1")
        val request = AiProtocol.buildRequest(local, "llama3", "S", emptyList(), "T")
        assertEquals("http://localhost:11434/v1/chat/completions", request.url.toString())
        assertTrue(body(request).containsKey("max_tokens"))
    }

    @Test
    fun extractAnthropicAnswer() {
        val response = """{"content":[{"type":"thinking","thinking":"hmm"},{"type":"text","text":"{\"title\":"},{"type":"text","text":"\"A\"}"}]}"""
        assertEquals("{\"title\":\"A\"}", AiProtocol.extractAnswer(AiProvider.ANTHROPIC, response))
    }

    @Test
    fun extractOpenAiAnswer() {
        val plain = """{"choices":[{"message":{"role":"assistant","content":"{\"title\":\"B\"}"}}]}"""
        assertEquals("{\"title\":\"B\"}", AiProtocol.extractAnswer(AiProvider.OPENROUTER, plain))
        val parts = """{"choices":[{"message":{"content":[{"type":"text","text":"{\"a\":"},{"type":"text","text":"1}"}]}}]}"""
        assertEquals("{\"a\":1}", AiProtocol.extractAnswer(AiProvider.OPENAI_COMPATIBLE, parts))
        val empty = """{"choices":[{"message":{"content":null}}]}"""
        assertEquals("", AiProtocol.extractAnswer(AiProvider.OPENROUTER, empty))
    }

    @Test(expected = IOException::class)
    fun openRouterErrorInSuccessfulResponse() {
        // OpenRouter meldet manche Fehler mit HTTP 200 und einem "error"-Objekt
        AiProtocol.extractAnswer(AiProvider.OPENROUTER, """{"error":{"message":"Provider returned error","code":502}}""")
    }

    @Test
    fun parseFoodFromAiAnswer() {
        val answer = """
            Hier das Ergebnis:
            {"name":"Schoko-Müsli","brand":"Beispiel","quantity":"500 g","servingGrams":"40 g","barcode":"4000-0000-00002",
             "per100":{"kcal":null,"kj":"1757","protein":9,"carbs":62,"sugar":"24,0","fat":14,"saturatedFat":5.5,
                       "monounsaturatedFat":null,"fiber":7.1,"salt":"<0,1"},
             "ingredients":"Hafer, Zucker, Milchpulver","allergens":["Gluten","Milch","Milch"],"traces":[],
             "additives":["E322 Lecithine"],"labels":"Vegetarisch","nutriScore":"D","nova":4}
        """.trimIndent()
        val d = AiClient(okhttp3.OkHttpClient()).parseFood(answer)
        val f = d.food
        assertEquals("Schoko-Müsli", f.name)
        assertEquals("custom", f.source)
        assertEquals("4000000000002", f.barcode)
        assertEquals(420.0, f.kcal100, 0.5)
        assertEquals(40.0, f.servingGrams!!, 0.01)
        assertEquals(24.0, f.extra100!!.sugar!!, 0.01)
        assertEquals(0.1, f.extra100!!.salt!!, 0.001)
        assertNull(f.extra100!!.monounsaturatedFat)
        assertEquals("d", f.nutriScore)
        assertEquals(4, f.nova)
        assertTrue(d.novaEstimated)
        assertEquals(listOf("Gluten", "Milch"), d.allergens)
        assertEquals(listOf("Vegetarisch"), d.labels)
        assertEquals("500 g", d.quantity)
    }

    @Test
    fun parseFoodErrors() {
        val ai = AiClient(okhttp3.OkHttpClient())
        val noTable = runCatching { ai.parseFood("""{"name":"Etwas","per100":{}}""") }.exceptionOrNull()
        assertTrue(noTable is IOException && noTable.message!!.contains("Nährwert"))
        val error = runCatching { ai.parseFood("""{"error":"Kein Lebensmittel zu sehen"}""") }.exceptionOrNull()
        assertEquals("Kein Lebensmittel zu sehen", error?.message)
    }
}
