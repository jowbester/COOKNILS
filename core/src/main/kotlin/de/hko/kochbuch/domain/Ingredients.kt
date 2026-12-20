package de.hko.kochbuch.domain

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Eine Zutatenzeile, zerlegt in Menge, Einheit und Bezeichnung.
 * Beispiel: "1 ½ EL Olivenöl"  ->  amount=1.5, unit="EL", name="Olivenöl"
 */
data class Ingredient(
    val raw: String,
    val prefix: String = "",
    val amount: Double? = null,
    val amountMax: Double? = null,
    val unit: String = "",
    val name: String = raw,
    val isHeader: Boolean = false,
) {
    /** Text der Zeile für einen bestimmten Umrechnungsfaktor. */
    fun format(factor: Double): String {
        if (isHeader) return raw.trim()
        if (amount == null || abs(factor - 1.0) < 1e-9) return raw.trim()
        val sb = StringBuilder()
        if (prefix.isNotEmpty()) sb.append(prefix).append(' ')
        sb.append(formatAmount(amount * factor, unit))
        if (amountMax != null) sb.append('–').append(formatAmount(amountMax * factor, unit))
        if (unit.isNotEmpty()) sb.append(' ').append(unit)
        if (name.isNotEmpty()) sb.append(' ').append(name)
        return sb.toString()
    }

    /** Nur Menge + Einheit (für zweispaltige Darstellung). */
    fun quantityText(factor: Double): String {
        if (isHeader || amount == null) return ""
        val sb = StringBuilder()
        if (prefix.isNotEmpty()) sb.append(prefix).append(' ')
        sb.append(formatAmount(amount * factor, unit))
        if (amountMax != null) sb.append('–').append(formatAmount(amountMax * factor, unit))
        if (unit.isNotEmpty()) sb.append(' ').append(unit)
        return sb.toString()
    }
}

object IngredientParser {

    private val fractionChars = mapOf(
        '½' to 0.5, '¼' to 0.25, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3,
        '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875, '⅕' to 0.2, '⅙' to 1.0 / 6,
    )

    private val prefixes = listOf("ca.", "ca", "circa", "etwa", "ungefähr", "je")

    /** Bekannte Einheiten (klein geschrieben, ohne Punkt). */
    private val units = setOf(
        "g", "gr", "gramm", "kg", "kilo", "mg", "ml", "l", "liter", "cl", "dl",
        "el", "tl", "esslöffel", "teelöffel", "msp", "messerspitze", "messerspitzen",
        "prise", "prisen", "pck", "päckchen", "pkt", "packung", "packungen", "pack",
        "dose", "dosen", "tasse", "tassen", "becher", "bund", "bunde", "stück", "stk", "st",
        "scheibe", "scheiben", "zehe", "zehen", "glas", "gläser", "würfel",
        "blatt", "blätter", "zweig", "zweige", "handvoll", "schuss", "spritzer", "tropfen",
        "kugel", "kugeln", "stange", "stangen", "knolle", "knollen", "kopf", "köpfe",
        "beutel", "flasche", "flaschen", "rolle", "rollen", "tafel", "tafeln", "netz",
        "cup", "cups", "tbsp", "tsp", "oz", "lb", "lbs", "pfund", "kl", "gr.",
    )

    // Einheiten, die direkt an der Zahl kleben dürfen ("200g", "1,5kg", "500ml")
    private val gluedUnit = Regex("^(kg|g|mg|ml|cl|dl|l)\\b", RegexOption.IGNORE_CASE)

    fun parseAll(lines: List<String>): List<Ingredient> = lines.filter { it.isNotBlank() }.map { parse(it) }

    fun parse(line: String): Ingredient {
        val raw = line.trim()
        var s = raw.trimStart('•', '-', '*', '–', '·', '○', '▪', ' ', '\t')
        if (s.isEmpty()) return Ingredient(raw = raw, name = raw)

        // "Für den Teig:" -> Zwischenüberschrift
        if (s.endsWith(":") && !s.first().isDigit() && fractionChars[s.first()] == null) {
            return Ingredient(raw = raw, name = s.removeSuffix(":"), isHeader = true)
        }

        var prefix = ""
        for (p in prefixes) {
            if (s.startsWith("$p ", ignoreCase = true)) {
                prefix = s.substring(0, p.length)
                s = s.substring(p.length).trimStart()
                break
            }
        }

        val first = parseNumber(s, 0) ?: return Ingredient(raw = raw, name = s)
        var amount = first.first
        var pos = first.second
        var amountMax: Double? = null

        // Bereich: "2-3", "2 – 3", "2 bis 3"
        val rangeMatch = Regex("^\\s*(-|–|bis)\\s*").find(s.substring(pos))
        if (rangeMatch != null) {
            val second = parseNumber(s, pos + rangeMatch.value.length)
            if (second != null) {
                amountMax = second.first
                pos = second.second
            }
        }

        var rest = s.substring(pos)
        var unit = ""
        val glued = gluedUnit.find(rest)
        if (glued != null) {
            unit = glued.value
            rest = rest.substring(glued.value.length)
        } else {
            val trimmed = rest.trimStart()
            val word = trimmed.takeWhile { !it.isWhitespace() && it != ',' }
            val key = word.lowercase().removeSuffix(".")
            if (word.isNotEmpty() && key in units) {
                unit = word
                rest = trimmed.substring(word.length)
            }
        }
        val name = rest.trim().trimStart(',').trim()
        if (amount == 0.0 && amountMax == null && name.isEmpty()) {
            amount = 0.0
        }
        return Ingredient(
            raw = raw, prefix = prefix, amount = amount, amountMax = amountMax,
            unit = unit, name = name,
        )
    }

