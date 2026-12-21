package de.hko.kochbuch

import de.hko.kochbuch.domain.FoodSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSearchTest {

    private fun base(query: String, name: String, brand: String = "") =
        FoodSearch.rank(FoodSearch.Query(query), name, brand)?.base

    @Test
    fun umlautsCaseAndPlural() {
        assertEquals(0, base("äpfel", "Apfel"))
        assertEquals(0, base("APFEL", "Äpfel"))
        assertEquals(10, base("Tomaten", "Tomate roh"))
        assertEquals(10, base("eier", "Ei roh"))
        assertEquals(0, base("strasse", "Straße"))
        assertTrue(FoodSearch.sameWord("kartoffeln", "kartoffel"))
        assertFalse(FoodSearch.sameWord("apfelsaft", "apfel"))
    }

    @Test
    fun rankOrder() {
        assertEquals(10, base("apfel", "Apfel roh"))
        assertEquals(10, base("apfel", "Apfel geschält, roh"))
        assertEquals(20, base("apfel roh", "Apfel geschält, roh"))
        assertEquals(30, base("apfel", "Apfelsaft"))
        assertEquals(25, base("hackfleisch", "Rind Hackfleisch, roh"))
        assertEquals(40, base("apfel", "Vegane Pommersche Apfel und Zwiebel"))
        assertEquals(45, base("apfel", "Bio Apfelringe"))
        assertEquals(50, base("apfel", "Holzapfelbaum"))
        // Grundwort am Ende zählt mehr als der Wortanfang: „Speisezwiebel“ ist eine Zwiebel, „Zwiebelkuchen“ nicht
        assertEquals(15, base("zwiebeln", "Speisezwiebel roh"))
        assertEquals(30, base("zwiebel", "Zwiebelkuchen"))
        assertEquals(15, base("eier", "Hühnerei roh"))
        assertNull(base("eier", "Schleie roh"))
        // Mit Bindestrich zusammengesetzt bleibt ein Wort
        assertEquals(30, base("eier", "Eier-Frischteigwaren roh"))
        assertEquals(15, base("cola", "Coca-Cola"))
        assertEquals(0, base("coca cola", "Coca-Cola"))
        // Nicht über Wortgrenzen hinweg mitten in Wörtern
        assertNull(base("skyr", "Whisky/Whiskey Rye"))
        // Marke zählt, aber weniger als der Name
        assertEquals(60, base("alpro", "Haferdrink", "Alpro"))
        // Getrennt geschriebene Zusammensetzungen
        assertEquals(0, base("haferflocken", "Hafer Flocken"))
        assertEquals(10, base("haferflocken", "Hafer Flocken, zart"))
        assertNull(base("banane", "Apfel"))
        assertNull(base("", "Apfel"))
    }

    @Test
    fun ranksCompare() {
        val q = FoodSearch.Query("apfel")
        val names = listOf("Apfelsaft", "Apfel getrocknet", "Apfel roh", "Bratapfel", "Apfel")
        val sorted = names.sortedBy { FoodSearch.rank(q, it) }
        assertEquals(listOf("Apfel", "Apfel roh", "Apfel getrocknet", "Bratapfel", "Apfelsaft"), sorted)
    }
}
