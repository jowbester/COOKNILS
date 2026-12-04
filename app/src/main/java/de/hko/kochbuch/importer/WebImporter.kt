package de.hko.kochbuch.importer

import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.domain.OcrRecipeParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

/**
 * Importiert Rezepte von Webseiten.
 * 1. schema.org/Recipe als JSON-LD (Chefkoch und die meisten großen Seiten)
 * 2. schema.org als Microdata (itemprop=...)
 * 3. Notlösung: Seitentext an die KI schicken (falls API-Schlüssel hinterlegt)
 */
class WebImporter(
    private val http: OkHttpClient,
    private val ai: AiClient,
    private val browser: WebViewFetcher,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun import(rawUrl: String, categories: List<String>): RecipeDraft {
        val url = normalize(rawUrl)

        // 1. Versuch: normaler Abruf
        val direct = runCatching { withContext(Dispatchers.IO) { fetch(url) } }
        direct.getOrNull()?.let { doc -> structured(doc, url)?.let { return it } }

        // 2. Versuch: wie ein Browser laden (für Seiten, die einfache Abrufe blocken)
        val viaBrowser = runCatching {
            val html = browser.fetchHtml(url)
            if (html.isBlank()) throw IOException("Seite war leer")
            Jsoup.parse(html, url)
        }
        viaBrowser.getOrNull()?.let { doc -> structured(doc, url)?.let { return it } }

        val doc = viaBrowser.getOrNull() ?: direct.getOrNull()
            ?: throw IOException(
                "Seite konnte nicht geladen werden: " +
                    (direct.exceptionOrNull()?.message ?: viaBrowser.exceptionOrNull()?.message ?: "unbekannter Fehler"),
            )

        // 3. Versuch: Seitentext von der KI auslesen lassen
        if (ai.isConfigured()) {
            val text = pageText(doc.clone())
            val draft = ai.recipeFromText(text, categories)
            return draft.copy(sourceUrl = url, imageUrl = ogImage(doc))
        }

        // 4. Versuch (kostenlos): sichtbaren Seitentext wie einen Scan auswerten
        val parsed = OcrRecipeParser.parseText(pageText(doc.clone()))
        if (parsed.ingredients.size >= 2 && parsed.steps.isNotEmpty()) {
            val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null }
                ?: doc.selectFirst("h1")?.text()?.ifBlank { null }
                ?: parsed.title
            return parsed.toDraft().copy(title = title, sourceUrl = url, imageUrl = ogImage(doc))
        }
        throw IOException(
            "Auf dieser Seite wurde kein Rezept erkannt. " +
                "Mit einem KI-API-Schlüssel (Einstellungen) kann die App es trotzdem auslesen.",
        )
    }

    private fun structured(doc: Document, url: String): RecipeDraft? {
        fromJsonLd(doc, url)?.let { if (it.ingredients.isNotEmpty()) return it }
        fromMicrodata(doc, url)?.let { if (it.ingredients.isNotEmpty()) return it }
        return null
    }

    fun normalize(url: String): String {
        val trimmed = url.trim()
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        // Tracking-Parameter (utm_…) entfernen
        val uri = android.net.Uri.parse(withScheme)
        val keep = uri.queryParameterNames.filterNot { it.startsWith("utm_") }
        val builder = uri.buildUpon().clearQuery()
        keep.forEach { name -> uri.getQueryParameters(name).forEach { builder.appendQueryParameter(name, it) } }
        return builder.build().toString()
    }

    private fun fetch(url: String): Document {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ImageStore.USER_AGENT)
            .header("Accept-Language", "de-DE,de;q=0.9")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Seite konnte nicht geladen werden (${response.code})")
            val html = response.body?.string().orEmpty()
            return Jsoup.parse(html, response.request.url.toString())
        }
    }

    private fun fromJsonLd(doc: Document, url: String): RecipeDraft? {
        for (script in doc.select("script[type=application/ld+json]")) {
            val data = script.data().trim()
            if (data.isEmpty()) continue
            val element = runCatching { json.parseToJsonElement(data) }.getOrNull() ?: continue
            val recipe = SchemaRecipe.findRecipe(element) ?: continue
            return SchemaRecipe.toDraft(recipe, url).let {
                if (it.imageUrl == null) it.copy(imageUrl = ogImage(doc)) else it
            }
        }
        return null
    }

    private fun fromMicrodata(doc: Document, url: String): RecipeDraft? {
        val root = doc.selectFirst("[itemtype*=schema.org/Recipe]") ?: return null
        fun prop(name: String) = root.selectFirst("[itemprop=$name]")
        fun propText(name: String) = prop(name)?.let { it.attr("content").ifBlank { it.text() } }.orEmpty().trim()

        val ingredients = root.select("[itemprop=recipeIngredient], [itemprop=ingredients]")
            .map { it.attr("content").ifBlank { it.text() }.trim() }
            .filter { it.isNotEmpty() }
        val stepElements = root.select("[itemprop=recipeInstructions]")
        val steps = stepElements.flatMap { el ->
            val items = el.select("li")
            if (items.isNotEmpty()) items.map { it.text().trim() }
            else el.wholeText().split('\n').map { it.trim() }
        }.filter { it.isNotEmpty() }
        val (servings, label) = SchemaRecipe.parseYield(propText("recipeYield").ifEmpty { propText("yield") })
        return RecipeDraft(
            title = propText("name").ifEmpty { doc.title() },
            description = propText("description"),
            servings = servings ?: 4,
            servingsLabel = label,
            prepTime = SchemaRecipe.duration(prop("prepTime")?.attr("content")?.ifBlank { null } ?: propText("prepTime")),
            cookTime = SchemaRecipe.duration(prop("cookTime")?.attr("content")?.ifBlank { null } ?: propText("cookTime")),
            totalTime = SchemaRecipe.duration(prop("totalTime")?.attr("content")?.ifBlank { null } ?: propText("totalTime")),
            ingredients = ingredients,
            steps = steps,
            sourceUrl = url,
            imageUrl = prop("image")?.let { it.attr("abs:src").ifBlank { it.attr("abs:content") } }
                ?.ifBlank { null } ?: ogImage(doc),
        )
    }

    private fun ogImage(doc: Document) =
        doc.selectFirst("meta[property=og:image]")?.attr("abs:content")?.ifBlank { null }

    /** Sichtbarer Text der Seite, Absätze durch Leerzeilen getrennt. */
    private fun pageText(doc: Document): String {
        doc.select("script, style, nav, footer, header, aside, form, iframe, noscript, button, svg").remove()
        val main = doc.selectFirst("main, article, [role=main]") ?: doc.body()
        main.select("br").after("\u2028")
        main.select("li, tr, dd, dt").before("\u2028")
        main.select("p, h1, h2, h3, h4, h5, h6, ul, ol, table, section, div").before("\u2029").after("\u2029")
        val text = main.text()
            .replace(Regex("\\s*\u2029[\\s\u2029\u2028]*"), "\n\n")
            .replace(Regex("\\s*\u2028\\s*"), "\n")
        return (doc.title() + "\n\n" + text).take(40_000)
    }
}
