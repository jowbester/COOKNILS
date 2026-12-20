package de.hko.kochbuch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.api.ShoppingItem
import de.hko.kochbuch.util.Bring
import kotlinx.coroutines.launch

/** Gesammelte Einkaufsliste aus allen Rezepten im Wochenplan (gemeinsam, abgehakt wird für alle). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingListScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember { container.repository.observeShopping() }
    val state by flow.collectAsState(initial = null)
    val recipes = state?.recipes.orEmpty()
    val items = state?.items.orEmpty()
    // Sofort anzeigen, bis der Server antwortet
    val pending = remember { mutableStateMapOf<String, Boolean>() }
    var showServings by remember { mutableStateOf(false) }

    fun isChecked(item: ShoppingItem) = pending[item.key] ?: item.checked
    fun toggle(item: ShoppingItem, checked: Boolean) {
        pending[item.key] = checked
        scope.launchSafe {
            runCatching { container.repository.setChecked(item.key, checked) }
            pending.remove(item.key)
        }
    }

    val toBuy = items.filter { !isChecked(it) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einkaufsliste") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                },
            )
        },
        bottomBar = {
            if (items.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    Button(
                        onClick = {
                            val title = "Einkauf: " + recipes.joinToString(", ") { it.title }
                            Bring.shareList(context, title, toBuy.map { it.text })
                        },
                        enabled = toBuy.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.ShoppingCart, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${toBuy.size} Zutaten an Bring / teilen")
                    }
                }
            }
        },
    ) { padding ->
        if (state != null && recipes.isEmpty()) {
            EmptyState("Keine Rezepte im Plan", "Füge im Wochenplan Rezepte hinzu – dann entsteht hier die Einkaufsliste.")
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().clickable { showServings = !showServings }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${recipes.size} ${if (recipes.size == 1) "Gericht" else "Gerichte"} – Portionen anpassen",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(if (showServings) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
            }
            if (showServings) {
                items(recipes, key = { "s_" + it.id }) { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(r.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        ServingsStepper(
                            servings = r.servings,
                            label = "",
                            onChange = { n -> scope.launchSafe { runCatching { container.repository.setShoppingServings(r.id, n) } } },
                        )
                    }
                }
            }
            item {
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Abhaken, was du schon hast oder gekauft ist",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (items.any { isChecked(it) }) {
                        TextButton(onClick = {
                            pending.clear()
                            scope.launchSafe { runCatching { container.repository.clearChecked() } }
                        }) { Text("Zurücksetzen") }
                    }
                }
            }
            items(items, key = { it.key }) { item ->
                val owned = isChecked(item)
                Row(
                    Modifier.fillMaxWidth().clickable { toggle(item, !owned) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = owned, onCheckedChange = { toggle(item, it) })
                    Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                textDecoration = if (owned) TextDecoration.LineThrough else null,
                            ),
                            color = if (owned) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                        )
                        if (recipes.size > 1) {
                            Text(
                                item.recipes.joinToString(", "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
