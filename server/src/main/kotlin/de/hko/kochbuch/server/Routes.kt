package de.hko.kochbuch.server

import de.hko.kochbuch.api.AiSettings
import de.hko.kochbuch.api.AmountInput
import de.hko.kochbuch.api.BatchInput
import de.hko.kochbuch.api.CheckInput
import de.hko.kochbuch.api.DayInput
import de.hko.kochbuch.api.FavoriteFoodInput
import de.hko.kochbuch.api.FlagInput
import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.IdResponse
import de.hko.kochbuch.api.ImageResponse
import de.hko.kochbuch.api.ImportResult
import de.hko.kochbuch.api.LinkIngredientInput
import de.hko.kochbuch.api.LogEntry
import de.hko.kochbuch.api.LogFoodInput
import de.hko.kochbuch.api.LogQuickInput
import de.hko.kochbuch.api.LogRecipeInput
import de.hko.kochbuch.api.LoginRequest
import de.hko.kochbuch.api.LoginResponse
import de.hko.kochbuch.api.MoveInput
import de.hko.kochbuch.api.MqttSettings
import de.hko.kochbuch.api.NameInput
import de.hko.kochbuch.api.NewUser
import de.hko.kochbuch.api.PasswordChange
import de.hko.kochbuch.api.PlanInput
import de.hko.kochbuch.api.RecipeFromLogInput
import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.api.ServingsInput
import de.hko.kochbuch.api.SetupState
import de.hko.kochbuch.api.TextImportInput
import de.hko.kochbuch.api.UnlinkIngredientInput
import de.hko.kochbuch.api.UrlImportInput
import de.hko.kochbuch.api.User
import de.hko.kochbuch.domain.NutritionGoal
import de.hko.kochbuch.domain.OcrRecipeParser
import de.hko.kochbuch.server.importer.AiConfig
import de.hko.kochbuch.server.importer.AiProvider
import de.hko.kochbuch.server.importer.BatchImporter
import de.hko.kochbuch.server.importer.WebImporter
import de.hko.kochbuch.server.importer.toInput
import io.ktor.http.CacheControl
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.sse.sse
import io.ktor.sse.ServerSentEvent
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import java.time.LocalDate
import javax.imageio.ImageIO

private const val COOKIE = "kb_session"
private const val UPLOAD_LIMIT = 60L * 1024 * 1024

/** Blockierende Arbeit (Datenbank, Netz) nicht im Ereignis-Thread erledigen. */
private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

private fun ApplicationCall.token(): String? =
    request.headers[HttpHeaders.Authorization]?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()
        ?: request.cookies[COOKIE]

private suspend fun ApplicationCall.user(app: KochbuchServer): User =
    token()?.let { io { app.auth.userForToken(it) } } ?: throw Unauthorized()

private suspend fun ApplicationCall.admin(app: KochbuchServer): User =
    user(app).also { if (!it.admin) throw Forbidden("Nur für Admins") }

private fun ApplicationCall.setSessionCookie(token: String?) {
    response.cookies.append(
        Cookie(
            name = COOKIE,
            value = token.orEmpty(),
            maxAge = if (token == null) 0 else (Auth.SESSION_MAX_IDLE / 1000).toInt(),
            path = "/",
            httpOnly = true,
            secure = request.origin.scheme == "https",
            extensions = mapOf("SameSite" to "Lax"),
        ),
    )
}

private fun ApplicationCall.idParam(name: String = "id"): Long =
    parameters[name]?.toLongOrNull() ?: throw BadRequest("Ungültige ID")

private fun ApplicationCall.strParam(name: String = "id"): String = parameters[name] ?: throw BadRequest("ID fehlt")

private class Upload(val name: String, val bytes: ByteArray)

/** Liest Dateien und Textfelder aus einem Formular-Upload. */
private suspend fun ApplicationCall.uploads(): Pair<List<Upload>, Map<String, String>> {
    val files = mutableListOf<Upload>()
    val fields = mutableMapOf<String, String>()
    receiveMultipart(formFieldLimit = UPLOAD_LIMIT).forEachPart { part ->
        when (part) {
            is PartData.FileItem -> files += Upload(part.originalFileName ?: "datei", part.provider().readRemaining().readByteArray())
            is PartData.FormItem -> fields[part.name.orEmpty()] = part.value
            else -> Unit
        }
        part.dispose()
    }
    return files to fields
}

