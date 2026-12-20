package de.hko.kochbuch.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.domain.Ingredient

@Composable
fun ServingsStepper(servings: Int, label: String, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { if (servings > 1) onChange(servings - 1) }) {
            Icon(Icons.Default.Remove, "Weniger")
        }
        Text(
            "$servings $label",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 110.dp).padding(horizontal = 8.dp),
        )
        FilledTonalIconButton(onClick = { onChange(servings + 1) }) {
            Icon(Icons.Default.Add, "Mehr")
        }
    }
}

/** Eine Zutatenzeile: Menge rechtsbündig in fester Spalte, dann die Zutat. */
@Composable
fun IngredientRow(
    ingredient: Ingredient,
    factor: Double,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    quantityWidth: Dp = 88.dp,
    checked: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val alpha = if (checked) 0.4f else 1f
    val decoration = if (checked) TextDecoration.LineThrough else null
    if (ingredient.isHeader) {
        Text(
            ingredient.name,
            style = style.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
        )
        return
    }
    val base = Modifier.fillMaxWidth()
    Row(
        (if (onClick != null) base.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else base)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (ingredient.amount != null) {
            Text(
                ingredient.quantityText(factor),
                style = style.copy(fontWeight = FontWeight.SemiBold, textDecoration = decoration),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                textAlign = TextAlign.End,
                modifier = Modifier.width(quantityWidth),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                ingredient.name,
                style = style.copy(textDecoration = decoration),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            )
        } else {
            Spacer(Modifier.width(quantityWidth + 12.dp))
            Text(
                ingredient.raw,
                style = style.copy(textDecoration = decoration),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            )
        }
    }
}

/** Arbeitsschritt mit Nummer im Kreis. Zeilen mit ":" am Ende sind Zwischenüberschriften. */
@Composable
fun StepRow(
    number: Int,
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    if (text.endsWith(":") && text.length < 60) {
        Text(
            text.removeSuffix(":"),
            style = style.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
        return
    }
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val base = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
    Row(
        (if (onClick != null) base.clickable(onClick = onClick) else base)
            .background(bg)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(
                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                style = MaterialTheme.typography.labelLarge,
                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(text, style = style, modifier = Modifier.weight(1f))
    }
}

/** Nummeriert nur echte Schritte, nicht die Zwischenüberschriften. */
fun stepNumbers(steps: List<String>): List<Int> {
    var n = 0
    return steps.map { s -> if (s.endsWith(":") && s.length < 60) 0 else ++n }
}

/** Fehler aus Hintergrund-Aktionen (z. B. Server nicht erreichbar); die Navigation zeigt sie als Hinweis an. */
object UiErrors {
    private val _messages = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: kotlinx.coroutines.flow.SharedFlow<String> = _messages

    fun report(e: Throwable) {
        android.util.Log.w("Kochbuch", "Aktion fehlgeschlagen", e)
        _messages.tryEmit(e.message ?: e.javaClass.simpleName)
    }
}

/**
 * Wie launch, aber Fehler (z. B. keine Verbindung zum Server) lassen die App nicht abstürzen,
 * sondern erscheinen als Hinweis.
 */
fun kotlinx.coroutines.CoroutineScope.launchSafe(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
    launch {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            UiErrors.report(e)
        }
    }
