package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.domain.FoodSearch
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
    private val searchCache = object : LinkedHashMap<String, Pair<Long, List<Food>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Food>>>?) =
            size > 30
    }

    /**
     * Sucht Produkte. Zuerst über die neue Suche von Open Food Facts (sortiert nach Passung des Namens,
     * nur Produkte mit Nährwerten), bei keinem Treffer über die alte Suche (findet auch Marken).
     * Die Treffer werden danach nach Namensnähe und Beliebtheit sortiert.
     */
    fun search(query: String): List<Food> {
        val key = query.trim().lowercase()
        synchronized(searchCache) {
            searchCache[key]?.let { (time, results) ->
                if (System.currentTimeMillis() - time < CACHE_MILLIS) return results
            }
        }
        val clean = OffParser.cleanQuery(query)
        if (clean.isEmpty()) return emptyList()
        val primary = runCatching { searchNew(clean) }
        var hits = primary.getOrNull().orEmpty()
        if (hits.isEmpty()) {
            // Alte Suche; schlägt auch sie fehl, zählt der Fehler der neuen
            hits = runCatching { searchLegacy(clean) }.getOrElse { e -> throw primary.exceptionOrNull() ?: e }
        }
        val results = OffParser.rank(query, hits).take(MAX_RESULTS)
        synchronized(searchCache) { searchCache[key] = System.currentTimeMillis() to results }
        return results
    }

    private fun searchNew(clean: String): List<OffParser.Hit> {
        val url = "https://search.openfoodfacts.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", "$clean nutriments.energy-kcal_100g:>0")
            .addQueryParameter("langs", "de")
            .addQueryParameter("page_size", "50")
            .addQueryParameter("fields", "$FIELDS,unique_scans_n")
            .build()
        val root = get(url.toString()) ?: return emptyList()
        return OffParser.searchHits(root)
    }

    private fun searchLegacy(clean: String): List<OffParser.Hit> {
        val url = "https://de.openfoodfacts.org/cgi/search.pl".toHttpUrl().newBuilder()
            .addQueryParameter("search_terms", clean)
            .addQueryParameter("search_simple", "1")
            .addQueryParameter("action", "process")
            .addQueryParameter("json", "1")
            .addQueryParameter("page_size", "50")
            .addQueryParameter("lc", "de")
            .addQueryParameter("sort_by", "unique_scans_n")
            .addQueryParameter("fields", "$FIELDS,unique_scans_n")
            .build()
        val root = get(url.toString()) ?: throw IOException("Open Food Facts hat nicht geantwortet")
        return OffParser.searchHits(root)
    }

    /** Produkt per Barcode, null wenn unbekannt. */
    fun byBarcode(code: String): Food? {
        val clean = code.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val root = get("https://world.openfoodfacts.org/api/v2/product/$clean?lc=de&fields=$FIELDS")
            ?: return null
        return OffParser.productResponse(root)
    }

    /** Ausführliche Angaben per Barcode, null wenn unbekannt. */
    fun details(code: String): FoodDetails? {
        val clean = code.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        val root = get("https://world.openfoodfacts.org/api/v2/product/$clean?lc=de&fields=$DETAIL_FIELDS")
            ?: return null
        return OffParser.detailsResponse(root)
    }

    /** Fragt an; bei „zu viele Anfragen“/„überlastet“ wird einmal nach kurzer Pause wiederholt. */
    private fun get(url: String): JsonObject? {
        val first = fetch(url)
        if (first !is Busy) return (first as Ok).json
        // Retry-After beachten, aber nicht ewig warten
        Thread.sleep((first.retryAfterSeconds ?: 3L).coerceIn(2L, 8L) * 1000)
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
        private const val MAX_RESULTS = 30
        private const val FIELDS =
            "code,product_name,product_name_de,generic_name_de,brands,nutriments,serving_quantity,nutriscore_grade,nova_group"
        private const val DETAIL_FIELDS = FIELDS +
            ",ingredients_text_de,ingredients_text,allergens_tags,traces_tags,additives_tags,labels_tags," +
            "quantity,image_front_url,image_front_small_url,nutrient_levels"
        val USER_AGENT = "Kochbuch-Server/${OpenFoodFacts::class.java.`package`?.implementationVersion ?: "dev"} (https://github.com/jowbester/cooknils)"
    }
}

/** Liest Antworten von Open Food Facts (testbar ohne Netz). */
object OffParser {

