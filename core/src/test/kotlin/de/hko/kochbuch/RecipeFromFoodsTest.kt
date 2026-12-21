package de.hko.kochbuch

import de.hko.kochbuch.domain.GramEstimator
import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.RecipeFromFoods
import org.junit.Assert.assertEquals
import org.junit.Test

class RecipeFromFoodsTest {

    @Test
    fun mergesSameFoodAndLinksExactGrams() {
        val lines = RecipeFromFoods.build(
            listOf(
                RecipeFromFoods.Item(1, "Haferflocken", 60.0),
                RecipeFromFoods.Item(2, "Milch (Weide)", 200.0),
                RecipeFromFoods.Item(1, "Haferflocken", 20.5),
                RecipeFromFoods.Item(3, "Banane", 0.0),
            ),
        )
        assertEquals(listOf("80,5 g Haferflocken", "200 g Milch (Weide)"), lines.map { it.text })
        lines.forEach { line ->
            val ing = IngredientParser.parse(line.text)
            assertEquals(line.key, GramEstimator.key(ing))
        }
        assertEquals(1.0, lines[0].gramsPerUnit, 1e-9)
    }

    @Test
    fun gramsStayExactWhenRounded() {
        val line = RecipeFromFoods.build(listOf(RecipeFromFoods.Item(1, "Reis", 33.3333))).single()
        assertEquals("33,3 g Reis", line.text)
        assertEquals(33.3333, GramEstimator.units(IngredientParser.parse(line.text)) * line.gramsPerUnit, 1e-9)
    }

    @Test
    fun differentFoodsWithSameNameGetOwnKeys() {
        val lines = RecipeFromFoods.build(
            listOf(RecipeFromFoods.Item(1, "Milch", 100.0), RecipeFromFoods.Item(2, "milch", 50.0)),
        )
        assertEquals(listOf("100 g Milch", "50 g milch (2)"), lines.map { it.text })
        assertEquals(2, lines.map { it.key }.toSet().size)
    }
}
