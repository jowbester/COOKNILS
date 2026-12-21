package de.hko.kochbuch.domain

import java.text.Normalizer

/**
 * Bewertet, wie gut ein Lebensmittel zu einer Suche passt. Groß-/Kleinschreibung und Umlaute
 * spielen keine Rolle („Äpfel“ findet „Apfel“), einfache Pluralformen auch nicht („Tomaten“ findet „Tomate“).
 */
object FoodSearch {

    /** Vergleichbare Bewertung: kleiner = passt besser. */
    data class Rank(
        /** 0 = Name genau gleich, 10 = Name beginnt mit den Suchwörtern, … 60 = nur in der Marke */
        val base: Int,
        /** Zusätzlicher Abschlag, z. B. für fertige Gerichte */
        val penalty: Int,
        val words: Int,
        val length: Int,
    ) : Comparable<Rank> {
        val score get() = base + penalty
        override fun compareTo(other: Rank) = compareValuesBy(this, other, { it.score }, { it.words }, { it.length })
    }

    class Query(text: String) {
        val tokens: List<String> = words(normalize(text))
        val compact: String = tokens.joinToString("") { it.replace("-", "") }
        val isEmpty get() = tokens.isEmpty()
    }

    /** Kleinbuchstaben ohne Akzente/Umlaute, ß -> ss. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase().replace("ß", "ss"), Normalizer.Form.NFD)
            .replace(COMBINING, "")

    /** Wörter; Bindestriche bleiben im Wort („eier-frischteigwaren“ ist Teigware, kein Ei). */
    fun words(normalized: String): List<String> =
        normalized.split(NON_WORD).map { it.trim('-') }.filter { it.isNotEmpty() }

    /**
     * Bewertung von [name] (und [brand]) für [query], null wenn es nicht passt.
     * Jedes Suchwort muss am Anfang eines Wortes oder irgendwo im Namen/in der Marke vorkommen.
     */
    fun rank(query: Query, name: String, brand: String = "", penalty: Int = 0): Rank? {
        if (query.isEmpty) return null
        val nameWords = words(normalize(name))
        val brandWords = words(normalize(brand))
        val all = nameWords + brandWords
        val plain = all.map { it.replace("-", "") }
        // Getrennt geschrieben: „Hafer Flocken“ passt zu „Haferflocken“ wie ein Wort
        val joined = plain.take(nameWords.size).runningReduce { acc, w -> acc + w }
        // Kommt im Wort oder ab einem Wortanfang über mehrere Wörter vor („bratapfel“, „hafer flocken“)
        fun occurs(t: String, words: List<String>) =
            words.any { it.contains(t) } || words.indices.any { i -> words.drop(i).joinToString("").startsWith(t) }
        val tokensMatch = query.tokens.all { t ->
            all.any { w -> sameWord(w, t) || w.startsWith(t) || isHead(w, t) } || occurs(t.replace("-", ""), plain)
        }
        val t0 = query.tokens[0]
        val first = nameWords.firstOrNull().orEmpty()
        val base = when {
            !tokensMatch -> if (occurs(query.compact, plain)) 70 else return null
            nameWords.size == query.tokens.size && nameWords.zip(query.tokens).all { (w, t) -> sameWord(w, t) } -> 0
            joined.lastOrNull() == query.compact -> 0
            nameWords.size > query.tokens.size && nameWords.zip(query.tokens).all { (w, t) -> sameWord(w, t) } -> 10
            query.compact in joined -> 10
            // Grundwort am Ende: „Speisezwiebel“ ist eine Zwiebel, „Zwiebelkuchen“ nicht
            isHead(first, t0) -> 15
            sameWord(first, t0) -> 20
            // Zweites Wort wie in „Rind Hackfleisch“, „Weizen Mehl“
            nameWords.getOrNull(1)?.let { sameWord(it, t0) || isHead(it, t0) } == true -> 25
            first.startsWith(t0) -> 30
            nameWords.any { sameWord(it, t0) || isHead(it, t0) } -> 40
            nameWords.any { it.startsWith(t0) } -> 45
            occurs(query.compact, plain.take(nameWords.size)) -> 50
            else -> 60
        }
        return Rank(base, penalty, nameWords.size, name.length)
    }

    /** Gleiches Wort, auch Einzahl/Mehrzahl: „tomaten“ ~ „tomate“, „eier“ ~ „ei“, „apfel“ ~ „apfel“. */
    internal fun sameWord(word: String, token: String): Boolean {
        if (word == token) return true
        val (short, long) = if (word.length < token.length) word to token else token to word
        return short.length >= 2 && long.length - short.length <= 2 && long.startsWith(short) &&
            long.substring(short.length) in PLURAL_ENDINGS
    }

    /** [word] ist ein zusammengesetztes Wort mit [token] (oder dessen Einzahl) als Grundwort: „hühnerei“ ~ „eier“. */
    internal fun isHead(word: String, token: String): Boolean =
        stems(token).any { s -> s.length >= 2 && word.length >= s.length + 3 && word.endsWith(s) }

    private fun stems(token: String): List<String> =
        listOf(token) + PLURAL_ENDINGS.filter { token.endsWith(it) && token.length - it.length >= 2 }.map { token.dropLast(it.length) }

    private val PLURAL_ENDINGS = setOf("n", "en", "e", "er", "s")
    private val COMBINING = Regex("\\p{Mn}+")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}-]+")
}
