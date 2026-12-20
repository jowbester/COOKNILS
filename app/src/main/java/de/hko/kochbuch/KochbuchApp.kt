package de.hko.kochbuch

import android.app.Application
import android.net.Uri
import coil.ImageLoader
import coil.ImageLoaderFactory
import de.hko.kochbuch.data.Api
import de.hko.kochbuch.data.Backup
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.Live
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.data.RecipeRepository
import de.hko.kochbuch.data.ServerSettings
import de.hko.kochbuch.data.Settings
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.importer.BatchImporter
import de.hko.kochbuch.importer.Importer
import de.hko.kochbuch.importer.OcrScanner
import de.hko.kochbuch.importer.WebViewFetcher
import de.hko.kochbuch.ui.UiErrors
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Etwas, das von außen in die App kommt (Teilen-Menü). */
sealed interface Incoming {
    data class Link(val url: String) : Incoming
    data class Images(val uris: List<Uri>) : Incoming
    data class Pdfs(val uris: List<Uri>) : Incoming
}

class AppContainer(app: Application) {
    /** Läuft unabhängig von Bildschirmen */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> UiErrors.report(e) },
    )

    /** Verbindung zum Kochbuch-Server; abgelaufene Anmeldung führt zurück zum Anmelde-Bildschirm. */
    val api: Api = Api(onUnauthorized = { appScope.launch { server.clearToken() } })
    val server = ServerSettings(app, api)
    val live = Live(api, appScope)

    val images = ImageStore(app, api)
    val repository = RecipeRepository(api, live, images, appScope)
    val settings = Settings(api, live)
    val tracking = TrackingRepository(api, live)

    /** Im Tracking gewählter Tag (LocalDate.toEpochDay) */
    val trackingDay = MutableStateFlow(TrackingRepository.today())

    /** Texterkennung auf dem Handy (kostenlos, offline) */
    val ocr = OcrScanner(app)
    val importer = Importer(app, api, WebViewFetcher(app))
    val batch = BatchImporter(app, api, live, appScope)
    val backup = Backup(app, api)

    /** Entwurf, der an den Editor übergeben wird (nach Import/Scan). */
    val pendingDraft = MutableStateFlow<RecipeDraft?>(null)

    /** Fotos, die an den Scan-Bildschirm übergeben werden. */
    val pendingScanImages = MutableStateFlow<List<Uri>>(emptyList())

    /** PDFs, die an den Sammel-Import übergeben werden. */
    val pendingBatchPdfs = MutableStateFlow<List<Uri>>(emptyList())

    /** Geteilter Link/Fotos, auf die die Navigation reagiert. */
    val incoming = MutableStateFlow<Incoming?>(null)
}

class KochbuchApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Rezeptbilder kommen vom Server: über denselben HTTP-Client (mit Anmelde-Token) laden. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { container.api.http }
            .crossfade(true)
            .build()
}
