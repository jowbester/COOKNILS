package de.hko.kochbuch

import de.hko.kochbuch.domain.IngredientParser
import de.hko.kochbuch.domain.formatAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IngredientParserTest {

    @Test
    fun simpleGram() {
        val i = IngredientParser.parse("200 g Mehl")
        assertEquals(200.0, i.amount!!, 0.001)
        assertEquals("g", i.unit)
        assertEquals("Mehl", i.name)
    }

    @Test
    fun gluedUnit() {
        val i = IngredientParser.parse("500ml Milch")
        assertEquals(500.0, i.amount!!, 0.001)
        assertEquals("ml", i.unit)
        assertEquals("Milch", i.name)
    }

    @Test
    fun fractions() {
        assertEquals(0.5, IngredientParser.parse("½ TL Salz").amount!!, 0.001)
        assertEquals(1.5, IngredientParser.parse("1 ½ EL Öl").amount!!, 0.001)
        assertEquals(1.5, IngredientParser.parse("1 1/2 EL Öl").amount!!, 0.001)
        assertEquals(0.5, IngredientParser.parse("1/2 Zitrone").amount!!, 0.001)
        assertEquals(1.5, IngredientParser.parse("1,5 kg Kartoffeln").amount!!, 0.001)
    }

    @Test
    fun rangeAndPrefix() {
        val i = IngredientParser.parse("ca. 2-3 Zwiebeln")
        assertEquals("ca.", i.prefix)
        assertEquals(2.0, i.amount!!, 0.001)
        assertEquals(3.0, i.amountMax!!, 0.001)
        assertEquals("Zwiebeln", i.name)
        assertEquals("ca. 4–6 Zwiebeln", i.format(2.0))
    }

    @Test
    fun noAmount() {
        val i = IngredientParser.parse("Salz und Pfeffer")
        assertNull(i.amount)
        assertEquals("Salz und Pfeffer", i.format(2.0))
    }

    @Test
    fun header() {
        assertTrue(IngredientParser.parse("Für den Teig:").isHeader)
    }

    @Test
    fun unitWithDot() {
        val i = IngredientParser.parse("1 Pck. Vanillezucker")
        assertEquals("Pck.", i.unit)
        assertEquals("Vanillezucker", i.name)
        assertEquals("2 Pck. Vanillezucker", i.format(2.0))
    }

    @Test
    fun scaling() {
        assertEquals("300 g Mehl", IngredientParser.parse("200 g Mehl").format(1.5))
        assertEquals("1 ½ Zwiebeln", IngredientParser.parse("3 Zwiebeln").format(0.5))
        assertEquals("¾ TL Salz", IngredientParser.parse("1 ½ TL Salz").format(0.5))
        assertEquals("200 g Mehl", IngredientParser.parse("200 g Mehl").format(1.0))
    }

    @Test
    fun formatting() {
        assertEquals("335", formatAmount(333.3, "g"))
        assertEquals("7", formatAmount(6.6, "g"))
        assertEquals("1,25", formatAmount(1.25, "kg"))
        assertEquals("⅓", formatAmount(1.0 / 3))
        assertEquals("2", formatAmount(1.98))
        assertEquals("1,4", formatAmount(1.4))
    }
}
