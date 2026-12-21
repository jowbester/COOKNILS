package de.hko.kochbuch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.hko.kochbuch.api.FoodDetails
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.data.FoodEntity
import de.hko.kochbuch.data.LogEntry
import de.hko.kochbuch.data.TrackingRepository
import de.hko.kochbuch.domain.formatNumber
import kotlinx.coroutines.CancellationException

val NOVA_LABELS = mapOf(
    1 to "Unverarbeitet oder minimal verarbeitet",
    2 to "Verarbeitete Küchenzutat",
    3 to "Verarbeitetes Lebensmittel",
    4 to "Hochverarbeitetes Lebensmittel",
)

private val LEVEL_LABELS = mapOf("low" to "niedrig", "moderate" to "mittel", "high" to "hoch")

fun nutriColors(grade: String): Pair<Color, Color> = when (grade) {
    "a" -> Color(0xFF038141) to Color.White
    "b" -> Color(0xFF85BB2F) to Color(0xFF10220A)
    "c" -> Color(0xFFFECB02) to Color(0xFF2A2100)
    "d" -> Color(0xFFEE8100) to Color.White
    else -> Color(0xFFE63E11) to Color.White
}

fun novaColors(group: Int): Pair<Color, Color> = when (group) {
    1 -> Color(0xFF00AA00) to Color.White
    2 -> Color(0xFFFFCC00) to Color(0xFF2A2100)
    3 -> Color(0xFFFF6600) to Color.White
    else -> Color(0xFFD40000) to Color.White
}

/** Nutri-Score und NOVA-Gruppe als kleine Abzeichen (Farben wie auf den Packungen). */
@Composable
fun ScoreBadges(nutriScore: String?, nova: Int?, large: Boolean = false, modifier: Modifier = Modifier) {
    val grade = nutriScore?.lowercase()?.takeIf { it in setOf("a", "b", "c", "d", "e") }
    val group = nova?.takeIf { it in 1..4 }
    if (grade == null && group == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        grade?.let {
            val (bg, fg) = nutriColors(it)
            Badge(if (large) "Nutri-Score" else null, it.uppercase(), bg, fg, large)
        }
        group?.let {
            val (bg, fg) = novaColors(it)
            Badge("NOVA", it.toString(), bg, fg, large)
        }
    }
}

@Composable
private fun Badge(label: String?, value: String, bg: Color, fg: Color, large: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(if (large) 8.dp else 5.dp))
            .background(bg)
            .padding(horizontal = if (large) 9.dp else 5.dp, vertical = if (large) 3.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        label?.let {
            Text(it, color = fg, fontSize = if (large) 13.sp else 10.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
        }
        Text(value, color = fg, fontSize = if (large) 16.sp else 11.sp, fontWeight = FontWeight.Bold)
    }
}

private fun g(v: Double?): String =
    if (v == null) "–" else "${formatNumber(v, if (v < 1) 2 else if (v < 10) 1 else 0)} g"

private class InfoRow(
    val label: String,
    val eaten: Double?,
    val per100: Double?,
    val sub: Boolean = false,
    val level: String? = null,
    val estimated: Boolean = false,
)

/**
 * Mehr zu einem eingetragenen Lebensmittel: Nutri-Score, NOVA, Fettsäuren, Zucker, Ballaststoffe, Salz
 * und – bei Produkten von Open Food Facts – Zutaten, Allergene und Zusatzstoffe.
 * [factor]: geänderte Menge im Verhältnis zur eingetragenen.
 */
