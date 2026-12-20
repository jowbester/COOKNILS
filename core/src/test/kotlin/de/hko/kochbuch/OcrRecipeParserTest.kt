package de.hko.kochbuch

import de.hko.kochbuch.domain.OcrLine
import de.hko.kochbuch.domain.OcrRecipeParser
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrRecipeParserTest {

    @Test
    fun withHeaders() {
        val blocks = listOf(
            listOf("Omas Apfelkuchen"),
            listOf("Für 12 Stück"),
            listOf("Zutaten", "250 g Mehl", "125 g Butter", "1 Ei"),
            listOf("Zubereitung"),
            listOf("1. Mehl, Butter und Ei zu einem", "Teig verkneten."),
            listOf("2. Äpfel schälen und in Spalten schnei-", "den."),
        )
        val r = OcrRecipeParser.parse(blocks)
        assertEquals("Omas Apfelkuchen", r.title)
        assertEquals(12, r.servings)
        assertEquals("Stück", r.servingsLabel)
        assertEquals(listOf("250 g Mehl", "125 g Butter", "1 Ei"), r.ingredients)
        assertEquals(
            listOf("Mehl, Butter und Ei zu einem Teig verkneten.", "Äpfel schälen und in Spalten schneiden."),
            r.steps,
        )
    }

    @Test
    fun amountColumn() {
        val blocks = listOf(
            listOf("Tomatensoße"),
            listOf("Zutaten"),
            listOf("800 g", "2", "2 EL"),
            listOf("Tomaten", "Zwiebeln", "Olivenöl"),
            listOf("Zubereitung"),
            listOf("Zwiebeln anschwitzen, Tomaten dazu und einkochen lassen."),
        )
        val r = OcrRecipeParser.parse(blocks)
        assertEquals(listOf("800 g Tomaten", "2 Zwiebeln", "2 EL Olivenöl"), r.ingredients)
        assertEquals(1, r.steps.size)
    }

    @Test
    fun withoutHeaders() {
        val blocks = listOf(
            listOf("Gurkensalat"),
            listOf("1 Gurke", "100 g Joghurt", "1 TL Dill"),
            listOf("Gurke hobeln, mit Joghurt und Dill mischen und abschmecken."),
        )
        val r = OcrRecipeParser.parse(blocks)
        assertEquals("Gurkensalat", r.title)
        assertEquals(3, r.ingredients.size)
        assertEquals(1, r.steps.size)
    }

    /** Foto einer Rezeptseite mit Kreisen vor den Zutaten (Texterkennung liest sie als O, 0, ")"). */
    @Test
    fun websitePhotoWithCheckboxes() {
        val lines = listOf(
            "Zitronenkuchen",
            "Zubereitung: ca. 15 Min.",
            "Zutaten für 1 Kuchen",
            "Wir verwenden eine Kastenform",
            "mit den Maßen 25x11 cm.",
            "O 4 Eier",
            "1 Bio-Zitrone",
            "1 O220g Zucker",
            ") 120 ml Öl",
            "100 ml Mineralwasser",
            "(sprudelig)",
            "300 g VWeizenmehl",
            "O3TL Backpulver (gestrichen)",
            "Für den Guss:",
            "150 g Puderzucker",
            "O3EL Zitronensaft",
            "Auf die Einkaufsliste bei Bring!",
            "Zubereitung:",
            "Schritt 1:",
            "Gib die Eier mit dem Zucker in eine Schüssel.",
            "Reibe die Zitronenschale dazu.",
            "Schritt 2:",
            "Heize den Backofen auf 185 Grad",
            "Ober-/Unterhitze vor.",
            "Persönliche Notiz",
            "Page 1 of 1",
        )
        val r = OcrRecipeParser.parse(listOf(lines))
        assertEquals("Zitronenkuchen", r.title)
        assertEquals(1, r.servings)
        assertEquals("Kuchen", r.servingsLabel)
        assertEquals("15 Min.", r.prepTime)
        assertEquals(
            listOf(
                "4 Eier", "1 Bio-Zitrone", "220g Zucker", "120 ml Öl", "100 ml Mineralwasser (sprudelig)",
                "300 g Weizenmehl", "3TL Backpulver (gestrichen)", "Für den Guss:", "150 g Puderzucker",
                "3EL Zitronensaft",
            ),
            r.ingredients,
        )
        assertEquals(
            listOf(
                "Gib die Eier mit dem Zucker in eine Schüssel. Reibe die Zitronenschale dazu.",
                "Heize den Backofen auf 185 Grad Ober-/Unterhitze vor.",
            ),
            r.steps,
        )
        assertEquals("Wir verwenden eine Kastenform mit den Maßen 25x11 cm.", r.notes)
    }

    /** Zweispaltiges Layout: Zutaten links, Zubereitung rechts – Zuordnung über die Position. */
    @Test
    fun twoColumnsWithPositions() {
        fun l(t: String, x: Float, y: Float, b: Int) = OcrLine(t, block = b, left = x, top = y, right = x + 300, bottom = y + 20)
        val lines = listOf(
            l("Linsensuppe", 50f, 10f, 0).copy(bottom = 60f),
            l("Zutaten", 50f, 100f, 1),
            l("Zubereitung", 600f, 100f, 2),
            l("Linsen waschen und mit Wasser", 600f, 140f, 3),
            l("aufkochen.", 600f, 170f, 3),
            l("250 g Linsen", 50f, 140f, 4),
            l("1 Zwiebel", 50f, 170f, 4),
            l("Zwiebel würfeln und dazugeben.", 600f, 220f, 5),
            l("1 l Brühe", 50f, 200f, 4),
        )
        val r = OcrRecipeParser.parseLines(lines)
        assertEquals("Linsensuppe", r.title)
        assertEquals(listOf("250 g Linsen", "1 Zwiebel", "1 l Brühe"), r.ingredients)
        assertEquals(
            listOf("Linsen waschen und mit Wasser aufkochen.", "Zwiebel würfeln und dazugeben."),
            r.steps,
        )
    }

    @Test
    fun cleanLine() {
        assertEquals("4 Eier", OcrRecipeParser.cleanLine("0 4 Eier"))
        assertEquals("0,5 l Milch", OcrRecipeParser.cleanLine("0,5 l Milch"))
        assertEquals("100 g Mehl", OcrRecipeParser.cleanLine("100 g Mehl"))
        assertEquals("Salz", OcrRecipeParser.cleanLine("O Salz"))
    }
}
