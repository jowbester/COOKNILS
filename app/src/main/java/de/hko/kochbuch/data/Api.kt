package de.hko.kochbuch.data

import de.hko.kochbuch.api.ErrorResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fehler vom Server ([code] = HTTP-Status) oder keine Verbindung ([code] = 0). */
class ApiException(val code: Int, message: String) : IOException(message)

/**
 * Verbindung zum Kochbuch-Server. Adresse und Anmelde-Token kommen aus [ServerSettings];
 * das Token wird an jede Anfrage an diesen Server angehängt (auch an Bilder).
 */
class Api(private val onUnauthorized: () -> Unit) {
    @Volatile var baseUrl: HttpUrl? = null
        private set

    @Volatile var token: String? = null
        private set

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    /** Für API und Bilder (Coil): hängt das Token an Anfragen an den eigenen Server an. */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // Importe mit KI oder Texterkennung dauern auf dem Server eine Weile
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            val base = baseUrl
            val t = token
            if (t != null && base != null && request.url.host == base.host && request.url.port == base.port) {
                chain.proceed(request.newBuilder().header("Authorization", "Bearer $t").build())
            } else {
                chain.proceed(request)
            }
        }
        .build()

    /** Für Live-Benachrichtigungen: Verbindung bleibt offen. */
    val streamHttp: OkHttpClient = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()

    fun configure(server: String?, token: String?) {
        baseUrl = server?.let { normalizeServer(it) }
        this.token = token
    }

    fun url(path: String): HttpUrl {
        val base = baseUrl ?: throw ApiException(0, "Kein Server eingestellt")
        return base.resolve(path.trimStart('/')) ?: throw ApiException(0, "Ungültige Adresse: $path")
    }

    /** Adresse eines Rezeptbilds (für Coil). */
    fun imageUrl(name: String): String? = baseUrl?.resolve("images/$name")?.toString()

    // ---- Anfragen ----

    suspend fun call(method: String, path: String, body: RequestBody? = null): String =
        execute(Request.Builder().url(url(path)).method(method, body).build()) { it.body?.string().orEmpty() }

    suspend fun <T> execute(request: Request, read: (Response) -> T): T = withContext(Dispatchers.IO) {
        val response = try {
            http.newCall(request).await()
        } catch (e: IOException) {
            throw ApiException(0, "Server nicht erreichbar (${e.message ?: e.javaClass.simpleName})")
        }
        response.use {
            if (!it.isSuccessful) {
                val text = it.body?.string().orEmpty()
                val message = runCatching { json.decodeFromString<ErrorResponse>(text).error }.getOrNull()
                    ?: "Fehler ${it.code}"
                if (it.code == 401 && !request.url.encodedPath.endsWith("/api/login")) onUnauthorized()
                throw ApiException(it.code, message)
            }
            read(it)
        }
    }

    suspend inline fun <reified T> get(path: String): T = decode(call("GET", path))

    suspend inline fun <reified B, reified T> post(path: String, body: B): T = decode(call("POST", path, encode(body)))

    suspend inline fun <reified B, reified T> put(path: String, body: B): T = decode(call("PUT", path, encode(body)))

    suspend fun delete(path: String) {
        call("DELETE", path)
    }

    /** Ohne Antwort-Inhalt (204). */
    suspend inline fun <reified B> send(method: String, path: String, body: B) {
        call(method, path, encode(body))
    }

    suspend inline fun <reified T> upload(path: String, body: MultipartBody): T = decode(call("POST", path, body))

    inline fun <reified B> encode(body: B): RequestBody = json.encodeToString(body).toRequestBody(JSON)

    inline fun <reified T> decode(text: String): T =
        if (T::class == Unit::class) Unit as T else json.decodeFromString(text)

    companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val JPEG = "image/jpeg".toMediaType()
        val PDF = "application/pdf".toMediaType()

        /** "192.168.1.5:8080" -> "http://192.168.1.5:8080/" */
        fun normalizeServer(input: String): HttpUrl? {
            var s = input.trim().trimEnd('/')
            if (s.isEmpty()) return null
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
            return "$s/".toHttpUrlOrNull()
        }
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
