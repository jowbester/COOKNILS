package de.hko.kochbuch.server

import de.hko.kochbuch.api.BackupImportResult
import de.hko.kochbuch.api.Category
import de.hko.kochbuch.api.DayTotal
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.IdResponse
import de.hko.kochbuch.api.LinkIngredientInput
import de.hko.kochbuch.api.LogEntry
import de.hko.kochbuch.api.LogFoodInput
import de.hko.kochbuch.api.LogRecipeInput
import de.hko.kochbuch.api.LoginRequest
import de.hko.kochbuch.api.LoginResponse
import de.hko.kochbuch.api.NewUser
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
        val foodsAnna = client.get("/api/foods?q=apf") { bearerAuth(anna) }.body<List<Food>>()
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
        val food = client.get("/api/foods?q=apfel") { bearerAuth(nils) }.body<List<Food>>().single()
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
