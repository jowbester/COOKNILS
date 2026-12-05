package de.hko.kochbuch.importer

import de.hko.kochbuch.BuildConfig
import de.hko.kochbuch.data.FoodEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Zugriff auf die freie Lebensmitteldatenbank Open Food Facts (https://openfoodfacts.org).
 * Kein Konto nötig. Laut Nutzungsbedingungen soll sich die App per User-Agent zu erkennen geben.
 */
class OpenFoodFacts(private val http: OkHttpClient) {

    /** Zuletzt gesuchte Begriffe, damit gleiche Suchen keine neue Anfrage auslösen. */
    private val searchCache = object : LinkedHashMap<String, Pair<Long, List<FoodEntity>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<FoodEntity>>>?) =
            size > 30
    }

    suspend fun search(query: String): List<FoodEntity> = withContext(Dispatchers.IO) {
        val key = query.trim().lowercase()
        synchronized(searchCache) {
            searchCache[key]?.let { (time, results) ->
                if (System.currentTimeMillis() - time < CACHE_MILLIS) return@withContext results
            }
        }
        val url = "https://de.openfoodfacts.org/cgi/search.pl".toHttpUrl().newBuilder()
            .addQueryParameter("search_terms", query.trim())
            .addQueryParameter("search_simple", "1")
            .addQueryParameter("action", "process")
            .addQueryParameter("json", "1")
            .addQueryParameter("page_size", "25")
            .addQueryParameter("lc", "de")
            .addQueryParameter("sort_by", "unique_scans_n")
            .addQueryParameter("fields", FIELDS)
            .build()
        val root = get(url.toString()) ?: throw IOException("Open Food Facts hat nicht geantwortet")
        val results = OffParser.searchResults(root)
        synchronized(searchCache) { searchCache[key] = System.currentTimeMillis() to results }
        results
    }

    /** Produkt per Barcode, null wenn unbekannt. */
    suspend fun byBarcode(code: String): FoodEntity? = withContext(Dispatchers.IO) {
        val clean = code.filter { it.isDigit() }
        if (clean.isEmpty()) return@withContext null
        val root = get("https://world.openfoodfacts.org/api/v2/product/$clean?lc=de&fields=$FIELDS")
            ?: return@withContext null
        OffParser.productResponse(root)
    }

    /** Fragt an; bei „zu viele Anfragen“/„überlastet“ wird einmal nach kurzer Pause wiederholt. */
    private suspend fun get(url: String): JsonObject? {
        val first = fetch(url)
        if (first !is Busy) return (first as Ok).json
        // Retry-After beachten, aber nicht ewig warten
        delay((first.retryAfterSeconds ?: 3L).coerceIn(2L, 8L) * 1000)
        return when (val second = fetch(url)) {
            is Ok -> second.json
            is Busy -> throw IOException(
                if (second.code == 429) {
                    "Zu viele Suchen in kurzer Zeit – Open Food Facts erlaubt nur wenige pro Minute. Bitte etwa eine Minute warten."
                } else {
                    "Open Food Facts ist gerade überlastet (Problem auf deren Seite) – bitte später nochmal versuchen."
                },
            )
        }
    }

    private sealed interface FetchResult
    private class Ok(val json: JsonObject?) : FetchResult
    private class Busy(val code: Int, val retryAfterSeconds: Long?) : FetchResult

    private fun fetch(url: String): FetchResult {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return Ok(null)
            if (response.code == 429 || response.code == 503 || response.code == 502 || response.code == 504) {
                return Busy(response.code, response.header("Retry-After")?.trim()?.toLongOrNull())
            }
            if (!response.isSuccessful) throw IOException("Open Food Facts: Fehler ${response.code}")
            val body = response.body?.string().orEmpty()
            return Ok(
                runCatching { json.parseToJsonElement(body).jsonObject }
                    .getOrElse { throw IOException("Open Food Facts: unerwartete Antwort") },
            )
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private const val CACHE_MILLIS = 30 * 60 * 1000L
        private const val FIELDS =
            "code,product_name,product_name_de,generic_name_de,brands,nutriments,serving_quantity"
        val USER_AGENT = "Kochbuch-Android/${BuildConfig.VERSION_NAME} (https://github.com/jowbester/cooknils)"
    }
}

/** Liest Antworten von Open Food Facts (testbar ohne Netz). */
object OffParser {

    fun searchResults(root: JsonObject): List<FoodEntity> =
        (root["products"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::product) }
            .distinctBy { it.barcode ?: it.name }

    fun productResponse(root: JsonObject): FoodEntity? {
        val status = (root["status"] as? JsonPrimitive)?.intOrNull
        if (status == 0) return null
        return (root["product"] as? JsonObject)?.let(::product)
    }

    /** Ein Produkt oder null, wenn Name oder Energie fehlen. */
    fun product(p: JsonObject): FoodEntity? {
        val name = listOf("product_name_de", "product_name", "generic_name_de")
            .firstNotNullOfOrNull { str(p[it])?.trim()?.ifEmpty { null } } ?: return null
        val n = p["nutriments"] as? JsonObject ?: return null
        val kcal = num(n["energy-kcal_100g"])
            ?: num(n["energy_100g"])?.let { it / 4.184 } // energy_100g ist in kJ
            ?: return null
        val brand = str(p["brands"]).orEmpty().split(',').firstOrNull()?.trim().orEmpty()
        return FoodEntity(
            name = name,
            brand = brand,
            barcode = str(p["code"])?.trim()?.ifEmpty { null },
            source = FoodEntity.SOURCE_OFF,
            kcal100 = kcal,
            protein100 = num(n["proteins_100g"]) ?: 0.0,
            carbs100 = num(n["carbohydrates_100g"]) ?: 0.0,
            fat100 = num(n["fat_100g"]) ?: 0.0,
            servingGrams = num(p["serving_quantity"])?.takeIf { it > 0 },
        )
    }

    private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull

    private fun num(e: JsonElement?): Double? {
        val prim = e as? JsonPrimitive ?: return null
        return prim.doubleOrNull ?: prim.contentOrNull?.replace(',', '.')?.toDoubleOrNull()
    }
}
