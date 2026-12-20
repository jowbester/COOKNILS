package de.hko.kochbuch

import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.NutritionText
import de.hko.kochbuch.domain.OcrRecipeParser
import de.hko.kochbuch.domain.RecipeNutritionCalc
import de.hko.kochbuch.domain.formatNumber
import de.hko.kochbuch.domain.parseDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionTest {

    private fun assertNutrition(expected: Nutrition, actual: Nutrition?) {
        assertNotNull(actual)
        assertEquals(expected.kcal, actual!!.kcal, 0.1)
        assertEquals(expected.protein, actual.protein, 0.1)
        assertEquals(expected.carbs, actual.carbs, 0.1)
        assertEquals(expected.fat, actual.fat, 0.1)
    }

    @Test
    fun cookbookShortForm() {
        assertNutrition(
            Nutrition(450.0, 20.0, 50.0, 15.0),
            NutritionText.find("Pro Portion: 450 kcal, 20 g E, 15 g F, 50 g KH"),
        )
    }

    @Test
    fun longFormWithColonsAndDecimals() {
        val text = """
            Nährwerte pro Portion
            Kalorien: 601
            Eiweiß: 25,73 g
            Fett: 32,1 g
            Kohlenhydrate: 48 g
        """.trimIndent()
        assertNutrition(Nutrition(601.0, 25.73, 48.0, 32.1), NutritionText.find(text))
    }

    @Test
    fun kilojouleIsConverted() {
        val n = NutritionText.find("Brennwert 1883 kJ, Eiweiß 10 g")
        assertEquals(450.0, n!!.kcal, 1.0)
        // kcal hat Vorrang vor kJ
        assertEquals(450.0, NutritionText.find("1883 kJ / 450 kcal")!!.kcal, 0.1)
    }

    @Test
    fun noNutritionInPlainRecipe() {
        assertNull(NutritionText.find("200 g Mehl\n2 EL Fett\nalles verrühren"))
    }

    @Test
    fun schemaValues() {
        assertEquals(601.0, NutritionText.value("601 kcal")!!, 0.01)
        assertEquals(25.73, NutritionText.value("25,73g")!!, 0.01)
        assertEquals(12.0, NutritionText.value("12")!!, 0.01)
        assertNull(NutritionText.value(""))
    }

    @Test
    fun ocrParserFindsNutrition() {
        val result = OcrRecipeParser.parseText(
            """
            Kartoffelsuppe

            Zutaten für 4 Personen
            500 g Kartoffeln
            1 Zwiebel

            Zubereitung
            Kartoffeln schälen und kochen.

            Pro Portion ca. 220 kcal, 6 g E, 8 g F, 30 g KH
            """.trimIndent(),
        )
        assertNutrition(Nutrition(220.0, 6.0, 30.0, 8.0), result.nutrition)
    }

    @Test
    fun gramEstimates() {
        fun g(line: String, piece: Double? = null) = GramEstimator.grams(IngredientParser.parse(line), piece)
        assertEquals(200.0, g("200 g Mehl")!!, 0.01)
        assertEquals(1500.0, g("1,5 kg Kartoffeln")!!, 0.01)
        assertEquals(30.0, g("2 EL Olivenöl")!!, 0.01)
        assertEquals(250.0, g("¼ l Milch")!!, 0.01)
        assertEquals(160.0, g("2 Zwiebeln", piece = 80.0)!!, 0.01)
        assertNull(g("2 Zwiebeln"))
    }

    @Test
    fun recipeCalculation() {
        val ingredients = IngredientParser.parseAll(
            listOf("Für den Teig:", "200 g Mehl", "2 Eier", "1 Prise Salz"),
        )
        val links = mapOf(
            "mehl" to RecipeNutritionCalc.Link(Nutrition(350.0, 10.0, 70.0, 1.0), gramsPerUnit = 1.0),
            "eier" to RecipeNutritionCalc.Link(Nutrition(150.0, 12.0, 1.0, 10.0), gramsPerUnit = 60.0),
        )
        val r = RecipeNutritionCalc.compute(ingredients, links)
        assertEquals(2, r.mapped)
        assertEquals(3, r.ingredients)
        // 200 g Mehl = 700 kcal, 120 g Ei = 180 kcal
        assertEquals(880.0, r.total.kcal, 0.01)
        assertEquals(440.0, r.perServing(2).kcal, 0.01)

        // Menge im Rezept geändert -> Zuordnung bleibt, Gramm skalieren mit
        val more = RecipeNutritionCalc.compute(IngredientParser.parseAll(listOf("300 g Mehl")), links)
        assertEquals(1050.0, more.total.kcal, 0.01)
    }

    @Test
    fun goalGrams() {
        val goal = NutritionGoal(kcal = 2000, proteinPct = 30, carbsPct = 40, fatPct = 30)
        assertEquals(150.0, goal.proteinGrams, 0.01)
        assertEquals(200.0, goal.carbsGrams, 0.01)
        assertEquals(66.67, goal.fatGrams, 0.01)
        assertEquals(100, goal.pctSum)
    }

    @Test
    fun numberFormatting() {
        assertEquals("12,5", formatNumber(12.5, 1))
        assertEquals("13", formatNumber(12.5))
        assertEquals("7", formatNumber(7.0, 1))
        assertEquals(12.5, parseDecimal(" 12,5 ")!!, 0.0)
        assertNull(parseDecimal(""))
    }

}
