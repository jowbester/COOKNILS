package de.hko.kochbuch.server

import de.hko.kochbuch.api.ErrorResponse
import de.hko.kochbuch.server.importer.AiClient
import de.hko.kochbuch.server.importer.AiConfig
import de.hko.kochbuch.server.importer.Backup
import de.hko.kochbuch.server.importer.BatchImporter
import de.hko.kochbuch.server.importer.Ocr
import de.hko.kochbuch.server.importer.Bls
import de.hko.kochbuch.server.importer.OpenFoodFacts
import de.hko.kochbuch.server.importer.PdfImporter
import de.hko.kochbuch.server.importer.WebImporter
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.deflate
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.matchContentType
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.sse.SSE
import io.ktor.http.ContentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Alle Bausteine des Servers. */
class KochbuchServer(dataDir: File, val version: String = VERSION) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val db = Db(File(dataDir, "kochbuch.db"))
    val events = Events()
    val auth = Auth(db)
    val images = Images(File(dataDir, "images"), http)
    val recipes = RecipeStore(db, images, events)
    val bls = Bls.load()
    val tracking = TrackingStore(db, events, bls).also { recipes.tracking = it }
    val ai = AiClient(http)
    val ocr = Ocr(System.getenv("KOCHBUCH_TESSERACT") ?: "tesseract")
    val web = WebImporter(http, ai)
    val pdf = PdfImporter(images, ocr, ai)
    val off = OpenFoodFacts(http)
    val backup = Backup(recipes, tracking, images)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val batch = BatchImporter(scope, recipes, web, pdf, events) { aiConfig(it) }
    val homeAssistant = HomeAssistant(db, auth, tracking, version)

    fun aiConfig(userId: Long) = AiConfig.from(tracking.settings(userId))

    fun cleanup() = runCatching { images.cleanup(recipes.usedImages()) }

    companion object {
        val VERSION: String = KochbuchServer::class.java.`package`?.implementationVersion ?: "dev"
    }
}

val apiJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

fun Application.kochbuch(app: KochbuchServer) {
    val log = LoggerFactory.getLogger("Kochbuch")

    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("Referrer-Policy", "same-origin")
        header("X-Frame-Options", "DENY")
    }
    // Hinter einem Reverse-Proxy (Caddy, Nginx Proxy Manager): HTTPS richtig erkennen
    install(XForwardedHeaders)
    install(CallLogging) {
        level = Level.INFO
        filter { it.request.path().startsWith("/api") && it.request.path() != "/api/events" }
    }
    install(Compression) {
        gzip { matchContentType(ContentType.Application.Json, ContentType.Text.Any, ContentType.Application.JavaScript) }
        deflate { matchContentType(ContentType.Application.Json, ContentType.Text.Any) }
    }
    install(ContentNegotiation) { json(apiJson) }
    install(SSE)
    install(StatusPages) {
        exception<BadRequest> { call, e -> call.respond(HttpStatusCode.BadRequest, ErrorResponse(e.message.orEmpty())) }
        exception<Unauthorized> { call, e -> call.respond(HttpStatusCode.Unauthorized, ErrorResponse(e.message.orEmpty())) }
        exception<Forbidden> { call, e -> call.respond(HttpStatusCode.Forbidden, ErrorResponse(e.message.orEmpty())) }
        exception<NotFound> { call, e -> call.respond(HttpStatusCode.NotFound, ErrorResponse(e.message.orEmpty())) }
        exception<Conflict> { call, e -> call.respond(HttpStatusCode.Conflict, ErrorResponse(e.message.orEmpty())) }
        exception<TooManyRequests> { call, e -> call.respond(HttpStatusCode.TooManyRequests, ErrorResponse(e.message.orEmpty())) }
        // Import-Fehler (Webseite, KI, Open Food Facts): Meldung an die Oberfläche weitergeben
        exception<IOException> { call, e ->
            call.respond(HttpStatusCode.UnprocessableEntity, ErrorResponse(e.message ?: "Fehler beim Abruf"))
        }
        exception<io.ktor.server.plugins.BadRequestException> { call, e ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Ungültige Anfrage: ${e.cause?.message ?: e.message}"))
        }
        exception<Throwable> { call, e ->
            log.error("Fehler bei ${call.request.path()}", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Interner Fehler: ${e.message}"))
        }
    }
    routes(app)
}

fun main() {
    val dataDir = File(System.getenv("KOCHBUCH_DATA") ?: "data").absoluteFile
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val app = KochbuchServer(dataDir)
    app.cleanup()
    app.homeAssistant.start(app.scope)
    val log = LoggerFactory.getLogger("Kochbuch")
    log.info("Kochbuch-Server ${app.version} – Daten in $dataDir, Port $port, Texterkennung: ${if (app.ocr.available) "ja" else "nein"}")
    embeddedServer(Netty, port = port, host = "0.0.0.0") { kochbuch(app) }.start(wait = true)
}