    /** Ein Suchtreffer mit der Zahl der Personen, die ihn gescannt haben (Beliebtheit). */
    data class Hit(val food: Food, val scans: Int)

    fun searchResults(root: JsonObject): List<Food> = searchHits(root).map { it.food }

    /** Treffer der alten („products“) und der neuen Suche („hits“), ohne Produkte ohne Energieangabe. */
    fun searchHits(root: JsonObject): List<Hit> =
        ((root["products"] ?: root["hits"]) as? JsonArray).orEmpty()
            .mapNotNull { el ->
                val p = el as? JsonObject ?: return@mapNotNull null
                product(p)?.let { Hit(it, num(p["unique_scans_n"])?.toInt() ?: 0) }
            }
            .distinctBy { it.food.barcode ?: it.food.name }

    /** Suchbegriff ohne Zeichen, die die Suchsprache von Open Food Facts als Befehle liest. */
    fun cleanQuery(query: String): String =
        query.replace(Regex("[^\\p{L}\\p{N}'.]+"), " ").trim().replace(Regex("\\s+"), " ").take(100)

    /**
     * Sortiert nach Passung des Namens (bzw. der Marke) zur Suche, bei gleicher Passung die beliebteren zuerst.
     * Treffer, deren Name gar nicht passt (z. B. nur über die Kategorie gefunden), kommen ans Ende.
     */
    fun rank(query: String, hits: List<Hit>): List<Food> {
        val q = FoodSearch.Query(query)
        return hits
            .map { h -> h to FoodSearch.rank(q, h.food.name, h.food.brand) }
            .sortedWith(
                compareBy<Pair<Hit, FoodSearch.Rank?>> { it.second?.base ?: 99 }
                    .thenByDescending { it.first.scans }
                    .thenBy(nullsLast()) { it.second },
            )
            .map { it.first.food }
    }

    fun productResponse(root: JsonObject): Food? {
        val status = (root["status"] as? JsonPrimitive)?.intOrNull
        if (status == 0) return null
        return (root["product"] as? JsonObject)?.let(::product)
    }

    /** Ein Produkt oder null, wenn Name oder Energie fehlen. */
    fun product(p: JsonObject): Food? {
        val name = listOf("product_name_de", "product_name", "generic_name_de")
            .firstNotNullOfOrNull { str(p[it])?.trim()?.ifEmpty { null } } ?: return null
        val n = p["nutriments"] as? JsonObject ?: return null
        val kcal = num(n["energy-kcal_100g"])
            ?: num(n["energy_100g"])?.let { it / 4.184 } // energy_100g ist in kJ
            ?: return null
        val brand = brand(p["brands"])
        return Food(
            name = name,
            brand = brand,
            barcode = str(p["code"])?.trim()?.ifEmpty { null },
            source = Food.SOURCE_OFF,
            kcal100 = kcal,
            protein100 = num(n["proteins_100g"]) ?: 0.0,
            carbs100 = num(n["carbohydrates_100g"]) ?: 0.0,
            fat100 = num(n["fat_100g"]) ?: 0.0,
            servingGrams = num(p["serving_quantity"])?.takeIf { it > 0 },
            extra100 = NutritionExtra.orNull(
                NutritionExtra(
                    saturatedFat = num(n["saturated-fat_100g"]),
                    monounsaturatedFat = num(n["monounsaturated-fat_100g"]),
                    polyunsaturatedFat = num(n["polyunsaturated-fat_100g"]),
                    sugar = num(n["sugars_100g"]),
                    fiber = num(n["fiber_100g"]),
                    salt = num(n["salt_100g"]) ?: num(n["sodium_100g"])?.let { it * 2.5 },
                ),
            ),
            nutriScore = str(p["nutriscore_grade"])?.trim()?.lowercase()?.takeIf { it in setOf("a", "b", "c", "d", "e") },
            nova = num(p["nova_group"])?.toInt()?.takeIf { it in 1..4 },
        )
    }

