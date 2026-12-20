package de.hko.kochbuch

import de.hko.kochbuch.domain.ShoppingList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingListTest {

    @Test
    fun mergesSameIngredients() {
        val items = ShoppingList.build(
            listOf(
                ShoppingList.Source("Kuchen", listOf("Für den Teig:", "200 g Mehl", "2 Eier", "1 Zwiebel", "Salz")),
                ShoppingList.Source("Brot", listOf("0,5 kg Mehl", "3 große Zwiebeln", "1 Prise Salz", "250 ml Milch")),
                ShoppingList.Source("Suppe", listOf("1 l Milch", "2 Tomaten, gewürfelt", "Salz")),
            ),
        )
        val texts = items.map { it.text }
        assertTrue(texts.toString(), "700 g Mehl" in texts)
        assertTrue(texts.toString(), "4 Zwiebel" in texts)
        assertTrue(texts.toString(), "1,25 l Milch" in texts)
        assertTrue(texts.toString(), "2 Eier" in texts)
        assertTrue(texts.toString(), "2 Tomaten" in texts)
        val salt = items.first { it.text == "Salz" }
        assertEquals(listOf("Kuchen", "Suppe"), salt.recipes)
        assertTrue(items.none { it.text.contains("Teig") })
    }

    @Test
    fun scalesWithServings() {
        val items = ShoppingList.build(listOf(ShoppingList.Source("Pasta", listOf("400 g Spaghetti"), factor = 1.5)))
        assertEquals("600 g Spaghetti", items.single().text)
    }
}
