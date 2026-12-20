package de.hko.kochbuch.server

import de.hko.kochbuch.server.importer.AiClient
import de.hko.kochbuch.server.importer.Ocr
import de.hko.kochbuch.server.importer.WebImporter
import okhttp3.OkHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ImporterTest {
    private val web = WebImporter(OkHttpClient(), AiClient(OkHttpClient()))

    @Test
    fun normalizeRemovesTracking() {
        assertEquals(
            "https://www.chefkoch.de/rezepte/123456/Test.html?portionen=4",
            WebImporter.normalize("www.chefkoch.de/rezepte/123456/Test.html?utm_source=x&portionen=4#kommentare"),
        )
        assertEquals("https://example.org/r", WebImporter.normalize(" https://example.org/r?utm_medium=a "))
    }

    @Test
    fun jsonLdFromHtml() {
        val html = """
            <html><head><meta property="og:image" content="/bild.jpg">
            <script type="application/ld+json">
            {"@context":"https://schema.org","@graph":[{"@type":"Recipe","name":"Linsensuppe",
             "recipeYield":"4 Portionen","recipeIngredient":["200 g Linsen","1 Zwiebel"],
             "recipeInstructions":[{"@type":"HowToStep","text":"Kochen."}],"totalTime":"PT45M",
             "nutrition":{"calories":"320 kcal","proteinContent":"18 g"}}]}
            </script></head><body></body></html>
        """.trimIndent()
        val draft = assertNotNull(web.fromHtml(html, "https://example.org/linsen"))
        assertEquals("Linsensuppe", draft.title)
        assertEquals(listOf("200 g Linsen", "1 Zwiebel"), draft.ingredients)
        assertEquals("45 Min.", draft.totalTime)
        assertEquals("https://example.org/bild.jpg", draft.imageUrl)
        assertEquals(320.0, draft.nutrition!!.kcal, 0.01)
    }

    @Test
    fun aiAnswerParsing() {
        val draft = AiClient(OkHttpClient()).parseAnswer(
            """Hier: {"title":"Pfannkuchen","servings":2,"ingredients":["250 g Mehl"],"steps":["Rühren."],"categories":["Süßes"],"nutrition":{"kcal":"410 kcal"}}""",
        )
        assertEquals("Pfannkuchen", draft.title)
        assertEquals(2, draft.servings)
        assertEquals(listOf("Süßes"), draft.categoryNames)
        assertEquals(410.0, draft.nutrition!!.kcal, 0.01)
    }

    @Test
    fun tesseractTsvToLines() {
        val tsv = """
            level	page_num	block_num	par_num	line_num	word_num	left	top	width	height	conf	text
            1	1	0	0	0	0	0	0	1000	1000	-1
            5	1	1	1	1	1	10	10	50	20	95	Zutaten
            5	1	1	1	2	1	10	40	30	20	90	200
            5	1	1	1	2	2	45	40	10	20	90	g
            5	1	1	1	2	3	60	40	50	20	90	Mehl
            5	1	2	1	1	1	10	200	80	20	90	Zubereitung
        """.trimIndent()
        val lines = Ocr.parseTsv(tsv)
        assertEquals(listOf("Zutaten", "200 g Mehl", "Zubereitung"), lines.map { it.text })
        assertEquals(110f, lines[1].right)
        assertEquals(2, lines[2].block)
    }
}
