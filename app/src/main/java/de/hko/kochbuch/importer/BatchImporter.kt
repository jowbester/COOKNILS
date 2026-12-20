package de.hko.kochbuch.importer

import android.content.Context
import android.net.Uri
import de.hko.kochbuch.api.BatchState
import de.hko.kochbuch.data.Api
import de.hko.kochbuch.data.ApiException
import de.hko.kochbuch.data.Live
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Sammel-Import: Der Server liest viele Links und/oder PDFs nacheinander ein und speichert sie direkt.
 * Läuft auf dem Server weiter, auch wenn die App geschlossen wird.
 */
class BatchImporter(
    private val context: Context,
    private val api: Api,
    private val live: Live,
    private val scope: CoroutineScope,
) {
    enum class Status { WAITING, RUNNING, DONE, SKIPPED, FAILED }

    data class Item(
        val label: String,
        val status: Status = Status.WAITING,
        val message: String = "",
        val recipeId: String? = null,
    )

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    init {
        scope.launch {
            live.watch(Live.BATCH) { api.get<BatchState>("api/batch") }.collect { apply(it) }
        }
        // Falls die Live-Verbindung fehlt: während des Imports regelmäßig nachsehen
        scope.launch {
            while (true) {
                delay(4_000)
                if (_running.value) live.touch(Live.BATCH)
            }
        }
    }

    private fun apply(state: BatchState) {
        _running.value = state.running
        _items.value = state.items.map {
            Item(
                label = it.label,
                status = runCatching { Status.valueOf(it.status) }.getOrDefault(Status.WAITING),
                message = it.message,
                recipeId = it.recipeId,
            )
        }
        if (!state.running && state.items.any { it.status == "DONE" }) live.touch(Live.RECIPES)
    }

    /** Startet den Import; false, wenn gerade schon einer läuft oder nichts zu tun ist. */
    suspend fun start(links: List<String>, pdfs: List<Pair<Uri, String>>, useAi: Boolean): Boolean {
        val list = links.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (list.isEmpty() && pdfs.isEmpty()) return false
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("links", list.joinToString("\n"))
            .addFormDataPart("useAi", useAi.toString())
        withContext(Dispatchers.IO) {
            pdfs.forEach { (uri, name) ->
                val bytes = context.contentResolver.openInputStream(uri).use {
                    requireNotNull(it) { "„$name“ kann nicht gelesen werden" }.readBytes()
                }
                body.addFormDataPart("pdf", name, bytes.toRequestBody(Api.PDF))
            }
        }
        return try {
            apply(api.upload<BatchState>("api/batch", body.build()))
            true
        } catch (e: ApiException) {
            if (e.code == 409) false else throw e
        }
    }

    fun cancel() {
        scope.launch {
            runCatching { api.call("POST", "api/batch/cancel", ByteArray(0).toRequestBody(null)) }
            live.touch(Live.BATCH)
        }
    }

    fun clear() {
        if (_running.value) return
        _items.value = emptyList()
        scope.launch {
            runCatching { api.delete("api/batch") }
            live.touch(Live.BATCH)
        }
    }
}
