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

    @Test
    fun openFoodFactsDetails() {
        val json = """
            {"code":"4000000000002","status":1,"product":{"code":"4000000000002",
             "product_name_de":"Schoko-Müsli","brands":"Beispiel","nutriscore_grade":"d","nova_group":4,
             "quantity":"500 g","image_front_url":"https://images.openfoodfacts.org/x/front_de.400.jpg",
             "ingredients_text_de":"Hafer (52 %), Zucker, _Milch_pulver,  Kakao",
             "allergens_tags":["en:milk","en:gluten"],"traces_tags":["en:nuts","de:kokos"],
             "additives_tags":["en:e322","en:e322i","en:e999"],"labels_tags":["en:vegetarian","en:some-label"],
             "nutrient_levels":{"fat":"moderate","saturated-fat":"high","sugars":"high","salt":"low","x":"weird"},
             "nutriments":{"energy-kcal_100g":420,"proteins_100g":9,"carbohydrates_100g":62,"fat_100g":14,
               "saturated-fat_100g":"5,5","sugars_100g":24,"fiber_100g":7.1,"sodium_100g":0.1}}}
        """.trimIndent()
        val d = OffParser.detailsResponse(Json.parseToJsonElement(json).jsonObject)
        assertNotNull(d)
        val food = d!!.food
        assertEquals("d", food.nutriScore)
        assertEquals(4, food.nova)
        val x = food.extra100!!
        assertEquals(5.5, x.saturatedFat!!, 0.001)
        assertEquals(24.0, x.sugar!!, 0.001)
        assertEquals(7.1, x.fiber!!, 0.001)
        assertEquals(0.25, x.salt!!, 0.001) // aus Natrium
        assertNull(x.monounsaturatedFat)
        assertEquals(8.5, x.unsaturatedFat(food.fat100)!!, 0.001)
        assertEquals("Hafer (52 %), Zucker, Milchpulver, Kakao", d.ingredients)
        assertEquals(listOf("Milch", "Gluten"), d.allergens)
        assertEquals(listOf("Schalenfrüchte (Nüsse)", "Kokos"), d.traces)
        assertEquals(listOf("E322 Lecithine", "E322i Lecithine", "E999"), d.additives)
        assertEquals(listOf("Vegetarisch"), d.labels)
        assertEquals("500 g", d.quantity)
        assertEquals(mapOf("fat" to "moderate", "saturated-fat" to "high", "sugars" to "high", "salt" to "low"), d.nutrientLevels)
        assertEquals("https://de.openfoodfacts.org/produkt/4000000000002", d.url)
    }

    @Test
    fun openFoodFactsIgnoresUnknownScores() {
        val json = """
            {"product":{"code":"5","product_name":"Wasser","nutriscore_grade":"not-applicable","nova_group":"",
             "nutriments":{"energy-kcal_100g":0}}}
        """.trimIndent()
        val food = OffParser.productResponse(Json.parseToJsonElement(json).jsonObject)!!
        assertNull(food.nutriScore)
        assertNull(food.nova)
        assertNull(food.extra100)
    }
}
