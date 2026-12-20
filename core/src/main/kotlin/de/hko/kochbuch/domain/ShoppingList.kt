package de.hko.kochbuch.domain

/**
 * Fasst die Zutaten mehrerer Rezepte zu einer Einkaufsliste zusammen.
 * Gleiche Zutaten mit vergleichbarer Einheit werden addiert (g/kg, ml/l, EL, TL, Stück …).
 */
object ShoppingList {

    data class Source(val title: String, val ingredients: List<String>, val factor: Double = 1.0)

    data class Item(
        val text: String,
        /** Aus welchen Rezepten die Zutat kommt */
        val recipes: List<String>,
        /** Bleibt gleich, wenn sich nur die Menge ändert (z. B. zum Abhaken) */
        val key: String = "",
    )

    private data class Key(val name: String, val unit: String)

    private class Acc(val displayName: String, val unit: String) {
        var amount = 0.0
        var hasAmount = false
        val recipes = linkedSetOf<String>()
    }

    /** Einheit vereinheitlichen; liefert (Einheit, Umrechnungsfaktor). */
    private fun normalizeUnit(unit: String): Pair<String, Double> {
        val u = unit.lowercase().removeSuffix(".")
        return when (u) {
            "" -> "" to 1.0
            "g", "gr", "gramm" -> "g" to 1.0
            "kg", "kilo" -> "g" to 1000.0
            "mg" -> "g" to 0.001
            "ml" -> "ml" to 1.0
            "l", "liter" -> "ml" to 1000.0
            "cl" -> "ml" to 10.0
            "dl" -> "ml" to 100.0
            "el", "esslöffel" -> "EL" to 1.0
            "tl", "teelöffel" -> "TL" to 1.0
            "pck", "päckchen", "pkt", "packung", "packungen", "pack" -> "Pck." to 1.0
            "stück", "stk", "st" -> "" to 1.0
            "prise", "prisen" -> "Prise" to 1.0
            "dose", "dosen" -> "Dose" to 1.0
            "zehe", "zehen" -> "Zehe" to 1.0
            "bund", "bunde" -> "Bund" to 1.0
            "scheibe", "scheiben" -> "Scheibe" to 1.0
            "becher" -> "Becher" to 1.0
            "glas", "gläser" -> "Glas" to 1.0
            else -> unit.removeSuffix(".") to 1.0
        }
    }

    /** "Zwiebeln, gehackt" -> "zwiebel" (für den Vergleich, nicht zur Anzeige). */
    fun nameKey(name: String): String {
        var n = name.lowercase()
            .replace(Regex("\\(.*?\\)"), " ")
            .substringBefore(',')
            .replace(Regex("[^\\p{L}\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        // Ein paar typische Zusätze, die beim Einkaufen egal sind
        n = n.replace(Regex("^(große?n?|kleine?n?|mittelgroße?n?|frische?n?|reife?n?|rote?n?|weiße?n?|gelbe?n?) "), "")
        // Einfache Mehrzahl: Zwiebeln -> Zwiebel, Tomaten -> Tomate
        if (n.length > 4 && n.endsWith("n") && !n.endsWith("en")) n = n.dropLast(1)
        if (n.length > 5 && n.endsWith("en")) n = n.dropLast(1)
        return n
    }

    fun build(sources: List<Source>): List<Item> {
        val map = LinkedHashMap<Key, Acc>()
        for (src in sources) {
            for (line in src.ingredients) {
                val ing = IngredientParser.parse(line)
                if (ing.isHeader) continue
                val name = (if (ing.amount != null) ing.name else ing.raw)
                    .substringBefore(',').trim().ifEmpty { ing.raw.trim() }
                if (name.isEmpty()) continue
                val (unit, unitFactor) = normalizeUnit(ing.unit)
                val key = Key(nameKey(name), if (ing.amount != null) unit else "")
                val acc = map.getOrPut(key) { Acc(name, unit) }
                acc.recipes += src.title
                if (ing.amount != null) {
                    // Bei Bereichen ("2–3") mit dem größeren Wert einkaufen
                    val value = (ing.amountMax ?: ing.amount) * unitFactor * src.factor
                    acc.amount += value
                    acc.hasAmount = true
                }
            }
        }
        return map.entries.map { (key, acc) ->
            val text = if (acc.hasAmount) "${formatQuantity(acc.amount, acc.unit)} ${acc.displayName}".trim()
            else acc.displayName
            Item(text = text.replace(Regex("\\s+"), " "), recipes = acc.recipes.toList(), key = "${key.name}|${key.unit}")
        }
    }

    private fun formatQuantity(amount: Double, unit: String): String = when {
        unit == "g" && amount >= 1000 -> formatAmount(amount / 1000, "kg") + " kg"
        unit == "ml" && amount >= 1000 -> formatAmount(amount / 1000, "l") + " l"
        unit.isEmpty() -> formatAmount(amount)
        else -> formatAmount(amount, unit) + " " + unit
    }
}