fun Application.routes(app: KochbuchServer) {
    routing {
        route("/api") {
            authRoutes(app)
            recipeRoutes(app)
            planRoutes(app)
            trackingRoutes(app)
            importRoutes(app)
            settingsRoutes(app)

            // Live-Benachrichtigungen über Änderungen
            sse("/events") {
                val user = call.user(app)
                val ping = launch {
                    while (true) {
                        delay(25_000)
                        send(ServerSentEvent(comments = "ping"))
                    }
                }
                try {
                    send(ServerSentEvent(data = "hello", event = "hello"))
                    app.events.flow.collect { change ->
                        if (change.userId == null || change.userId == user.id) {
                            send(ServerSentEvent(data = change.topic, event = "change"))
                        }
                    }
                } finally {
                    ping.cancel()
                }
            }
        }

        get("/images/{name}") {
            call.user(app)
            val file = app.images.file(call.strParam("name")) ?: throw NotFound("Bild nicht gefunden")
            // Dateinamen ändern sich bei jedem neuen Bild: darf lange im Cache bleiben
            call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
            call.respondFile(file)
        }

        // Weboberfläche (aus web/dist ins Jar gepackt)
        staticResources("/", "web") {
            default("index.html")
            cacheControl { file ->
                if (file.path.contains("/assets/")) listOf(CacheControl.MaxAge(31536000)) else listOf(CacheControl.NoCache(null))
            }
        }
    }
}

