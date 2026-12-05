package de.hko.kochbuch

import android.app.Application
import android.net.Uri
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.KochbuchDatabase
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.data.RecipeRepository
import de.hko.kochbuch.data.Settings
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.importer.OpenFoodFacts
import de.hko.kochbuch.importer.BackupManager
import de.hko.kochbuch.importer.AiClient
import de.hko.kochbuch.importer.BatchImporter
import de.hko.kochbuch.importer.OcrScanner
import de.hko.kochbuch.importer.PdfImporter
import de.hko.kochbuch.importer.WebImporter
import de.hko.kochbuch.importer.WebViewFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Etwas, das von außen in die App kommt (Teilen-Menü). */
sealed interface Incoming {
    data class Link(val url: String) : Incoming
    data class Images(val uris: List<Uri>) : Incoming
    data class Pdfs(val uris: List<Uri>) : Incoming
}

class AppContainer(app: Application) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val db = KochbuchDatabase.create(app)
    val images = ImageStore(app, http)
    val repository = RecipeRepository(db, images)
    val settings = Settings(app)
    val openFoodFacts = OpenFoodFacts(http)
    val tracking = TrackingRepository(db, openFoodFacts)

    /** Im Tracking gewählter Tag (LocalDate.toEpochDay) */
    val trackingDay = MutableStateFlow(TrackingRepository.today())
    val ai = AiClient(app, http, settings)
    val webImporter = WebImporter(http, ai, WebViewFetcher(app))
    val ocr = OcrScanner(app)
    val pdfImporter = PdfImporter(app, ocr, ai)

    /** Läuft unabhängig von Bildschirmen (z. B. Sammel-Import) */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val batch = BatchImporter(appScope, repository, webImporter, pdfImporter)
    val backup = BackupManager(app, repository, tracking, settings)

    /** Entwurf, der an den Editor übergeben wird (nach Import/Scan). */
    val pendingDraft = MutableStateFlow<RecipeDraft?>(null)

    /** Fotos, die an den Scan-Bildschirm übergeben werden. */
    val pendingScanImages = MutableStateFlow<List<Uri>>(emptyList())

    /** PDFs, die an den Sammel-Import übergeben werden. */
    val pendingBatchPdfs = MutableStateFlow<List<Uri>>(emptyList())

    /** Geteilter Link/Fotos, auf die die Navigation reagiert. */
    val incoming = MutableStateFlow<Incoming?>(null)
}

class KochbuchApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