@Composable
fun FoodInfoSection(entry: LogEntry, factor: Double, tracking: TrackingRepository) {
    var details by remember(entry.foodId) { mutableStateOf<FoodDetails?>(null) }
    var loading by remember(entry.foodId) { mutableStateOf(entry.foodId != null) }
    var error by remember(entry.foodId) { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(entry.foodId) {
        val id = entry.foodId ?: return@LaunchedEffect
        try {
            details = tracking.foodDetails(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Fehler"
        }
        loading = false
    }

    val food = details?.food
    val grams = if (entry.amountUnit == "g") entry.amount * factor else null
    val stored = NutritionExtra.orNull(entry.extra)
    val eaten = stored?.times(factor) ?: if (grams != null) food?.extra100?.times(grams / 100.0) else null
    val per100 = food?.extra100
    val nutriScore = food?.nutriScore ?: entry.nutriScore
    val nova = food?.nova ?: entry.nova
    val fat = entry.fat * factor
    val levels = details?.nutrientLevels.orEmpty()

    val rows = if (NutritionExtra.orNull(eaten) == null && NutritionExtra.orNull(per100) == null) emptyList() else {
        val u = eaten?.unsaturatedFat(fat)
        val u100 = food?.let { per100?.unsaturatedFat(it.fat100) }
        // ungefähr, wenn nicht aus einfach + mehrfach ungesättigt
        val uEstimated = (eaten ?: per100)?.let { it.monounsaturatedFat == null || it.polyunsaturatedFat == null } ?: false
        listOf(
            InfoRow("Fett", fat, food?.fat100, level = levels["fat"]),
            InfoRow("gesättigte Fettsäuren", eaten?.saturatedFat, per100?.saturatedFat, true, levels["saturated-fat"]),
            InfoRow("ungesättigte Fettsäuren", u, u100, true, estimated = uEstimated),
            InfoRow("einfach ungesättigt", eaten?.monounsaturatedFat, per100?.monounsaturatedFat, true),
            InfoRow("mehrfach ungesättigt", eaten?.polyunsaturatedFat, per100?.polyunsaturatedFat, true),
            InfoRow("Kohlenhydrate", entry.carbs * factor, food?.carbs100),
            InfoRow("Zucker", eaten?.sugar, per100?.sugar, true, levels["sugars"]),
            InfoRow("Ballaststoffe", eaten?.fiber, per100?.fiber),
            InfoRow("Salz", eaten?.salt, per100?.salt, level = levels["salt"]),
        ).filterIndexed { i, r -> i == 0 || i == 5 || r.eaten != null || r.per100 != null }
    }
    val showPer100 = rows.any { it.per100 != null } && grams != 100.0
    val d = details
    val hasMore = d != null &&
        (d.ingredients != null || d.allergens.isNotEmpty() || d.traces.isNotEmpty() || d.additives.isNotEmpty() || d.labels.isNotEmpty())

    if (nutriScore == null && nova == null && rows.isEmpty() && d?.imageUrl == null && !loading && error == null && d?.message == null) return

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)
        if (nutriScore != null || nova != null || d?.imageUrl != null) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScoreBadges(nutriScore, nova, large = true)
                    nova?.let { NOVA_LABELS[it] }?.let {
                        Text("NOVA $nova: $it" + if (d?.novaEstimated == true) " (von der KI geschätzt)" else "", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    d?.quantity?.let { Text("Packung: $it", style = MaterialTheme.typography.bodySmall, color = muted) }
                }
                d?.imageUrl?.let {
                    Spacer(Modifier.width(12.dp))
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Color.White),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (rows.isNotEmpty()) {
            Row {
                Spacer(Modifier.weight(1f))
                Text(
                    grams?.let { "${formatNumber(it)} g" } ?: "Gegessen",
                    style = MaterialTheme.typography.labelSmall, color = muted,
                    modifier = Modifier.width(64.dp), textAlign = TextAlign.End,
                )
                if (showPer100) {
                    Text("100 g", style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.width(64.dp), textAlign = TextAlign.End)
                }
            }
            rows.forEach { r ->
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).padding(start = if (r.sub) 12.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            r.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.sub) muted else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        r.level?.let { LevelTag(it) }
                    }
                    val prefix = if (r.estimated) "≈ " else ""
                    Text(
                        if (r.eaten != null) prefix + g(r.eaten) else "–",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(64.dp), textAlign = TextAlign.End,
                    )
                    if (showPer100) {
                        Text(
                            if (r.per100 != null) prefix + g(r.per100) else "–",
                            style = MaterialTheme.typography.bodyMedium, color = muted,
                            modifier = Modifier.width(64.dp), textAlign = TextAlign.End,
                        )
                    }
                }
            }
            if (rows.any { it.estimated && (it.eaten != null || it.per100 != null) }) {
                Spacer(Modifier.height(4.dp))
                Text("≈ berechnet aus Fett minus gesättigte Fettsäuren", style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }

        val note = when {
            loading -> "Lade weitere Angaben …"
            error != null -> "Weitere Angaben nicht verfügbar: $error"
            else -> d?.message
        }
        note?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = muted)
        }

        if (d != null && hasMore) {
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Zutaten, Allergene & Zusatzstoffe", style = MaterialTheme.typography.titleSmall)
            }
            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (d.allergens.isNotEmpty()) LabeledText("Allergene", d.allergens.joinToString(", "))
                    if (d.traces.isNotEmpty()) LabeledText("Kann Spuren enthalten", d.traces.joinToString(", "))
                    d.ingredients?.let { LabeledText("Zutaten", it) }
                    if (d.additives.isNotEmpty()) LabeledText("Zusatzstoffe", d.additives.joinToString(", "))
                    if (d.labels.isNotEmpty()) LabeledText("Siegel", d.labels.joinToString(", "))
                }
            }
        }
        if (d?.food?.source == FoodEntity.SOURCE_BLS) {
            Spacer(Modifier.height(8.dp))
            BlsAttribution()
        }
        d?.url?.let { url ->
            val uri = LocalUriHandler.current
            TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text("Bei Open Food Facts ansehen") }
        }
    }
}

@Composable
private fun LevelTag(level: String) {
    val color = when (level) {
        "low" -> Color(0xFF2E8B45)
        "moderate" -> Color(0xFFC07000)
        else -> Color(0xFFD03A2C)
    }
    Text(
        LEVEL_LABELS[level] ?: level,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(start = 6.dp)
            .border(1.dp, color, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp),
    )
}

@Composable
private fun LabeledText(label: String, text: String) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("$label: ") }
            append(text)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** Kurzzeile mit weiteren Nährwerten pro 100 g, leer wenn unbekannt. */
fun extraLine(x: NutritionExtra?): String = listOfNotNull(
    x?.saturatedFat?.let { "gesättigte Fettsäuren ${g(it)}" },
    x?.sugar?.let { "Zucker ${g(it)}" },
    x?.fiber?.let { "Ballaststoffe ${g(it)}" },
    x?.salt?.let { "Salz ${g(it)}" },
).joinToString(" · ")
