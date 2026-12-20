package de.hko.kochbuch.importer

import android.content.Context
import android.net.Uri
import de.hko.kochbuch.api.ImportResult
import de.hko.kochbuch.api.UrlImportInput
import de.hko.kochbuch.data.Api
import de.hko.kochbuch.data.ApiException
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.data.toDraft
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** Importe laufen auf dem Server; das Handy liefert Fotos oder (falls nötig) die geladene Webseite. */
class Importer(
    private val context: Context,
    private val api: Api,
    private val webView: WebViewFetcher,
) {
    /** Ergebnis eines Imports; [existingId] = Rezept mit diesem Link gibt es schon. */
    data class Result(val draft: RecipeDraft, val existingId: String? = null)

    private fun ImportResult.toResult() = Result(draft.toDraft(), existingId)

    /**
     * Rezept von einer Webseite. Blockt die Seite den Server, lädt das Handy sie wie ein
     * normaler Browser und schickt das HTML zum Auswerten.
     */
    suspend fun importUrl(url: String): Result {
        val first = try {
            return api.post<UrlImportInput, ImportResult>("api/import/url", UrlImportInput(url)).toResult()
        } catch (e: ApiException) {
            if (e.code == 0 || e.code == 401) throw e
            e
        }
        val html = runCatching { webView.fetchHtml(url) }.getOrNull()
        if (html.isNullOrBlank()) throw first
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("url", url)
            .addFormDataPart("html", html)
            .build()
        return try {
            api.upload<ImportResult>("api/import/html", body).toResult()
        } catch (e: ApiException) {
            throw if (e.code == 0) e else first
        }
    }

    /** Fotos (mehrere Seiten eines Rezepts) mit KI auf dem Server auslesen. */
    suspend fun importPhotosWithAi(uris: List<Uri>): Result {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("useAi", "true")
        uris.forEachIndexed { i, uri ->
            val bytes = ImageStore.jpeg(context, uri, 2400, quality = 88)
            body.addFormDataPart("image", "seite${i + 1}.jpg", bytes.toRequestBody(Api.JPEG))
        }
        return api.upload<ImportResult>("api/import/images", body.build()).toResult()
    }
}
