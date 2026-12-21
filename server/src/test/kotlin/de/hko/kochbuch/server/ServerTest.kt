package de.hko.kochbuch.server

import de.hko.kochbuch.api.BackupImportResult
import de.hko.kochbuch.api.Category
import de.hko.kochbuch.api.DayTotal
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.IdResponse
import de.hko.kochbuch.api.LinkIngredientInput
import de.hko.kochbuch.api.LogEntry
import de.hko.kochbuch.api.LogFoodInput
import de.hko.kochbuch.api.LogRecipeInput
import de.hko.kochbuch.api.LoginRequest
import de.hko.kochbuch.api.LoginResponse
import de.hko.kochbuch.api.NewUser
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.api.PlanInput
import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.api.RecipeNutrition
import de.hko.kochbuch.api.SetupState
import de.hko.kochbuch.api.ShoppingState
import de.hko.kochbuch.api.User
import de.hko.kochbuch.domain.Nutrition
import de.hko.kochbuch.domain.NutritionGoal
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerTest {
    private lateinit var dir: File
    private lateinit var app: KochbuchServer

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("kochbuch-test").toFile()
        app = KochbuchServer(dir)
    }

    @AfterTest
    fun tearDown() {
        app.db.close()
        dir.deleteRecursively()
    }

    private fun test(block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        application { kochbuch(app) }
        val client = createClient { install(ContentNegotiation) { json(apiJson) } }
        block(client)
    }

    private suspend fun HttpClient.login(name: String, password: String): String {
        val r = post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(name, password, client = "android"))
        }
        assertEquals(HttpStatusCode.OK, r.status)
        return r.body<LoginResponse>().token!!
    }

    private suspend fun HttpClient.setupAdmin(): String {
        val r = post("/api/setup") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("Nils", "geheim123", client = "android"))
        }
        assertEquals(HttpStatusCode.OK, r.status)
        return r.body<LoginResponse>().token!!
    }

    private suspend inline fun <reified T> HttpClient.postJson(path: String, token: String, body: Any): T =
        post(path) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }.also { check(it.status.value < 300) { "${it.status} ${it.body<String>()}" } }.let {
            if (T::class == Unit::class) Unit as T else it.body()
        }

    private suspend fun HttpClient.putJson(path: String, token: String, body: Any): HttpResponse =
        put(path) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    @Test
    fun setupLoginAndUsers() = test { client ->
        assertTrue(client.get("/api/setup").body<SetupState>().needsSetup)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/recipes").status)

        val admin = client.setupAdmin()
        assertFalse(client.get("/api/setup").body<SetupState>().needsSetup)
        // Zweites Setup ist nicht erlaubt
        val again = client.post("/api/setup") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("Eve", "geheim123"))
        }
        assertEquals(HttpStatusCode.Forbidden, again.status)

        client.postJson<User>("/api/users", admin, NewUser("Anna", "passwort1"))
        val anna = client.login("Anna", "passwort1")
        assertEquals("Anna", client.get("/api/me") { bearerAuth(anna) }.body<User>().name)

        // Nur Admins dürfen Nutzer anlegen
        val forbidden = client.post("/api/users") {
            bearerAuth(anna)
            contentType(ContentType.Application.Json)
            setBody(NewUser("X", "passwort1"))
        }
        assertEquals(HttpStatusCode.Forbidden, forbidden.status)

        val wrong = client.post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("Anna", "falsch!!"))
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        // Web-Login setzt ein Cookie statt Token
        val web = client.post("/api/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest("anna", "passwort1"))
        }
        assertNull(web.body<LoginResponse>().token)
        assertTrue(web.headers.getAll(HttpHeaders.SetCookie).orEmpty().any { it.startsWith("kb_session=") && "HttpOnly" in it })
    }

    @Test
    fun sharedRecipesPersonalFavorites() = test { client ->
        val nils = client.setupAdmin()
        client.postJson<User>("/api/users", nils, NewUser("Anna", "passwort1"))
        val anna = client.login("Anna", "passwort1")

        val categories = client.get("/api/categories") { bearerAuth(nils) }.body<List<Category>>()
        assertEquals(listOf("Salat", "Hauptgericht", "Süßes", "Soßen"), categories.map { it.name })

        val id = client.postJson<IdResponse>(
            "/api/recipes", nils,
            RecipeInput(
                title = "Nudelsalat", servings = 2, ingredients = listOf("200 g Nudeln", "2 Tomaten"),
                steps = listOf("Kochen."), categoryNames = listOf("salat"), favorite = true,
            ),
        ).id

        val forAnna = client.get("/api/recipes/$id") { bearerAuth(anna) }.body<Recipe>()
        assertEquals("Nudelsalat", forAnna.title)
        assertEquals(listOf(categories.first().id), forAnna.categoryIds)
        assertFalse(forAnna.favorite, "Favoriten sind pro Person")
        assertTrue(client.get("/api/recipes/$id") { bearerAuth(nils) }.body<Recipe>().favorite)

        // Anna ändert, Nils' veralteter Stand wird abgelehnt
        val edited = client.putJson("/api/recipes/$id", anna, forAnna.toInput().copy(title = "Bester Nudelsalat", baseUpdatedAt = forAnna.updatedAt))
        assertEquals(HttpStatusCode.OK, edited.status)
        val stale = client.putJson("/api/recipes/$id", nils, forAnna.toInput().copy(title = "Alt", baseUpdatedAt = forAnna.updatedAt))
        assertEquals(HttpStatusCode.Conflict, stale.status)
        assertEquals("Bester Nudelsalat", client.get("/api/recipes/$id") { bearerAuth(nils) }.body<Recipe>().title)

        // Wochenplan und Einkaufsliste sind gemeinsam
        client.postJson<IdResponse>("/api/plan", nils, PlanInput(recipeId = id))
        client.putJson("/api/shopping/servings/$id", anna, de.hko.kochbuch.api.ServingsInput(4))
        val shopping = client.get("/api/shopping") { bearerAuth(nils) }.body<ShoppingState>()
        assertEquals(4, shopping.recipes.single().servings)
        assertEquals(listOf("400 g Nudeln", "4 Tomaten"), shopping.items.map { it.text })
        val key = shopping.items.first().key
        client.putJson("/api/shopping/checked", anna, de.hko.kochbuch.api.CheckInput(key, true))
        // Haken bleibt, auch wenn sich die Menge ändert
        client.putJson("/api/shopping/servings/$id", nils, de.hko.kochbuch.api.ServingsInput(6))
        val after = client.get("/api/shopping") { bearerAuth(anna) }.body<ShoppingState>()
        assertTrue(after.items.first { it.key == key }.checked)
        assertEquals("600 g Nudeln", after.items.first().text)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/recipes/$id") { bearerAuth(anna) }.status)
        assertTrue(client.get("/api/plan") { bearerAuth(nils) }.body<List<de.hko.kochbuch.api.PlanEntry>>().isEmpty())
    }

    @Test
    fun trackingIsPersonal() = test { client ->
        val nils = client.setupAdmin()
        client.postJson<User>("/api/users", nils, NewUser("Anna", "passwort1"))
        val anna = client.login("Anna", "passwort1")
        val today = 20_000L

        val apple = Food(name = "Apfel", kcal100 = 52.0, carbs100 = 14.0)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, apple, 200.0))
        val nilsDay = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>()
        assertEquals(104.0, nilsDay.single().kcal, 0.01)
        assertTrue(client.get("/api/log?day=$today") { bearerAuth(anna) }.body<List<LogEntry>>().isEmpty())

        // Lebensmittel sind gemeinsam, "zuletzt genutzt" pro Person
        val foodsAnna = client.get("/api/foods?q=apf") { bearerAuth(anna) }.body<List<Food>>().filter { it.id != 0L }
        assertEquals("Apfel", foodsAnna.single().name)
        assertEquals(0L, foodsAnna.single().lastUsed)
        assertTrue(client.get("/api/foods?list=recent") { bearerAuth(nils) }.body<List<Food>>().isNotEmpty())

        // Anna kann Nils' Eintrag nicht löschen
        client.delete("/api/log/${nilsDay.single().id}") { bearerAuth(anna) }
        assertEquals(1, client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().size)

        // Ziele pro Person
        assertEquals(HttpStatusCode.NoContent, client.putJson("/api/goal", anna, NutritionGoal(1600, 30, 40, 30)).status)
        assertEquals(1600, client.get("/api/goal") { bearerAuth(anna) }.body<NutritionGoal>().kcal)
        assertEquals(2000, client.get("/api/goal") { bearerAuth(nils) }.body<NutritionGoal>().kcal)

        // Rezept-Nährwerte aus Zutaten, Anteil eintragen
        val recipeId = client.postJson<IdResponse>(
            "/api/recipes", nils, RecipeInput(title = "Apfelmus", servings = 2, ingredients = listOf("Für das Mus:", "400 g Äpfel")),
        ).id
        val food = client.get("/api/foods?q=apfel") { bearerAuth(nils) }.body<List<Food>>().filter { it.id != 0L }.single()
        val nutrition = client.putJson("/api/recipes/$recipeId/ingredients/link", anna, LinkIngredientInput(1, food, 400.0))
            .body<RecipeNutrition>()
        assertEquals(104.0, nutrition.perServing!!.kcal, 0.01)
        assertEquals(1, nutrition.mapped)
        client.postJson<Unit>("/api/log/recipe", anna, LogRecipeInput(today, recipeId, 50.0))
        val totals = client.get("/api/log/totals?from=$today&to=$today") { bearerAuth(anna) }.body<List<DayTotal>>()
        assertEquals(104.0, totals.single().kcal, 0.01)
        assertEquals(104.0, client.get("/api/recipes") { bearerAuth(anna) }.body<List<Recipe>>().single().effectiveNutrition!!.kcal, 0.01)
    }

    @Test
    fun trackForOthers() = test { client ->
        val nils = client.setupAdmin()
        val caroUser = client.postJson<User>("/api/users", nils, NewUser("Caro", "passwort1"))
        val caro = client.login("Caro", "passwort1")
        val today = 20_000L

        // 400-g-Packung Hähnchen: je 200 g für Nils und Caro
        val chicken = Food(name = "Hähnchenbrust", barcode = "400", source = Food.SOURCE_OFF, kcal100 = 110.0, protein100 = 23.0)
        client.postJson<Unit>(
            "/api/log/food", nils,
            LogFoodInput(today, chicken, 200.0, others = listOf(de.hko.kochbuch.api.Portion(caroUser.id, 200.0))),
        )
        val own = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().single()
        assertEquals(220.0, own.kcal, 0.01)
        assertNull(own.addedBy)
        val forCaro = client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().single()
        assertEquals(220.0, forCaro.kcal, 0.01)
        assertEquals("Nils", forCaro.addedBy)
        assertEquals(own.foodId, forCaro.foodId)
        // Bei Caro unter „zuletzt verwendet“
        assertTrue(client.get("/api/foods?list=recent") { bearerAuth(caro) }.body<List<Food>>().any { it.id == forCaro.foodId })

        // Caro passt ihren Eintrag an und kann ihn löschen; Nils kann Caros Eintrag nicht ändern
        client.putJson("/api/log/${forCaro.id}/amount", nils, mapOf("amount" to 50.0))
        assertEquals(200.0, client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().single().amount, 0.01)
        assertEquals(HttpStatusCode.NoContent, client.putJson("/api/log/${forCaro.id}/amount", caro, mapOf("amount" to 150.0)).status)
        assertEquals(165.0, client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().single().kcal, 0.01)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/log/${forCaro.id}") { bearerAuth(caro) }.status)
        assertTrue(client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().isEmpty())

        // Nur für Caro eintragen (eigene Menge 0)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, chicken, 0.0, listOf(de.hko.kochbuch.api.Portion(caroUser.id, 100.0))))
        assertEquals(1, client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().size)
        assertEquals(110.0, client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().single().kcal, 0.01)

        // Unbekannte Person
        assertEquals(
            HttpStatusCode.BadRequest,
            client.post("/api/log/food") {
                bearerAuth(nils); contentType(ContentType.Application.Json)
                setBody(LogFoodInput(today, chicken, 100.0, listOf(de.hko.kochbuch.api.Portion(999, 100.0))))
            }.status,
        )

        // Rezept: Nils 40 %, Caro 35 % des ganzen Rezepts
        val recipeId = client.postJson<IdResponse>(
            "/api/recipes", nils,
            RecipeInput(title = "Curry", servings = 4, nutrition = Nutrition(500.0, 30.0, 50.0, 20.0), ingredients = listOf("1 Huhn")),
        ).id
        client.postJson<Unit>(
            "/api/log/recipe", nils,
            LogRecipeInput(today, recipeId, 40.0, others = listOf(de.hko.kochbuch.api.Portion(caroUser.id, 35.0))),
        )
        val curryCaro = client.get("/api/log?day=$today") { bearerAuth(caro) }.body<List<LogEntry>>().single { it.recipeId == recipeId }
        assertEquals(700.0, curryCaro.kcal, 0.01) // 35 % von 4 × 500 kcal
        assertEquals("Nils", curryCaro.addedBy)
        val curryNils = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().single { it.recipeId == recipeId }
        assertEquals(800.0, curryNils.kcal, 0.01)
    }

    @Test
    fun recipeFromTrackedFoods() = test { client ->
        val nils = client.setupAdmin()
        client.postJson<User>("/api/users", nils, NewUser("Anna", "passwort1"))
        val anna = client.login("Anna", "passwort1")
        val today = 20_000L

        val oats = Food(name = "Haferflocken", kcal100 = 370.0, protein100 = 13.0, carbs100 = 59.0, fat100 = 7.0)
        val milk = Food(name = "Milch", brand = "Weide", kcal100 = 64.0, protein100 = 3.4, carbs100 = 4.8, fat100 = 3.5)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, oats, 60.0))
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, milk, 200.0))
        val oatsId = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().first().foodId!!
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, oats.copy(id = oatsId), 20.5))
        client.postJson<Unit>("/api/log/quick", nils, de.hko.kochbuch.api.LogQuickInput(today, "Keks", Nutrition(50.0)))
        val day = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>()
        val foods = day.filter { it.foodId != null }
        val tracked = foods.sumOf { it.kcal }

        val id = client.postJson<IdResponse>(
            "/api/recipes/from-log", nils,
            de.hko.kochbuch.api.RecipeFromLogInput(foods.map { it.id }, "Porridge", servings = 1),
        ).id
        val recipe = client.get("/api/recipes/$id") { bearerAuth(anna) }.body<Recipe>()
        assertEquals("Porridge", recipe.title)
        // Gleiche Lebensmittel zusammengezählt, Reihenfolge wie eingetragen
        assertEquals(listOf("80,5 g Haferflocken", "200 g Milch (Weide)"), recipe.ingredients)
        assertEquals(tracked, recipe.effectiveNutrition!!.kcal, 0.01)
        val nutrition = client.get("/api/recipes/$id/nutrition") { bearerAuth(nils) }.body<RecipeNutrition>()
        assertEquals(2, nutrition.mapped)
        assertEquals(foods.sumOf { it.protein }, nutrition.perServing!!.protein, 0.01)

        // Später ergänzen wie jedes andere Rezept: Zuordnungen bleiben
        client.putJson("/api/recipes/$id", nils, recipe.toInput().copy(steps = listOf("Alles aufkochen"), baseUpdatedAt = recipe.updatedAt))
        assertEquals(tracked, client.get("/api/recipes/$id") { bearerAuth(nils) }.body<Recipe>().effectiveNutrition!!.kcal, 0.01)

        // Zwei Portionen: Werte pro Portion halbiert
        val twoId = client.postJson<IdResponse>(
            "/api/recipes/from-log", nils, de.hko.kochbuch.api.RecipeFromLogInput(foods.map { it.id }, "Für zwei", servings = 2),
        ).id
        assertEquals(tracked / 2, client.get("/api/recipes/$twoId") { bearerAuth(nils) }.body<Recipe>().effectiveNutrition!!.kcal, 0.01)

        // Schnelleinträge haben keine Grammangabe, fremde Einträge sind tabu
        suspend fun status(token: String, ids: List<Long>) = client.post("/api/recipes/from-log") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            setBody(de.hko.kochbuch.api.RecipeFromLogInput(ids, "X"))
        }.status
        assertEquals(HttpStatusCode.BadRequest, status(nils, day.map { it.id }))
        assertEquals(HttpStatusCode.NotFound, status(anna, foods.map { it.id }))
        assertEquals(HttpStatusCode.BadRequest, status(nils, emptyList()))
    }

    @Test
    fun basicFoodsFromBls() = test { client ->
        val nils = client.setupAdmin()
        val today = 20_000L
        // „Äpfel“ findet den rohen Apfel aus dem BLS ganz oben, vor Apfelsaft & Co.
        val hits = client.get("/api/foods?q=%C3%84pfel") { bearerAuth(nils) }.body<List<Food>>()
        val apple = hits.first()
        assertEquals("Apfel roh", apple.name)
        assertEquals(Food.SOURCE_BLS, apple.source)
        assertEquals("F110100", apple.code)
        assertEquals(0L, apple.id)
        assertEquals(58.0, apple.kcal100, 0.5)
        assertNotNull(apple.extra100?.fiber)
        assertTrue(hits.indexOfFirst { it.name == "Apfelsaft" } > 0)

        // Beim Eintragen gespeichert – nur einmal, auch beim zweiten Mal
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, apple, 150.0))
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, apple, 100.0))
        val saved = client.get("/api/foods?q=apfel") { bearerAuth(nils) }.body<List<Food>>()
        assertEquals(1, saved.count { it.code == "F110100" })
        val savedApple = saved.first()
        assertEquals("Apfel roh", savedApple.name)
        assertTrue(savedApple.id > 0)
        assertTrue(savedApple.lastUsed > 0)
        assertEquals(1, client.get("/api/foods?list=recent") { bearerAuth(nils) }.body<List<Food>>().count { it.code == "F110100" })
        assertEquals(2, client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().count { it.foodId == savedApple.id })

        // Favorit aus einem noch nicht gespeicherten Treffer
        val oats = client.get("/api/foods?q=haferflocken") { bearerAuth(nils) }.body<List<Food>>().first()
        assertEquals("Hafer Flocken", oats.name)
        val fav = client.putJson("/api/foods/favorite", nils, de.hko.kochbuch.api.FavoriteFoodInput(oats, true)).body<Food>()
        assertTrue(fav.favorite)
        assertEquals("C133000", fav.code)
        assertEquals(fav.id, client.get("/api/foods?q=hafer") { bearerAuth(nils) }.body<List<Food>>().first().id)
    }

    @Test
    fun openFoodFactsExtrasAndDetails() = test { client ->
        val nils = client.setupAdmin()
        val today = 20_000L
        // Treffer aus der Suche: Zusatzwerte kommen mit und landen im Eintrag
        val chips = Food(
            name = "Chips", barcode = "123", source = Food.SOURCE_OFF, kcal100 = 540.0, fat100 = 34.0,
            extra100 = NutritionExtra(saturatedFat = 3.0, sugar = 1.0, salt = 1.5), nutriScore = "d", nova = 4,
        )
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, chips, 50.0))
        val entry = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().single()
        assertEquals(1.5, entry.extra!!.saturatedFat!!, 0.001)
        assertEquals(0.75, entry.extra!!.salt!!, 0.001)
        assertEquals("d", entry.nutriScore)
        assertEquals(4, entry.nova)
        assertEquals(HttpStatusCode.NoContent, client.putJson("/api/log/${entry.id}/amount", nils, mapOf("amount" to 100.0)).status)
        val changed = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().single()
        assertEquals(3.0, changed.extra!!.saturatedFat!!, 0.001)

        // Altes Produkt ohne Zusatzwerte: beim Öffnen der Details nachladen und Einträge ergänzen
        val nuts = Food(name = "Nüsse", barcode = "456", source = Food.SOURCE_OFF, kcal100 = 600.0, fat100 = 50.0)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, nuts, 30.0))
        val nutsId = client.get("/api/foods?q=Nüsse") { bearerAuth(nils) }.body<List<Food>>().filter { it.id != 0L }.single().id
        val user = app.auth.users().single().id
        var calls = 0
        val fetched = FoodDetails(
            food = nuts.copy(extra100 = NutritionExtra(saturatedFat = 6.0, monounsaturatedFat = 30.0, polyunsaturatedFat = 12.0), nova = 1),
            ingredients = "Haselnüsse", allergens = listOf("Schalenfrüchte (Nüsse)"),
        )
        val d = app.tracking.foodDetails(user, nutsId) { calls++; fetched }
        assertEquals("Haselnüsse", d.ingredients)
        assertEquals(1, d.food.nova)
        assertEquals(6.0, d.food.extra100!!.saturatedFat!!, 0.001)
        assertTrue(d.fetchedAt > 0)
        val nutsEntry = client.get("/api/log?day=$today") { bearerAuth(nils) }.body<List<LogEntry>>().first { it.foodId == nutsId }
        assertEquals(1.8, nutsEntry.extra!!.saturatedFat!!, 0.001)
        assertEquals(1, nutsEntry.nova)
        // Zweites Öffnen kommt aus dem Speicher
        assertEquals("Haselnüsse", app.tracking.foodDetails(user, nutsId) { calls++; null }.ingredients)
        assertEquals(1, calls)
        // Über die API (ohne Netz: Rohdaten bleiben erhalten)
        val viaApi = client.get("/api/foods/$nutsId/details") { bearerAuth(nils) }.body<FoodDetails>()
        assertEquals(listOf("Schalenfrüchte (Nüsse)"), viaApi.allergens)

        // Eigene Lebensmittel: keine Anfrage bei Open Food Facts
        val own = Food(name = "Eigenes Brot", kcal100 = 250.0)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, own, 50.0))
        val ownId = client.get("/api/foods?q=Brot") { bearerAuth(nils) }.body<List<Food>>().filter { it.id != 0L }.single().id
        assertNull(app.tracking.foodDetails(user, ownId) { error("darf nicht abfragen") }.ingredients)

        // Open Food Facts nicht erreichbar: Hinweis statt Fehler
        val offline = Food(name = "Joghurt", barcode = "789", source = Food.SOURCE_OFF, kcal100 = 60.0)
        client.postJson<Unit>("/api/log/food", nils, LogFoodInput(today, offline, 150.0))
        val offlineId = client.get("/api/foods?q=Joghurt") { bearerAuth(nils) }.body<List<Food>>().filter { it.id != 0L }.single().id
        val failed = app.tracking.foodDetails(user, offlineId) { throw IOException("weg") }
        assertNotNull(failed.message)
        assertEquals("Joghurt", failed.food.name)
    }

    @Test
    fun customFoodWithDetails() = test { client ->
        val nils = client.setupAdmin()
        val details = FoodDetails(
            food = Food(
                name = "Müsliriegel", barcode = "4000000000009", kcal100 = 400.0, fat100 = 15.0,
                extra100 = NutritionExtra(saturatedFat = 6.0, sugar = 30.0), nova = 4,
            ),
            ingredients = "Haferflocken, Glukosesirup, Aroma", allergens = listOf("Gluten"), novaEstimated = true,
        )
        val saved = client.postJson<Food>("/api/foods/details", nils, details)
        assertEquals("custom", saved.source)
        assertEquals(4, saved.nova)
        assertEquals(30.0, saved.extra100!!.sugar!!, 0.01)
        val loaded = client.get("/api/foods/${saved.id}/details") { bearerAuth(nils) }.body<FoodDetails>()
        assertEquals("Haferflocken, Glukosesirup, Aroma", loaded.ingredients)
        assertEquals(listOf("Gluten"), loaded.allergens)
        assertTrue(loaded.novaEstimated)
        assertEquals("Müsliriegel", loaded.food.name)
        // Barcode wird jetzt gefunden
        assertEquals(saved.id, client.get("/api/foods/barcode/4000000000009") { bearerAuth(nils) }.body<Food>().id)
        // Eigene Lebensmittel: Zusatzwerte lassen sich im Editor auch leeren, Zutaten bleiben
        val edited = client.postJson<Food>("/api/foods", nils, saved.copy(extra100 = NutritionExtra(sugar = 28.0)))
        assertNull(edited.extra100!!.saturatedFat)
        assertEquals(28.0, edited.extra100!!.sugar!!, 0.01)
        assertEquals(
            "Haferflocken, Glukosesirup, Aroma",
            client.get("/api/foods/${saved.id}/details") { bearerAuth(nils) }.body<FoodDetails>().ingredients,
        )
        // Ohne KI-Schlüssel: verständlicher Fehler
        val jpeg = java.io.ByteArrayOutputStream().also {
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", it)
        }.toByteArray()
        val r = client.submitFormWithBinaryData(
            "/api/foods/ai",
            formData {
                append("file", jpeg, Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"x.jpg\"")
                })
            },
        ) { bearerAuth(nils) }
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertTrue(r.bodyAsText().contains("Schlüssel"))
    }

    @Test
    fun backupRoundTrip() = test { client ->
        val nils = client.setupAdmin()
        val id = client.postJson<IdResponse>(
            "/api/recipes", nils,
            RecipeInput(
                title = "Kuchen", servings = 12, servingsLabel = "Stück", ingredients = listOf("500 g Mehl"),
                steps = listOf("Backen."), notes = "Lecker", nutrition = Nutrition(300.0, 5.0, 40.0, 12.0),
                categoryNames = listOf("Süßes"), favorite = true,
            ),
        ).id
        client.postJson<Unit>("/api/log/quick", nils, de.hko.kochbuch.api.LogQuickInput(20_000, "Kaffee", Nutrition(30.0)))
        val zip = client.get("/api/backup") { bearerAuth(nils) }.readRawBytes()
        assertTrue(zip.size > 100)

        // In einen frischen Server einspielen
        val dir2 = Files.createTempDirectory("kochbuch-test2").toFile()
        val app2 = KochbuchServer(dir2)
        try {
            testApplication {
                application { kochbuch(app2) }
                val c2 = createClient { install(ContentNegotiation) { json(apiJson) } }
                val token = c2.setupAdmin()
                val result = c2.submitFormWithBinaryData(
                    "/api/backup",
                    formData {
                        append("file", zip, Headers.build {
                            append(HttpHeaders.ContentDisposition, "filename=\"backup.zip\"")
                            append(HttpHeaders.ContentType, "application/zip")
                        })
                    },
                ) { bearerAuth(token) }.body<BackupImportResult>()
                assertEquals(1, result.added)
                assertEquals(1, result.logEntries)
                val r = c2.get("/api/recipes/$id") { bearerAuth(token) }.body<Recipe>()
                assertEquals("Kuchen", r.title)
                assertEquals(12, r.servings)
                assertEquals("Stück", r.servingsLabel)
                assertEquals("Lecker", r.notes)
                assertEquals(300.0, r.nutrition!!.kcal, 0.01)
                assertTrue(r.favorite)
                assertNotNull(r.categoryIds.singleOrNull())
            }
        } finally {
            app2.db.close()
            dir2.deleteRecursively()
        }
    }

    private fun Recipe.toInput() = RecipeInput(
        title = title, description = description, servings = servings, servingsLabel = servingsLabel,
        ingredients = ingredients, steps = steps, notes = notes, sourceUrl = sourceUrl, imageFile = imageFile,
        categoryIds = categoryIds, nutrition = nutrition,
    )
}
