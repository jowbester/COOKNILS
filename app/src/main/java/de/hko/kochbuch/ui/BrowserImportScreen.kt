package de.hko.kochbuch.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.util.Links
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Gefundener Rezept-Link mit Titel (Linktext). */
data class FoundLink(val url: String, val title: String)

/** Erkennt Links, die auf ein einzelnes Rezept zeigen. */
object RecipeLinks {
    private val patterns = listOf(
        Regex("chefkoch\\.de/rezepte/\\d{5,}/[^/?#]+\\.html", RegexOption.IGNORE_CASE),
        Regex("familienkost\\.de/rezept_[^/?#]+\\.html", RegexOption.IGNORE_CASE),
        // Allgemein: Pfad enthält "rezept"/"recipe" und ist kein Übersichts-/Kategorie-Link
        Regex("/(rezept|rezepte|recipe|recipes)/[^/?#]{6,}/?$", RegexOption.IGNORE_CASE),
    )
    private val exclude = Regex("(kategorie|category|suche|search|/tag/|/autor|/user|/profil|/login|#)", RegexOption.IGNORE_CASE)

    fun isRecipe(url: String): Boolean =
        patterns.any { it.containsMatchIn(url) } && !exclude.containsMatchIn(url.substringBefore('?'))

    /** Normalisiert für den Vergleich (ohne Tracking-Parameter und Anker). */
    fun clean(url: String): String = url.substringBefore('#').substringBefore("?utm_").substringBefore("&utm_")
}

private const val COLLECT_JS = """
(function() {
  var out = [];
  document.querySelectorAll('a[href]').forEach(function(a) {
    var t = (a.innerText || a.getAttribute('title') || a.getAttribute('aria-label') || '').trim().replace(/\s+/g, ' ');
    out.push([a.href, t.substring(0, 140)]);
  });
  return JSON.stringify(out);
})();
"""

/**
 * Eingebauter Browser: z. B. bei Chefkoch anmelden, das eigene Kochbuch öffnen
 * und alle Rezepte der Seite auf einmal einsammeln und importieren.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserImportScreen(container: AppContainer, startUrl: String, onBack: () -> Unit, onImportStarted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var address by remember { mutableStateOf(startUrl) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var loading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    val onPage = remember { mutableStateListOf<FoundLink>() }
    // Sammelkorb über mehrere Seiten hinweg
    val basket = remember { mutableStateListOf<FoundLink>() }
    var showBasket by remember { mutableStateOf(false) }

    fun scan() {
        webView?.evaluateJavascript(COLLECT_JS) { raw ->
            val links = runCatching {
                val jsonText = Json.parseToJsonElement(raw).jsonPrimitive.content
                Json.parseToJsonElement(jsonText).jsonArray.map { pair ->
                    val arr = pair.jsonArray
                    FoundLink(RecipeLinks.clean(arr[0].jsonPrimitive.content), arr[1].jsonPrimitive.content)
                }
            }.getOrDefault(emptyList())
                .filter { RecipeLinks.isRecipe(it.url) }
                // Gleicher Link mehrfach (Bild + Titel): den mit dem längsten Text behalten
                .groupBy { it.url }.map { (_, list) -> list.maxBy { it.title.length } }
            onPage.clear()
            onPage.addAll(links)
        }
    }

    // Regelmäßig nachzählen – viele Seiten laden beim Scrollen weitere Rezepte nach
    LaunchedEffect(webView) {
        while (webView != null) {
            delay(2000)
            scan()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView?.destroy()
        }
    }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    val newOnPage = onPage.filter { link -> basket.none { it.url == link.url } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            val target = Links.extract(address) ?: address.trim()
                            webView?.loadUrl(Links.webUrl(target))
                        }),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Schließen") }
                },
                actions = {
                    if (canGoBack) {
                        IconButton(onClick = { webView?.goBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Seite zurück")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).imePadding()) {
                    Text(
                        when {
                            onPage.isEmpty() -> "Keine Rezepte auf dieser Seite – öffne z. B. dein Kochbuch oder eine Übersicht."
                            newOnPage.isEmpty() -> "${onPage.size} Rezepte auf dieser Seite – alle schon gesammelt."
                            else -> "${onPage.size} Rezepte auf dieser Seite gefunden."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { basket.addAll(newOnPage) },
                            enabled = newOnPage.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.AddCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(if (newOnPage.isEmpty()) "Sammeln" else "${newOnPage.size} sammeln")
                        }
                        Button(
                            onClick = { showBasket = true },
                            enabled = basket.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text("${basket.size} importieren")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                loading = true
                                currentUrl = url
                                address = url
                                canGoBack = view.canGoBack()
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                loading = false
                                currentUrl = url
                                address = url
                                canGoBack = view.canGoBack()
                                scan()
                            }
                        }
                        loadUrl(Links.webUrl(startUrl))
                        webView = this
                    }
                },
            )
        }
    }

    if (showBasket) {
        val selected = remember(basket.toList()) { mutableStateListOf(*basket.map { true }.toTypedArray()) }
        AlertDialog(
            onDismissRequest = { showBasket = false },
            title = { Text("${basket.size} Rezepte importieren?") },
            text = {
                Column {
                    Text(
                        "Bereits vorhandene Rezepte werden übersprungen. Der Import läuft im Hintergrund weiter.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.size(8.dp))
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(basket.indices.toList()) { i ->
                            val link = basket[i]
                            Row(
                                Modifier.fillMaxWidth().clickable { selected[i] = !selected[i] },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = selected[i], onCheckedChange = { selected[i] = it })
                                Text(
                                    link.title.ifBlank { link.url.substringAfterLast('/') },
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = basket.filterIndexed { i, _ -> selected.getOrElse(i) { true } }.map { it.url }
                    showBasket = false
                    if (urls.isNotEmpty()) {
                        scope.launchSafe {
                            val started = runCatching { container.batch.start(urls, emptyList(), useAi = false) }
                            started.onSuccess {
                                if (it) {
                                    onImportStarted()
                                } else {
                                    Toast.makeText(context, "Es läuft noch ein Import – bitte kurz warten", Toast.LENGTH_LONG).show()
                                }
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "Fehler", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }) { Text("Importieren") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { basket.clear(); showBasket = false }) { Text("Leeren") }
                    TextButton(onClick = { showBasket = false }) { Text("Weiter sammeln") }
                }
            },
        )
    }
}
