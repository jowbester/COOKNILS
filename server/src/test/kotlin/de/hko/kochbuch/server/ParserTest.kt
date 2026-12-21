package de.hko.kochbuch.server

import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.server.importer.OffParser
import de.hko.kochbuch.server.importer.SchemaRecipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun openFoodFactsNewSearchHitsAndRanking() {
        // Neue Suche: "hits", Marken als Schlagwörter, Beliebtheit als unique_scans_n
        val json = """
            {"count":4,"hits":[
              {"code":"1","product_name":"Vegane Pommersche Apfel und Zwiebel","brands":["xx:rugenwalder-muhle"],
               "unique_scans_n":900,"nutriments":{"energy-kcal_100g":219}},
              {"code":"2","product_name_de":"Apfel","brands":["xx:Kanzi"],"unique_scans_n":3,"nutriments":{"energy-kcal_100g":55}},
              {"code":"3","product_name_de":"Äpfel","brands":["xx:Pink Lady"],"unique_scans_n":12,"nutriments":{"energy-kcal_100g":54}},
              {"code":"4","product_name":"Apfelsaft naturtrüb","unique_scans_n":500,"nutriments":{"energy-kcal_100g":44}},
              {"code":"5","product_name":"Nicoter","nutriments":{"energy-kcal_100g":44}}
            ]}
        """.trimIndent()
        val hits = OffParser.searchHits(Json.parseToJsonElement(json).jsonObject)
        assertEquals("Rugenwalder Muhle", hits[0].food.brand)
        assertEquals("Pink Lady", hits[2].food.brand)
        assertEquals(900, hits[0].scans)
        val ranked = OffParser.rank("apfel", hits).map { it.name }
        // Genau passende Namen zuerst (beliebtere vorne), dann „beginnt mit“, dann „enthält“, zuletzt ohne Namenstreffer
        assertEquals(listOf("Äpfel", "Apfel", "Apfelsaft naturtrüb", "Vegane Pommersche Apfel und Zwiebel", "Nicoter"), ranked)
        assertEquals("Kölln", OffParser.brand(Json.parseToJsonElement("\"Kölln, Peter Kölln\"")))
        assertEquals("apfel m m's", OffParser.cleanQuery("apfel: (m&m's)").lowercase())
    }

    @Test
    fun blsParsingAndSearch() {
        val lines = sequenceOf(
            "# Kommentar",
            "F110100\tApfel roh\t58\t0.424\t11.7\t0.5\t0.201\t0.022\t0.244\t10.487\t2.275\t0.002",
            "F110600\tApfelsaft\t44\t0.097\t10\t0.1\t\t\t\t9.5\t0.1\t0",
            "Y843143\tApfelmus\t59\t0.338\t13\t0.1\t\t\t\t12\t1.5\t0",
            "X682513\tHimmel und Erde (Äpfel und Kartoffeln) mit gebratenem Speck\t129\t1.74\t12\t7\t\t\t\t3\t1.6\t0.8",
            "G480100\tTomate roh\t18\t0.9\t2.6\t0.2\t\t\t\t2.6\t1.3\t0",
            "kaputt",
        )
        val bls = de.hko.kochbuch.server.importer.Bls(de.hko.kochbuch.server.importer.Bls.parse(lines))
        assertEquals(5, bls.foods.size)
        val apfelsaft = bls.byCode("F110600")!!
        assertEquals(44.0, apfelsaft.kcal100, 0.01)
        assertNull(apfelsaft.extra100!!.saturatedFat)
        assertEquals(
            listOf("Apfel roh", "Apfelsaft", "Apfelmus", "Himmel und Erde (Äpfel und Kartoffeln) mit gebratenem Speck"),
            bls.search("Äpfel").map { it.first.name },
        )
        assertEquals("Tomate roh", bls.search("tomaten").single().first.name)
        assertTrue(bls.search("xyz").isEmpty())
        // Die mitgelieferte Tabelle ist vollständig lesbar
        val full = de.hko.kochbuch.server.importer.Bls.load()
        assertTrue(full.foods.size > 7000)
        assertEquals("Apfel roh", full.search("apfel").first().first.name)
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
