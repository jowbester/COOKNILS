package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.domain.OcrRecipeParser
import de.hko.kochbuch.server.BadRequest
import de.hko.kochbuch.server.Images
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

/**
 * Importiert Rezepte von Webseiten.
 * 1. schema.org/Recipe als JSON-LD (Chefkoch und die meisten großen Seiten)
 * 2. schema.org als Microdata (itemprop=...)
 * 3. Seitentext an die KI schicken (falls API-Schlüssel hinterlegt)
 * 4. Seitentext wie einen Scan auswerten
 */
class WebImporter(
    private val http: OkHttpClient,
    private val ai: AiClient,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun import(rawUrl: String, categories: List<String>, ai: AiConfig?): RecipeInput {
        val url = normalize(rawUrl)
        val doc = try {
            fetch(url)
        } catch (e: IOException) {
            throw IOException("Seite konnte nicht geladen werden: ${e.message}")
        }
        structured(doc, url)?.let { return it }

        if (ai != null && ai.apiKey.isNotBlank()) {
            val draft = this.ai.recipeFromText(ai, pageText(doc.clone()), categories)
            return draft.copy(sourceUrl = url, imageUrl = ogImage(doc))
        }

        val parsed = OcrRecipeParser.parseText(pageText(doc.clone()))
        if (parsed.ingredients.size >= 2 && parsed.steps.isNotEmpty()) {
            val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null }
                ?: doc.selectFirst("h1")?.text()?.ifBlank { null }
                ?: parsed.title
            return parsed.toInput().copy(title = title, sourceUrl = url, imageUrl = ogImage(doc))
        }
        throw IOException(
            "Auf dieser Seite wurde kein Rezept erkannt. " +
                "Mit einem KI-API-Schlüssel (Einstellungen) kann es trotzdem ausgelesen werden.",
        )
    }

    /** Liest ein Rezept aus bereits geladenem HTML (z. B. vom Handy-Browser geschickt). */
    fun fromHtml(html: String, url: String): RecipeInput? = structured(Jsoup.parse(html, url), url)

    private fun structured(doc: Document, url: String): RecipeInput? {
        fromJsonLd(doc, url)?.let { if (it.ingredients.isNotEmpty()) return it }
        fromMicrodata(doc, url)?.let { if (it.ingredients.isNotEmpty()) return it }
        return null
    }

    private fun fetch(url: String): Document {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Images.USER_AGENT)
            .header("Accept-Language", "de-DE,de;q=0.9")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Fehler ${response.code}")
            val html = response.body?.string().orEmpty()
            return Jsoup.parse(html, response.request.url.toString())
        }
    }

    private fun fromJsonLd(doc: Document, url: String): RecipeInput? {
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

    private fun fromMicrodata(doc: Document, url: String): RecipeInput? {
        val root = doc.selectFirst("[itemtype*=schema.org/Recipe]") ?: return null
        fun prop(name: String) = root.selectFirst("[itemprop=$name]")
        fun propText(name: String) = prop(name)?.let { it.attr("content").ifBlank { it.text() } }.orEmpty().trim()

        val ingredients = root.select("[itemprop=recipeIngredient], [itemprop=ingredients]")
            .map { it.attr("content").ifBlank { it.text() }.trim() }
            .filter { it.isNotEmpty() }
        val steps = root.select("[itemprop=recipeInstructions]").flatMap { el ->
            val items = el.select("li")
            if (items.isNotEmpty()) items.map { it.text().trim() }
            else el.wholeText().split('\n').map { it.trim() }
        }.filter { it.isNotEmpty() }
        val (servings, label) = SchemaRecipe.parseYield(propText("recipeYield").ifEmpty { propText("yield") })
        return RecipeInput(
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

    companion object {
        /** Ergänzt https:// und entfernt Tracking-Parameter (utm_…) und Anker. */
        fun normalize(url: String): String {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) throw BadRequest("Bitte einen Link angeben")
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
            val uri = runCatching { URI(withScheme.replace(" ", "%20")) }.getOrElse { throw BadRequest("Ungültiger Link") }
            if (uri.host.isNullOrBlank()) throw BadRequest("Ungültiger Link")
            val query = uri.rawQuery?.split('&')
                ?.filter { it.isNotEmpty() && !URLDecoder.decode(it.substringBefore('='), "UTF-8").startsWith("utm_") }
                ?.joinToString("&")
                ?.ifEmpty { null }
            return buildString {
                append(uri.scheme).append("://").append(uri.rawAuthority)
                append(uri.rawPath.orEmpty())
                if (query != null) append('?').append(query)
            }
        }
    }
}

fun OcrRecipeParser.Result.toInput() = RecipeInput(
    title = title,
    servings = servings ?: 4,
    servingsLabel = servingsLabel,
    ingredients = ingredients,
    steps = steps,
    notes = notes,
    prepTime = prepTime,
    cookTime = cookTime,
    totalTime = totalTime,
    nutrition = nutrition,
)
