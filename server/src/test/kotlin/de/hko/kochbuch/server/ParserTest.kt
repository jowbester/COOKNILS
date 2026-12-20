package de.hko.kochbuch.server

import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.server.importer.OffParser
import de.hko.kochbuch.server.importer.SchemaRecipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Rezepte aus schema.org-Daten und Produkte von Open Food Facts (früher in der App). */
class ParserTest {

    private fun assertNutrition(expected: Nutrition, actual: Nutrition?) {
        assertNotNull(actual)
        assertEquals(expected.kcal, actual!!.kcal, 0.1)
        assertEquals(expected.protein, actual.protein, 0.1)
        assertEquals(expected.carbs, actual.carbs, 0.1)
        assertEquals(expected.fat, actual.fat, 0.1)
    }

    @Test
    fun chefkochStyleJsonLd() {
        val json = """
            [{"@context":"http://schema.org","@type":"BreadcrumbList","itemListElement":[]},
             {"@context":"http://schema.org","@type":"Recipe",
              "name":"Mittelalterliche Rahmfladen",
              "image":"https://img.chefkoch-cdn.de/rezepte/1/bilder/1/crop-960x540/rahmfladen.jpg",
              "recipeYield":"4 Portion(en)",
              "prepTime":"P0DT0H20M","cookTime":"P0DT0H15M","totalTime":"P0DT1H35M",
              "recipeIngredient":["500 g Mehl","1 Würfel Hefe","250 ml Wasser, lauwarm","200 g Schmand"],
              "recipeInstructions":"Mehl und Hefe verkneten.\nDen Teig gehen lassen.\n\nBelegen und backen.",
              "recipeCategory":"Hauptspeise"}]
        """.trimIndent()
        val recipe = SchemaRecipe.findRecipe(Json.parseToJsonElement(json))
        assertNotNull(recipe)
        val draft = SchemaRecipe.toDraft(recipe!!, "https://www.chefkoch.de/x")
        assertEquals("Mittelalterliche Rahmfladen", draft.title)
        assertEquals(4, draft.servings)
        assertEquals("20 Min.", draft.prepTime)
        assertEquals("1 Std. 35 Min.", draft.totalTime)
        assertEquals(4, draft.ingredients.size)
        assertEquals(3, draft.steps.size)
        assertEquals("https://img.chefkoch-cdn.de/rezepte/1/bilder/1/crop-960x540/rahmfladen.jpg", draft.imageUrl)
    }

    @Test
    fun chefkochNutritionFromJsonLd() {
        val json = """
            {"@type":"Recipe","name":"Test","recipeIngredient":["500 g Mehl"],
             "nutrition":{"@type":"NutritionInformation","servingSize":"1","calories":"601 kcal",
              "proteinContent":"25,73g","fatContent":"32,1g","carbohydrateContent":"48,5g"}}
        """.trimIndent()
        val draft = SchemaRecipe.toDraft(Json.parseToJsonElement(json).jsonObject, null)
        assertNutrition(Nutrition(601.0, 25.73, 48.5, 32.1), draft.nutrition)
    }

    @Test
    fun openFoodFactsProduct() {
        val json = """
            {"code":"4000000000001","status":1,"product":{"code":"4000000000001",
             "product_name":"Oat flakes","product_name_de":"Haferflocken","brands":"Kölln, Peter Kölln",
             "serving_quantity":"40",
             "nutriments":{"energy-kcal_100g":372,"proteins_100g":13.5,"carbohydrates_100g":58.7,"fat_100g":7}}}
        """.trimIndent()
        val food = OffParser.productResponse(Json.parseToJsonElement(json).jsonObject)
        assertNotNull(food)
        assertEquals("Haferflocken", food!!.name)
        assertEquals("Kölln", food.brand)
        assertEquals("4000000000001", food.barcode)
        assertEquals(372.0, food.kcal100, 0.01)
        assertEquals(13.5, food.protein100, 0.01)
        assertEquals(40.0, food.servingGrams!!, 0.01)
    }

    @Test
    fun openFoodFactsSearchSkipsProductsWithoutEnergy() {
        val json = """
            {"count":3,"products":[
              {"code":"1","product_name":"Milch","nutriments":{"energy_100g":272,"fat_100g":3.5}},
              {"code":"2","product_name":"Ohne Werte","nutriments":{}},
              {"code":"3","product_name":"","nutriments":{"energy-kcal_100g":10}}
            ]}
        """.trimIndent()
        val list = OffParser.searchResults(Json.parseToJsonElement(json).jsonObject)
        assertEquals(1, list.size)
        assertEquals(65.0, list[0].kcal100, 0.1) // 272 kJ
        assertNull(OffParser.productResponse(Json.parseToJsonElement("""{"status":0}""").jsonObject))
    }
}