    /**
     * Liest ab [start] eine Zahl: "2", "1,5", "1.5", "1/2", "½", "1 ½", "1½", "1 1/2".
     * Gibt Wert und Endposition zurück oder null.
     */
    internal fun parseNumber(s: String, start: Int): Pair<Double, Int>? {
        var i = start
        while (i < s.length && s[i] == ' ') i++
        if (i >= s.length) return null

        fractionChars[s[i]]?.let { return it to i + 1 }
        if (!s[i].isDigit()) return null

        val intStart = i
        while (i < s.length && s[i].isDigit()) i++
        val intPart = s.substring(intStart, i)

        // Dezimalzahl
        if (i + 1 < s.length && (s[i] == ',' || s[i] == '.') && s[i + 1].isDigit()) {
            val decStart = i + 1
            i = decStart
            while (i < s.length && s[i].isDigit()) i++
            val value = "$intPart.${s.substring(decStart, i)}".toDouble()
            return value to i
        }

        // Bruch "1/2"
        val slash = Regex("^\\s*/\\s*(\\d+)").find(s.substring(i))
        if (slash != null) {
            val denom = slash.groupValues[1].toDouble()
            if (denom != 0.0) return intPart.toDouble() / denom to i + slash.value.length
        }

        val whole = intPart.toDouble()

        // "1½" oder "1 ½"
        var j = i
        while (j < s.length && s[j] == ' ') j++
        if (j < s.length) {
            fractionChars[s[j]]?.let { return whole + it to j + 1 }
        }
        // "1 1/2"
        val mixed = Regex("^ +(\\d+)\\s*/\\s*(\\d+)").find(s.substring(i))
        if (mixed != null) {
            val num = mixed.groupValues[1].toDouble()
            val den = mixed.groupValues[2].toDouble()
            if (den != 0.0 && num < den) return whole + num / den to i + mixed.value.length
        }
        return whole to i
    }
}

private val niceFractions = listOf(
    0.0 to "", 0.25 to "¼", 1.0 / 3 to "⅓", 0.5 to "½", 2.0 / 3 to "⅔", 0.75 to "¾", 1.0 to "",
)

private val metricUnits = setOf("g", "gr", "gramm", "ml", "mg", "kg", "l", "liter", "cl", "dl")

/** Schöne Darstellung einer Menge: 1,5 -> "1 ½", 333,3 g -> "335". */
fun formatAmount(value: Double, unit: String = ""): String {
    if (value <= 0.0) return "0"
    val u = unit.lowercase().removeSuffix(".")
    if (u in setOf("g", "gr", "gramm", "ml", "mg")) {
        // Gramm/Milliliter: ganze Zahlen, ab 50 auf 5 runden
        val rounded = if (value >= 50) (value / 5).roundToInt() * 5 else value.roundToInt().coerceAtLeast(1)
        return rounded.toString()
    }
    if (u in metricUnits) {
        // kg, l usw.: eine Nachkommastelle
        return trimDecimal(value, 2)
    }
    val whole = floor(value)
    val frac = value - whole
    for ((f, sym) in niceFractions) {
        if (abs(frac - f) < 0.04) {
            val w = if (f == 1.0) whole + 1 else whole
            return when {
                sym.isEmpty() -> w.toInt().toString()
                w == 0.0 -> sym
                else -> "${w.toInt()} $sym"
            }
        }
    }
    return trimDecimal(value, 1)
}

private fun trimDecimal(value: Double, decimals: Int): String {
    val factor = if (decimals == 1) 10.0 else 100.0
    val r = (value * factor).roundToInt() / factor
    val text = if (r == floor(r)) r.toInt().toString() else r.toString()
    return text.replace('.', ',')
}