    /** Erste Marke: "Alpro, Danone" (alte Suche) oder ["xx:alpro"] (neue Suche) -> "Alpro". */
    fun brand(e: JsonElement?): String {
        val first = when (e) {
            is JsonArray -> e.firstNotNullOfOrNull { str(it)?.trim()?.ifEmpty { null } }
            else -> str(e)?.split(',')?.firstOrNull()
        }?.trim().orEmpty()
        if (first.length > 3 && first[2] == ':') {
            // Schlagwort: "xx:rewe-bio" -> "Rewe Bio", "xx:Kölln" -> "Kölln"
            val name = first.substring(3).trim()
            val slug = name.none { it.isWhitespace() || it.isUpperCase() } && name.contains('-')
            return if (slug) {
                name.split('-').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            } else {
                name.replaceFirstChar { it.uppercase() }
            }
        }
        return first
    }

    fun detailsResponse(root: JsonObject): FoodDetails? {
        val status = (root["status"] as? JsonPrimitive)?.intOrNull
        if (status == 0) return null
        return (root["product"] as? JsonObject)?.let(::details)
    }

    /** Ausführliche Angaben; null, wenn das Produkt nicht lesbar ist. */
    fun details(p: JsonObject): FoodDetails? {
        val food = product(p) ?: return null
        val ingredients = listOf("ingredients_text_de", "ingredients_text")
            .firstNotNullOfOrNull { str(p[it])?.trim()?.ifEmpty { null } }
            // Allergene sind bei Open Food Facts mit _Unterstrichen_ markiert
            ?.replace("_", "")
            ?.replace(Regex("\\s+"), " ")
        val levels = (p["nutrient_levels"] as? JsonObject).orEmpty()
            .mapNotNull { (k, v) -> str(v)?.takeIf { it in setOf("low", "moderate", "high") }?.let { k to it } }
            .toMap()
        return FoodDetails(
            food = food,
            ingredients = ingredients,
            allergens = tags(p["allergens_tags"]).map(::allergenName).distinct(),
            traces = tags(p["traces_tags"]).map(::allergenName).distinct(),
            additives = tags(p["additives_tags"]).map(::additiveName).distinct(),
            labels = tags(p["labels_tags"]).mapNotNull(::labelName).distinct(),
            quantity = str(p["quantity"])?.trim()?.ifEmpty { null },
            imageUrl = listOf("image_front_url", "image_front_small_url")
                .firstNotNullOfOrNull { str(p[it])?.trim()?.takeIf { u -> u.startsWith("https://") } },
            nutrientLevels = levels,
            url = food.barcode?.let { "https://de.openfoodfacts.org/produkt/$it" },
        )
    }

    private fun tags(e: JsonElement?): List<String> =
        (e as? JsonArray).orEmpty().mapNotNull { str(it)?.trim()?.ifEmpty { null } }

    /** "en:milk" → "Milch"; unbekannte Angaben lesbar machen. */
    fun allergenName(tag: String): String = ALLERGENS[tag.substringAfter(':')] ?: readable(tag)

    /** "en:e330" → "E330", mit Namen, wenn bekannt. */
    fun additiveName(tag: String): String {
        val code = tag.substringAfter(':')
        val e = if (code.matches(Regex("e\\d+[a-z]*"))) "E" + code.drop(1) else readable(tag)
        return ADDITIVES[code.substringBefore('i')]?.let { "$e $it" } ?: e
    }

    /** Nur bekannte oder deutsche Siegel; sonst wird es schnell unübersichtlich. */
    fun labelName(tag: String): String? = LABELS[tag.substringAfter(':')]
        ?: if (tag.startsWith("de:")) readable(tag) else null

    private fun readable(tag: String) =
        tag.substringAfter(':').replace('-', ' ').replaceFirstChar { it.uppercase() }

    private val ALLERGENS = mapOf(
        "gluten" to "Gluten",
        "crustaceans" to "Krebstiere",
        "eggs" to "Eier",
        "fish" to "Fisch",
        "peanuts" to "Erdnüsse",
        "soybeans" to "Soja",
        "milk" to "Milch",
        "nuts" to "Schalenfrüchte (Nüsse)",
        "celery" to "Sellerie",
        "mustard" to "Senf",
        "sesame-seeds" to "Sesam",
        "sulphur-dioxide-and-sulphites" to "Schwefeldioxid/Sulfite",
        "lupin" to "Lupinen",
        "molluscs" to "Weichtiere",
    )

