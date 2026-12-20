package de.hko.kochbuch.domain

/**
 * Schlägt Kategorien anhand von Titel und Quell-Kategorie vor (z. B. Chefkoch "Hauptspeise").
 * Liefert nur Namen, die es in der App als Kategorie gibt.
 */
object CategoryGuesser {

    private val keywords: Map<String, List<String>> = mapOf(
        "salat" to listOf("salat", "bowl", "coleslaw", "tabouleh", "taboulé"),
        "süßes" to listOf(
            "kuchen", "torte", "dessert", "nachspeise", "nachtisch", "süß", "muffin", "keks", "plätzchen",
            "gebäck", "bananenbrot", "waffel", "pudding", "mousse", "tiramisu", "brownie", "cookie", "crumble",
            "eis ", "creme brûlée", "schnecken", "strudel", "konfekt", "pralinen", "marmelade", "backwaren",
        ),
        "soßen" to listOf(
            "soße", "sosse", "sauce", "dip", "dressing", "pesto", "aioli", "hummus", "chutney", "guacamole",
            "tzatziki", "ghanoush", "ganoush", "vinaigrette", "remoulade", "creme", "aufstrich",
        ),
        "hauptgericht" to listOf(
            "hauptspeise", "hauptgericht", "auflauf", "lasagne", "pasta", "spaghetti", "tagliatelle", "nudel",
            "pfanne", "suppe", "eintopf", "quiche", "burger", "shakshuka", "curry", "risotto", "gratin", "braten",
            "gulasch", "schnitzel", "pizza", "spätzle", "okroschka", "chili", "frikadell", "bolognese",
            "fleisch", "fisch", "lachs", "hähnchen", "auberginen", "gemüse", "kartoffel",
        ),
    )

    fun guess(title: String, sourceCategories: List<String>, existing: List<String>): List<String> {
        val result = linkedSetOf<String>()
        // 1. Kategorie aus der Quelle passt direkt
        for (c in sourceCategories) {
            existing.firstOrNull { it.equals(c.trim(), ignoreCase = true) }?.let { result += it }
        }
        if (result.isNotEmpty()) return result.toList()

        // 2. Stichworte in Titel und Quell-Kategorie
        val text = (title + " " + sourceCategories.joinToString(" ")).lowercase() + " "
        val sweetOrSauce = mutableListOf<String>()
        for ((key, words) in keywords) {
            val category = existing.firstOrNull { it.equals(key, ignoreCase = true) } ?: continue
            if (words.any { text.contains(it) }) {
                if (key == "hauptgericht") continue
                sweetOrSauce += category
            }
        }
        result += sweetOrSauce
        // "Hauptgericht" nur, wenn nichts Spezielleres passt (z. B. nicht bei "Bananenbrot")
        if (result.isEmpty()) {
            val main = existing.firstOrNull { it.equals("hauptgericht", ignoreCase = true) }
            if (main != null && keywords.getValue("hauptgericht").any { text.contains(it) }) result += main
        }
        // Salat mit Lachs ist trotzdem ein Salat – und wenn die Quelle "Hauptspeise" sagt, beides
        if (sourceCategories.any { it.contains("hauptspeise", true) || it.contains("hauptgericht", true) }) {
            existing.firstOrNull { it.equals("hauptgericht", ignoreCase = true) }?.let { result += it }
        }
        return result.toList()
    }
}