private fun Route.authRoutes(app: KochbuchServer) {
    get("/setup") { call.respond(SetupState(io { app.auth.needsSetup() }, app.version)) }

    // Erster Start: ersten Nutzer (Admin) anlegen
    post("/setup") {
        val req = call.receive<LoginRequest>()
        val user = io {
            synchronized(app.auth) {
                if (!app.auth.needsSetup()) throw Forbidden("Es gibt schon einen Nutzer")
                app.auth.createUser(req.name, req.password, admin = true)
            }
        }
        val token = io { app.auth.createSession(user.id, req.client) }
        if (req.client == "web") call.setSessionCookie(token)
        call.respond(LoginResponse(user, token.takeIf { req.client != "web" }))
    }

    post("/login") {
        val req = call.receive<LoginRequest>()
        val user = io { app.auth.login(req.name, req.password) }
        val token = io { app.auth.createSession(user.id, req.client) }
        if (req.client == "web") call.setSessionCookie(token)
        call.respond(LoginResponse(user, token.takeIf { req.client != "web" }))
    }

    post("/logout") {
        call.token()?.let { io { app.auth.deleteSession(it) } }
        call.setSessionCookie(null)
        call.respond(HttpStatusCode.NoContent)
    }

    get("/me") { call.respond(call.user(app)) }

    put("/me/password") {
        val user = call.user(app)
        val req = call.receive<PasswordChange>()
        io {
            if (!app.auth.verifyPassword(user.id, req.oldPassword)) throw BadRequest("Das bisherige Passwort stimmt nicht")
            app.auth.setPassword(user.id, req.newPassword)
        }
        // Alle Sitzungen wurden beendet: hier gleich neu anmelden
        val token = io { app.auth.createSession(user.id, "web") }
        if (call.request.cookies[COOKIE] != null) call.setSessionCookie(token)
        call.respond(LoginResponse(user, token.takeIf { call.request.cookies[COOKIE] == null }))
    }

    get("/users") {
        call.user(app)
        call.respond(io { app.auth.users() })
    }

    post("/users") {
        call.admin(app)
        val req = call.receive<NewUser>()
        call.respond(io { app.auth.createUser(req.name, req.password, req.admin) })
    }

    put("/users/{id}/password") {
        call.admin(app)
        val req = call.receive<PasswordChange>()
        io { app.auth.setPassword(call.idParam(), req.newPassword) }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/users/{id}") {
        val admin = call.admin(app)
        val id = call.idParam()
        if (id == admin.id) throw BadRequest("Du kannst dich nicht selbst löschen")
        io { app.auth.deleteUser(id) }
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.recipeRoutes(app: KochbuchServer) {
    get("/recipes") {
        val user = call.user(app)
        call.respond(io { app.recipes.all(user.id) })
    }

    get("/recipes/{id}") {
        val user = call.user(app)
        call.respond(io { app.recipes.get(user.id, call.strParam()) } ?: throw NotFound("Rezept nicht gefunden"))
    }

    post("/recipes") {
        val user = call.user(app)
        val input = call.receive<RecipeInput>()
        call.respond(IdResponse(io { app.recipes.save(user.id, null, input) }))
    }

    post("/recipes/from-log") {
        val user = call.user(app)
        val input = call.receive<RecipeFromLogInput>()
        call.respond(IdResponse(io { app.recipes.createFromLog(user.id, input) }))
    }

    put("/recipes/{id}") {
        val user = call.user(app)
        val input = call.receive<RecipeInput>()
        call.respond(IdResponse(io { app.recipes.save(user.id, call.strParam(), input) }))
    }

    delete("/recipes/{id}") {
        call.user(app)
        io { app.recipes.delete(call.strParam()) }
        call.respond(HttpStatusCode.NoContent)
    }

    put("/recipes/{id}/favorite") {
        val user = call.user(app)
        val req = call.receive<FlagInput>()
        io { app.recipes.setFavorite(user.id, call.strParam(), req.value) }
        call.respond(HttpStatusCode.NoContent)
    }

    put("/recipes/{id}/prefer-stated") {
        call.user(app)
        val req = call.receive<FlagInput>()
        io { app.recipes.setPreferStated(call.strParam(), req.value) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/recipes/{id}/nutrition") {
        val user = call.user(app)
        val recipe = io { app.recipes.raw(call.strParam()) } ?: throw NotFound("Rezept nicht gefunden")
        call.respond(io { app.tracking.recipeNutrition(user.id, recipe) })
    }

    put("/recipes/{id}/ingredients/link") {
        val user = call.user(app)
        val req = call.receive<LinkIngredientInput>()
        val recipe = io { app.recipes.raw(call.strParam()) } ?: throw NotFound("Rezept nicht gefunden")
        io { app.tracking.linkIngredient(user.id, recipe, req.index, req.food, req.grams) }
        call.respond(io { app.tracking.recipeNutrition(user.id, recipe) })
    }

    put("/recipes/{id}/ingredients/unlink") {
        val user = call.user(app)
        val req = call.receive<UnlinkIngredientInput>()
        val recipe = io { app.recipes.raw(call.strParam()) } ?: throw NotFound("Rezept nicht gefunden")
        io { app.tracking.unlinkIngredient(recipe, req.index) }
        call.respond(io { app.tracking.recipeNutrition(user.id, recipe) })
    }

    post("/images") {
        call.user(app)
        val (files, _) = call.uploads()
        val file = files.firstOrNull() ?: throw BadRequest("Kein Bild hochgeladen")
        call.respond(ImageResponse(io { app.images.save(file.bytes) }))
    }

    get("/categories") {
        call.user(app)
        call.respond(io { app.recipes.categories() })
    }

    post("/categories") {
        call.user(app)
        val req = call.receive<NameInput>()
        call.respond(IdResponse(io { app.recipes.addCategory(req.name) }.toString()))
    }

    put("/categories/{id}") {
        call.user(app)
        val req = call.receive<NameInput>()
        io { app.recipes.renameCategory(call.idParam(), req.name) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/categories/{id}/move") {
        call.user(app)
        val req = call.receive<MoveInput>()
        io { app.recipes.moveCategory(call.idParam(), req.delta) }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/categories/{id}") {
        call.user(app)
        io { app.recipes.deleteCategory(call.idParam()) }
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.planRoutes(app: KochbuchServer) {
    get("/plan") {
        call.user(app)
        call.respond(io { app.recipes.plan() })
    }

    post("/plan") {
        call.user(app)
        val req = call.receive<PlanInput>()
        call.respond(IdResponse(io { app.recipes.addToPlan(req.recipeId, req.note) }.toString()))
    }

    delete("/plan") {
        call.user(app)
        io { app.recipes.clearPlan() }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/plan/{id}") {
        call.user(app)
        io { app.recipes.removeFromPlan(call.idParam()) }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/plan/recipe/{id}") {
        call.user(app)
        io { app.recipes.removeRecipeFromPlan(call.strParam()) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/plan/{id}/move") {
        call.user(app)
        val req = call.receive<MoveInput>()
        io { app.recipes.movePlanEntry(call.idParam(), req.delta) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/shopping") {
        call.user(app)
        call.respond(io { app.recipes.shopping() })
    }

    put("/shopping/servings/{id}") {
        call.user(app)
        val req = call.receive<ServingsInput>()
        io { app.recipes.setShoppingServings(call.strParam(), req.servings) }
        call.respond(io { app.recipes.shopping() })
    }

    put("/shopping/checked") {
        call.user(app)
        val req = call.receive<CheckInput>()
        io { app.recipes.setChecked(req.key, req.checked) }
        call.respond(io { app.recipes.shopping() })
    }

    delete("/shopping/checked") {
        call.user(app)
        io { app.recipes.clearChecked() }
        call.respond(io { app.recipes.shopping() })
    }
}

private fun Route.trackingRoutes(app: KochbuchServer) {
    // ---- Lebensmittel ----
    get("/foods") {
        val user = call.user(app)
        val q = call.request.queryParameters["q"]
        call.respond(
            io {
                when (call.request.queryParameters["list"]) {
                    "custom" -> app.tracking.customFoods(user.id)
                    "recent" -> app.tracking.recentFoods(user.id)
                    "favorites" -> app.tracking.favoriteFoods(user.id)
                    "own" -> app.tracking.ownAndFavoriteFoods(user.id)
                    else -> if (q != null) app.tracking.searchFoods(user.id, q) else app.tracking.allFoods(user.id)
                }
            },
        )
    }

    get("/foods/{id}") {
        val user = call.user(app)
        call.respond(io { app.tracking.food(user.id, call.idParam()) } ?: throw NotFound("Lebensmittel nicht gefunden"))
    }

    /** Ausführliche Angaben; bei Produkten von Open Food Facts beim ersten Öffnen nachgeladen. */
    get("/foods/{id}/details") {
        val user = call.user(app)
        val id = call.idParam()
        call.respond(io { app.tracking.foodDetails(user.id, id) { code -> app.off.details(code) } })
    }

    /** Fotos einer Verpackung (vorne, hinten): KI liest das Lebensmittel aus. Wird noch nicht gespeichert. */
    post("/foods/ai") {
        val user = call.user(app)
        val (files, fields) = call.uploads()
        if (files.isEmpty()) throw BadRequest("Keine Fotos hochgeladen")
        if (files.size > 4) throw BadRequest("Höchstens 4 Fotos")
        val barcode = fields["barcode"]?.filter { it.isDigit() }?.ifEmpty { null }
        call.respond(
            io {
                val images = files.map {
                    runCatching { ImageIO.read(it.bytes.inputStream()) }.getOrNull()
                        ?: throw BadRequest("„${it.name}“ ist kein lesbares Bild (bitte JPEG oder PNG)")
                }
                val d = app.ai.foodFromImages(app.aiConfig(user.id), images)
                d.copy(food = d.food.copy(barcode = barcode ?: d.food.barcode))
            },
        )
    }

    /** Eigenes Lebensmittel mit Zutaten, Allergenen usw. speichern. */
    post("/foods/details") {
        val user = call.user(app)
        val details = call.receive<FoodDetails>()
        val id = io { app.tracking.saveFoodWithDetails(user.id, details) }
        call.respond(io { app.tracking.food(user.id, id) }!!)
    }

    post("/foods") {
        val user = call.user(app)
        val food = call.receive<Food>()
        val id = io { app.tracking.saveFood(user.id, food) }
        call.respond(io { app.tracking.food(user.id, id) }!!)
    }

    delete("/foods/{id}") {
        call.user(app)
        io { app.tracking.deleteFood(call.idParam()) }
        call.respond(HttpStatusCode.NoContent)
    }

    put("/foods/favorite") {
        val user = call.user(app)
        val req = call.receive<FavoriteFoodInput>()
        call.respond(io { app.tracking.setFoodFavorite(user.id, req.food, req.favorite) })
    }

    /** Barcode: erst gespeicherte Lebensmittel, dann Open Food Facts (Treffer ist dann noch nicht gespeichert). */
    get("/foods/barcode/{code}") {
        val user = call.user(app)
        val code = call.strParam("code").filter { it.isDigit() }
        val food = io { app.tracking.foodByBarcode(user.id, code) ?: app.off.byBarcode(code) }
            ?: throw NotFound("Produkt nicht gefunden")
        call.respond(food)
    }

    get("/off/search") {
        call.user(app)
        val q = call.request.queryParameters["q"].orEmpty().trim()
        if (q.length < 2) throw BadRequest("Bitte mindestens 2 Zeichen eingeben")
        call.respond(io { app.off.search(q) })
    }

    // ---- Tagebuch ----
    get("/log") {
        val user = call.user(app)
        val day = call.request.queryParameters["day"]?.toLongOrNull() ?: LocalDate.now().toEpochDay()
        call.respond(io { app.tracking.day(user.id, day) })
    }

    get("/log/totals") {
        val user = call.user(app)
        val from = call.request.queryParameters["from"]?.toLongOrNull() ?: throw BadRequest("from fehlt")
        val to = call.request.queryParameters["to"]?.toLongOrNull() ?: throw BadRequest("to fehlt")
        call.respond(io { app.tracking.totals(user.id, from, to) })
    }

    post("/log/food") {
        val user = call.user(app)
        val req = call.receive<LogFoodInput>()
        io { app.tracking.logFood(user.id, req.day, req.food, req.grams, req.others, user.name) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/log/recipe") {
        val user = call.user(app)
        val req = call.receive<LogRecipeInput>()
        val recipe = io { app.recipes.raw(req.recipeId) } ?: throw NotFound("Rezept nicht gefunden")
        io { app.tracking.logRecipe(user.id, req.day, recipe, req.percent, req.servings, req.others, user.name) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/log/quick") {
        val user = call.user(app)
        val req = call.receive<LogQuickInput>()
        io { app.tracking.logQuick(user.id, req.day, req.name, req.nutrition) }
        call.respond(HttpStatusCode.NoContent)
    }

    post("/log/restore") {
        val user = call.user(app)
        val entry = call.receive<LogEntry>()
        io { app.tracking.restoreEntry(user.id, entry) }
        call.respond(HttpStatusCode.NoContent)
    }

    put("/log/{id}/amount") {
        val user = call.user(app)
        val req = call.receive<AmountInput>()
        io { app.tracking.changeAmount(user.id, call.idParam(), req.amount) }
        call.respond(HttpStatusCode.NoContent)
    }

    put("/log/{id}/day") {
        val user = call.user(app)
        val req = call.receive<DayInput>()
        io { app.tracking.moveEntry(user.id, call.idParam(), req.day) }
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/log/{id}") {
        val user = call.user(app)
        io { app.tracking.deleteEntry(user.id, call.idParam()) }
        call.respond(HttpStatusCode.NoContent)
    }

    get("/goal") {
        val user = call.user(app)
        call.respond(io { app.tracking.goal(user.id) })
    }

    put("/goal") {
        val user = call.user(app)
        val goal = call.receive<NutritionGoal>()
        io { app.tracking.setGoal(user.id, goal) }
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.importRoutes(app: KochbuchServer) {
    /** Entwurf mit Kategorie-Vorschlag und Hinweis, falls der Link schon gespeichert ist. */
    fun result(draft: RecipeInput): ImportResult {
        val categoryIds = (app.recipes.guessCategoryIds(draft.title, draft.categoryNames) +
            app.recipes.matchCategoryIds(draft.categoryNames)).distinct()
        return ImportResult(
            draft = draft.copy(categoryIds = categoryIds, categoryNames = emptyList()),
            existingId = draft.sourceUrl?.let { app.recipes.findBySourceUrl(it) },
        )
    }

    post("/import/url") {
        val user = call.user(app)
        val req = call.receive<UrlImportInput>()
        call.respond(
            io {
                val categories = app.recipes.categories().map { it.name }
                result(app.web.import(req.url, categories, app.aiConfig(user.id)))
            },
        )
    }

    /** HTML, das ein Browser auf dem Gerät geladen hat (für Seiten, die Server-Abrufe blocken). */
    post("/import/html") {
        call.user(app)
        val (_, fields) = call.uploads()
        val url = WebImporter.normalize(fields["url"] ?: throw BadRequest("url fehlt"))
        val html = fields["html"] ?: throw BadRequest("html fehlt")
        call.respond(io { result(app.web.fromHtml(html, url) ?: throw BadRequest("Auf dieser Seite wurde kein Rezept erkannt")) })
    }

    /** Fotos (mehrere Seiten eines Rezepts): mit KI oder kostenloser Texterkennung. */
    post("/import/images") {
        val user = call.user(app)
        val (files, fields) = call.uploads()
        if (files.isEmpty()) throw BadRequest("Keine Fotos hochgeladen")
        val useAi = fields["useAi"] == "true"
        call.respond(
            io {
                val pages = files.map {
                    runCatching { ImageIO.read(it.bytes.inputStream()) }.getOrNull()
                        ?: throw BadRequest("„${it.name}“ ist kein lesbares Bild (bitte JPEG oder PNG)")
                }
                val categories = app.recipes.categories().map { it.name }
                val draft = if (useAi) app.ai.recipeFromImages(app.aiConfig(user.id), pages, categories) else app.ocr.scan(pages)
                result(draft)
            },
        )
    }

    post("/import/pdf") {
        val user = call.user(app)
        val (files, fields) = call.uploads()
        val file = files.firstOrNull() ?: throw BadRequest("Keine PDF hochgeladen")
        val useAi = fields["useAi"] == "true"
        call.respond(
            io {
                val categories = app.recipes.categories().map { it.name }
                result(app.pdf.import(file.bytes, file.name, app.aiConfig(user.id).takeIf { useAi }, categories))
            },
        )
    }

    /** Eingefügter Text (z. B. aus einer Nachricht). */
    post("/import/text") {
        val user = call.user(app)
        val req = call.receive<TextImportInput>()
        if (req.text.isBlank()) throw BadRequest("Bitte Text einfügen")
        call.respond(
            io {
                val draft = if (req.useAi) {
                    app.ai.recipeFromText(app.aiConfig(user.id), req.text, app.recipes.categories().map { it.name })
                } else {
                    OcrRecipeParser.parseText(req.text).toInput()
                }
                result(draft)
            },
        )
    }

    // ---- Sammel-Import ----
    get("/batch") {
        val user = call.user(app)
        call.respond(app.batch.state(user.id))
    }

    post("/batch") {
        val user = call.user(app)
        val started = if (call.request.headers[HttpHeaders.ContentType]?.startsWith("multipart/") == true) {
            val (files, fields) = call.uploads()
            val links = fields["links"].orEmpty().lines()
            app.batch.start(user.id, links, files.map { BatchImporter.Pdf(it.name, it.bytes) }, fields["useAi"] == "true")
        } else {
            val req = call.receive<BatchInput>()
            app.batch.start(user.id, req.links, emptyList(), req.useAi)
        }
        if (!started) throw Conflict("Es läuft schon ein Sammel-Import (oder die Liste ist leer)")
        call.respond(app.batch.state(user.id))
    }

    post("/batch/cancel") {
        val user = call.user(app)
        app.batch.cancel(user.id)
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/batch") {
        val user = call.user(app)
        app.batch.clear(user.id)
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.settingsRoutes(app: KochbuchServer) {
    get("/settings/ai/providers") {
        call.user(app)
        call.respond(AiProvider.entries.map { it.info() })
    }

    get("/settings/ai") {
        val user = call.user(app)
        call.respond(io { app.aiConfig(user.id).toSettings() })
    }

    put("/settings/ai") {
        val user = call.user(app)
        val req = call.receive<AiSettings>()
        io {
            val values = mutableMapOf(
                AiConfig.KEY_PROVIDER to AiProvider.fromId(req.provider).id,
                AiConfig.KEY_MODEL to req.model.trim(),
                AiConfig.KEY_BASE_URL to req.baseUrl.trim(),
            )
            // Leer oder maskiert = Schlüssel unverändert lassen; "-" = löschen
            val key = req.apiKey.trim()
            when {
                key == "-" -> values[AiConfig.KEY_API] = ""
                key.isNotEmpty() && !key.startsWith("…") -> values[AiConfig.KEY_API] = key
            }
            app.tracking.putSettings(user.id, values)
        }
        call.respond(io { app.aiConfig(user.id).toSettings() })
    }

    // ---- Home Assistant (MQTT), für den ganzen Server ----
    get("/settings/mqtt") {
        call.admin(app)
        call.respond(io { app.homeAssistant.settings() })
    }

    put("/settings/mqtt") {
        call.admin(app)
        val req = call.receive<MqttSettings>()
        call.respond(io { app.homeAssistant.save(req) })
    }

    post("/settings/mqtt/send") {
        call.admin(app)
        call.respond(io { app.homeAssistant.send() })
    }

    // ---- Sicherung ----
    get("/backup") {
        val user = call.user(app)
        val name = "kochbuch-${LocalDate.now()}.zip"
        call.response.header(
            HttpHeaders.ContentDisposition,
            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, name).toString(),
        )
        call.respondOutputStream(ContentType.parse("application/zip")) { app.backup.export(user.id, this) }
    }

    post("/backup") {
        val user = call.user(app)
        val result = if (call.request.headers[HttpHeaders.ContentType]?.startsWith("multipart/") == true) {
            val (files, _) = call.uploads()
            val file = files.firstOrNull() ?: throw BadRequest("Keine Datei hochgeladen")
            io { app.backup.import(user.id, file.bytes.inputStream()) }
        } else {
            val stream = call.receiveStream()
            io { app.backup.import(user.id, stream) }
        }
        call.respond(result)
    }
}
