package de.hko.kochbuch.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import kotlin.coroutines.resume

/**
 * Live-Benachrichtigungen vom Server (Server-Sent Events): Wenn jemand etwas ändert,
 * meldet der Server den Bereich (z. B. "plan"), und alle Bildschirme, die ihn zeigen, laden neu.
 */
class Live(private val api: Api, private val scope: CoroutineScope) {
    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val changes: SharedFlow<String> = _changes

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private var job: Job? = null

    /** Verbindet sich (wieder), solange die App sichtbar ist. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var wait = 1_000L
            while (isActive) {
                if (api.baseUrl == null || api.token == null) {
                    delay(1_000)
                    continue
                }
                val hadHello = try {
                    listen()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                _connected.value = false
                wait = if (hadHello) 1_000L else (wait * 2).coerceAtMost(30_000L)
                delay(wait)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _connected.value = false
    }

    /** Eigene Änderung: betroffene Bildschirme sofort neu laden (auch ohne Live-Verbindung). */
    fun touch(vararg topics: String) {
        topics.forEach { _changes.tryEmit(it) }
    }

    /** Lädt alles neu, z. B. nach dem Anmelden. */
    fun refreshAll() = touch(ALL)

    /** Wartet, bis die Verbindung endet. true = sie war zwischendurch aufgebaut. */
    private suspend fun listen(): Boolean {
        val request = Request.Builder().url(api.url("api/events")).header("Accept", "text/event-stream").build()
        return suspendCancellableCoroutine { cont -> listen(request, cont) }
    }

    private fun listen(request: Request, cont: kotlinx.coroutines.CancellableContinuation<Boolean>) {
        var hello = false
        val source = EventSources.createFactory(api.streamHttp).newEventSource(
            request,
            object : EventSourceListener() {
                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    when (type) {
                        "hello" -> {
                            hello = true
                            _connected.value = true
                            // Was während der Unterbrechung passiert ist, ist unbekannt: alles neu laden
                            _changes.tryEmit(ALL)
                        }
                        "change" -> _changes.tryEmit(data)
                    }
                }

                override fun onClosed(eventSource: EventSource) {
                    if (cont.isActive) cont.resume(hello)
                }

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    Log.i(TAG, "Live-Verbindung getrennt: ${response?.code ?: t?.message}")
                    if (cont.isActive) cont.resume(hello)
                }
            },
        )
        cont.invokeOnCancellation { source.cancel() }
    }

    /**
     * Lädt Daten mit [load] und lädt neu, sobald sich einer der [topics] ändert.
     * Fehler (z. B. Server nicht erreichbar) werden übersprungen; beim nächsten Anlass wird es neu versucht.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> watch(vararg topics: String, load: suspend () -> T): Flow<T> =
        changes
            .onSubscription { emit(ALL) }
            .filter { it == ALL || it in topics }
            .mapLatest { runCatching { load() } }
            .transform { result ->
                result.onSuccess { emit(it) }
                    .onFailure { Log.w(TAG, "Laden fehlgeschlagen (${topics.joinToString()}): ${it.message}") }
            }

    companion object {
        private const val TAG = "Kochbuch"
        const val ALL = "*"
        const val RECIPES = "recipes"
        const val CATEGORIES = "categories"
        const val PLAN = "plan"
        const val SHOPPING = "shopping"
        const val FOODS = "foods"
        const val LOG = "log"
        const val BATCH = "batch"

        /** Nur lokal (der Server meldet diese Bereiche nicht) */
        const val GOAL = "goal"
        const val AI = "ai"
    }
}