    private val LABELS = mapOf(
        "organic" to "Bio",
        "eu-organic" to "EU-Bio",
        "vegan" to "Vegan",
        "vegetarian" to "Vegetarisch",
        "no-gluten" to "Glutenfrei",
        "gluten-free" to "Glutenfrei",
        "no-lactose" to "Laktosefrei",
        "lactose-free" to "Laktosefrei",
        "fair-trade" to "Fairtrade",
        "fairtrade-international" to "Fairtrade",
        "no-gmos" to "Ohne Gentechnik",
        "ohne-gentechnik" to "Ohne Gentechnik",
        "no-added-sugar" to "Ohne Zuckerzusatz",
        "palm-oil-free" to "Ohne Palmöl",
        "no-palm-oil" to "Ohne Palmöl",
        "msc" to "MSC",
        "rainforest-alliance" to "Rainforest Alliance",
    )

    /** Häufige Zusatzstoffe mit deutschem Namen. */
    private val ADDITIVES = mapOf(
        "e100" to "Kurkumin", "e101" to "Riboflavin", "e120" to "Karmin", "e129" to "Allurarot",
        "e133" to "Brillantblau", "e140" to "Chlorophyll", "e150a" to "Zuckerkulör", "e150c" to "Ammoniak-Zuckerkulör",
        "e150d" to "Ammoniumsulfit-Zuckerkulör", "e160a" to "Carotin", "e160c" to "Paprikaextrakt", "e162" to "Rote-Bete-Rot",
        "e170" to "Calciumcarbonat", "e171" to "Titandioxid", "e200" to "Sorbinsäure", "e202" to "Kaliumsorbat",
        "e211" to "Natriumbenzoat", "e220" to "Schwefeldioxid", "e223" to "Natriummetabisulfit", "e250" to "Natriumnitrit",
        "e252" to "Kaliumnitrat", "e260" to "Essigsäure", "e270" to "Milchsäure", "e290" to "Kohlendioxid",
        "e296" to "Äpfelsäure", "e300" to "Ascorbinsäure", "e301" to "Natriumascorbat", "e306" to "Tocopherole",
        "e322" to "Lecithine", "e325" to "Natriumlactat", "e330" to "Citronensäure", "e331" to "Natriumcitrate",
        "e332" to "Kaliumcitrate", "e333" to "Calciumcitrate", "e334" to "Weinsäure", "e338" to "Phosphorsäure",
        "e339" to "Natriumphosphate", "e340" to "Kaliumphosphate", "e341" to "Calciumphosphate", "e392" to "Rosmarinextrakt",
        "e401" to "Natriumalginat", "e406" to "Agar-Agar", "e407" to "Carrageen", "e410" to "Johannisbrotkernmehl",
        "e412" to "Guarkernmehl", "e414" to "Gummi arabicum", "e415" to "Xanthan", "e418" to "Gellan",
        "e420" to "Sorbit", "e422" to "Glycerin", "e440" to "Pektine", "e450" to "Diphosphate",
        "e451" to "Triphosphate", "e452" to "Polyphosphate", "e460" to "Cellulose", "e461" to "Methylcellulose",
        "e466" to "Carboxymethylcellulose", "e471" to "Mono- und Diglyceride von Speisefettsäuren",
        "e472e" to "Mono- und Diacetylweinsäureester", "e476" to "Polyglycerin-Polyricinoleat", "e481" to "Natriumstearoyllactylat",
        "e500" to "Natriumcarbonate", "e501" to "Kaliumcarbonate", "e503" to "Ammoniumcarbonate", "e508" to "Kaliumchlorid",
        "e509" to "Calciumchlorid", "e516" to "Calciumsulfat", "e551" to "Siliciumdioxid", "e575" to "Glucono-delta-Lacton",
        "e621" to "Mononatriumglutamat", "e627" to "Dinatriumguanylat", "e631" to "Dinatriuminosinat",
        "e635" to "Dinatrium-5'-ribonucleotid", "e900" to "Dimethylpolysiloxan", "e903" to "Carnaubawachs",
        "e904" to "Schellack", "e950" to "Acesulfam K", "e951" to "Aspartam", "e952" to "Cyclamat",
        "e954" to "Saccharin", "e955" to "Sucralose", "e960" to "Steviolglycoside", "e965" to "Maltit",
        "e967" to "Xylit", "e968" to "Erythrit", "e1422" to "Acetyliertes Distärkeadipat", "e1442" to "Hydroxypropyldistärkephosphat",
    )

    private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull

    private fun num(e: JsonElement?): Double? {
        val prim = e as? JsonPrimitive ?: return null
        return prim.doubleOrNull ?: prim.contentOrNull?.replace(',', '.')?.toDoubleOrNull()
    }
}
