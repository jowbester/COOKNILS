package de.hko.kochbuch

import de.hko.kochbuch.domain.CategoryGuesser
import de.hko.kochbuch.ui.RecipeLinks
import de.hko.kochbuch.util.Links
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ImportTest {

    @Test
    fun extractLinkFromShareText() {
        val text = "Schau dir dieses Rezept an: Mittelalterliche Rahmfladen " +
            "https://www.chefkoch.de/rezepte/1872541304356249/Mittelalterliche-Rahmfladen.html?utm_medium=sharing&utm_source=chefkoch_android_app"
        assertEquals(
            "https://www.chefkoch.de/rezepte/1872541304356249/Mittelalterliche-Rahmfladen.html?utm_medium=sharing&utm_source=chefkoch_android_app",
            Links.extract(text),
        )
        assertEquals("www.chefkoch.de/rezepte/1", Links.extract("www.chefkoch.de/rezepte/1"))
        assertEquals(null, Links.extract("kein Link hier"))
    }

    @Test
    fun extractAllLinksFromList() {
        val text = """
            Bitte füge noch folgende Rezepte ein:
               * https://www.chefkoch.de/rezepte/305391110829449/Einfache-Kartoffelsuppe.html
               * https://www.familienkost.de/rezept_zitronenkuchen.html
               * https://www.chefkoch.de/rezepte/305391110829449/Einfache-Kartoffelsuppe.html
        """.trimIndent()
        assertEquals(
            listOf(
                "https://www.chefkoch.de/rezepte/305391110829449/Einfache-Kartoffelsuppe.html",
                "https://www.familienkost.de/rezept_zitronenkuchen.html",
            ),
            Links.extractAll(text),
        )
    }

    @Test
    fun categoryGuess() {
        val cats = listOf("Salat", "Hauptgericht", "Süßes", "Soßen")
        assertEquals(listOf("Süßes"), CategoryGuesser.guess("Der beste Käsekuchen der Welt", emptyList(), cats))
        assertEquals(listOf("Salat"), CategoryGuesser.guess("Fenchel-Gurken-Salat mit Lachs und Datteln", emptyList(), cats))
        assertEquals(listOf("Hauptgericht"), CategoryGuesser.guess("Spaghetti Bolognese", emptyList(), cats))
        assertEquals(listOf("Soßen"), CategoryGuesser.guess("Baba Ghanoush - orientalische Auberginen-Creme", emptyList(), cats))
        assertEquals(listOf("Süßes"), CategoryGuesser.guess("Bananenbrot", emptyList(), cats))
        assertEquals(listOf("Hauptgericht"), CategoryGuesser.guess("Pilzauflauf", listOf("Hauptspeise"), cats))
    }

    @Test
    fun sourceNames() {
        assertEquals("chefkoch.de", Links.sourceName("https://www.chefkoch.de/rezepte/1/x.html"))
        assertEquals("familienkost.de", Links.sourceName("www.familienkost.de/rezept_quiche.html"))
        assertEquals("Omas Backbuch", Links.sourceName("Omas Backbuch, S. 12"))
        assertEquals("Omas Backbuch", Links.sourceName("Omas Backbuch Seite 40"))
        assertEquals("Dr. Oetker Backen macht Freude", Links.sourceName("Dr. Oetker Backen macht Freude"))
        assertEquals("", Links.sourceName(null))
        assertEquals(false, Links.isWebUrl("Omas Backbuch"))
        assertEquals(true, Links.isWebUrl("chefkoch.de"))
    }

    @Test
    fun recipeLinkDetection() {
        assertEquals(true, RecipeLinks.isRecipe("https://www.chefkoch.de/rezepte/1872541304356249/Mittelalterliche-Rahmfladen.html"))
        assertEquals(true, RecipeLinks.isRecipe("https://www.familienkost.de/rezept_quiche.html"))
        assertEquals(false, RecipeLinks.isRecipe("https://www.chefkoch.de/rs/s0/kartoffelsuppe/Rezepte.html"))
        assertEquals(false, RecipeLinks.isRecipe("https://www.chefkoch.de/rezepte/"))
        assertEquals(false, RecipeLinks.isRecipe("https://www.familienkost.de/rezepte.php"))
    }
}
