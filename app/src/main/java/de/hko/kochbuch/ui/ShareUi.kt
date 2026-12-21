package de.hko.kochbuch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.api.Portion
import de.hko.kochbuch.api.User
import de.hko.kochbuch.domain.formatNumber
import de.hko.kochbuch.domain.parseDecimal
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/** Person, für die beim Tracken mit eingetragen werden kann. */
data class Person(val id: Long, val name: String, val isMe: Boolean)

/** Alle Personen auf dem Server, die angemeldete zuerst. Leer, solange nicht geladen. */
@Composable
fun rememberPeople(container: AppContainer): List<Person> {
    val session by container.server.session.collectAsState()
    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    val me = session?.user
    LaunchedEffect(me?.id) {
        users = try {
            container.tracking.users()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
    if (me == null) return emptyList()
    return listOf(Person(me.id, me.name, true)) +
        users.filter { it.id != me.id }.sortedBy { it.name.lowercase() }.map { Person(it.id, it.name, false) }
}

/**
 * Aufteilung einer Gesamtmenge auf mehrere Personen. Beim Ändern der Gesamtmenge oder der Auswahl
 * wird gleichmäßig verteilt; danach lassen sich die einzelnen Mengen noch anpassen.
 */
@Stable
class SplitState(val people: List<Person>) {
    var active by mutableStateOf(false)
    private val selected = mutableStateListOf<Long>().apply { people.firstOrNull { it.isMe }?.let { add(it.id) } }
    private val amounts = mutableStateMapOf<Long, String>()

    /** Nur anbieten, wenn es außer einem selbst noch jemanden gibt. */
    val available get() = people.size > 1

    fun isSelected(id: Long) = id in selected
    fun text(id: Long) = amounts[id].orEmpty()
    fun setText(id: Long, value: String) { amounts[id] = value }
    fun amount(id: Long): Double = if (id in selected) parseDecimal(text(id)) ?: 0.0 else 0.0

    fun toggle(id: Long, total: Double?) {
        if (id in selected) selected.remove(id) else selected.add(id)
        spread(total)
    }

    fun spread(total: Double?) {
        amounts.clear()
        if (total == null || total <= 0 || selected.isEmpty()) return
        val each = total / selected.size
        selected.forEach { amounts[it] = each.inputText() }
    }

    val sum get() = selected.sumOf { amount(it) }
    val valid get() = selected.any { amount(it) > 0 }
    val own get() = people.firstOrNull { it.isMe }?.let { amount(it.id) } ?: 0.0
    val others get() = people.filter { !it.isMe && amount(it.id) > 0 }.map { Portion(it.id, amount(it.id)) }
}

@Composable
fun rememberSplitState(people: List<Person>) = remember(people) { SplitState(people) }

/** Schalter „Mit anderen teilen“ und – wenn aktiv – eine Zeile je Person mit Menge und kcal. */
@Composable
fun SplitSection(
    state: SplitState,
    total: Double?,
    unit: String,
    /** kcal für eine Menge (für die Anzeige je Person) */
    kcalOf: (Double) -> Double,
) {
    if (!state.available) return
    Row(
        Modifier.fillMaxWidth().clickable {
            state.active = !state.active
            if (state.active) state.spread(total)
        }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Für mehrere Personen", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Gesamtmenge aufteilen und bei den anderen mit eintragen",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = state.active, onCheckedChange = {
            state.active = it
            if (it) state.spread(total)
        })
    }
    if (!state.active) return
    state.people.forEach { p ->
        val on = state.isSelected(p.id)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = on, onCheckedChange = { state.toggle(p.id, total) })
            DecimalField(
                state.text(p.id), { state.setText(p.id, it) },
                if (p.isMe) "${p.name} (du)" else p.name,
                Modifier.weight(1f), suffix = unit, enabled = on,
            )
            Text(
                if (on) kcalText(kcalOf(state.amount(p.id))) else "",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.End,
                modifier = Modifier.width(72.dp),
            )
        }
    }
    if (total != null && abs(state.sum - total) > 0.05) {
        Text(
            "Verteilt: ${formatNumber(state.sum, 1)} von ${formatNumber(total, 1)} $unit",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    Spacer(Modifier.height(4.dp))
}

/** Rückmeldung nach dem Tracken, z. B. „520 kcal eingetragen (Heute)“ oder „Für 2 Personen eingetragen (Heute)“. */
fun trackedText(ownKcal: Double, others: List<Portion>, day: Long): String {
    if (others.isEmpty()) return "${formatNumber(ownKcal)} kcal eingetragen (${dayLabel(day)})"
    val count = others.size + if (ownKcal > 0) 1 else 0
    return if (count == 1) "Für eine Person eingetragen (${dayLabel(day)})" else "Für $count Personen eingetragen (${dayLabel(day)})"
}
