package de.hko.kochbuch.domain

import kotlin.math.abs

/** Eine erkannte Textzeile, optional mit Position auf der Seite (Pixel). */
data class OcrLine(
    val text: String,
    val page: Int = 0,
    val block: Int = 0,
    val left: Float = -1f,
    val top: Float = -1f,
    val right: Float = -1f,
    val bottom: Float = -1f,
    /** Laufende Nummer, damit gleiche Zeilen unterscheidbar bleiben */
    val id: Int = 0,
) {
    val hasBox get() = left >= 0f && top >= 0f
    val height get() = if (hasBox) bottom - top else 0f
}

/**
 * Macht aus erkanntem Text (Foto, PDF oder Webseite) einen Rezeptentwurf.
 * Das ist eine Heuristik – das Ergebnis wird im Editor kontrolliert.
 */
object OcrRecipeParser {

    data class Result(
        val title: String,
        val servings: Int?,
        val servingsLabel: String,
        val ingredients: List<String>,
        val steps: List<String>,
        val notes: String = "",
        val prepTime: String = "",
        val cookTime: String = "",
        val totalTime: String = "",
        /** Nährwerte pro Portion, falls im Text angegeben */
        val nutrition: Nutrition? = null,
    )

    private enum class Section { INTRO, INGREDIENTS, STEPS, NOTES, IGNORE }

    private val ingredientsHeader = Regex(
        "^(zutaten|zutatenliste|ingredients|einkaufsliste|sie brauchen|man braucht|das brauchst du)\\b.*",
        RegexOption.IGNORE_CASE,
    )
    private val stepsHeader = Regex(
        "^(zubereitung|anleitung|anweisungen|so geht'?s|so wird'?s gemacht|arbeitsschritte|zubereitungsschritte|" +
            "instructions|method|directions|und so geht'?s)\\b.*",
        RegexOption.IGNORE_CASE,
    )
    private val notesHeader = Regex("^(notizen?|tipps?|hinweis|hinweise|anmerkung(en)?|unser tipp)\\b.*", RegexOption.IGNORE_CASE)
    private val ignoreHeader = Regex(
        "^(nährwerte|naehrwerte|nährwertangaben|nährwerte pro|nutrition|kalorien|brennwert|bewertungen|kommentare|" +
            "das könnte dich auch interessieren|ähnliche rezepte|mehr rezepte)\\b.*",
        RegexOption.IGNORE_CASE,
    )

    /** Zeilen, die nie zum Rezept gehören (Buttons, Webseiten- und App-Texte). */
    private val junk = listOf(
        "^auf die einkaufsliste", "^einkaufsliste bei bring", "bring!$", "^persönliche notiz", "^deine persönliche",
        "^diese notiz siehst", "^speichern$", "^drucken$", "^teilen$", "^page \\d+ of \\d+", "^seite \\d+ (von|/) \\d+",
        "jetzt bewerten", "^auf die merkliste", "^merkliste", "rezept-pin", "google bevorzugt", "^du magst meine rezepte",
        "^werbung$", "^anzeige$", "^\\(\\d+\\)$", "^[★☆*]+", "^www\\.", "^https?://", "^©", "^zum rezept",
        "^\\d+\\s*bewertungen", "^portionen$", "^\\+$", "^-$", "^–$",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private val servingsRegex = Regex(
        "(?:für|fuer|ergibt|reicht für)?\\s*(\\d+)\\s*(personen|portionen|portion\\(en\\)|stück|stk\\.?|pers\\.?)",
        RegexOption.IGNORE_CASE,
    )
    private val servingsInHeader = Regex("(?:für|fuer)\\s+(\\d+)\\s+([\\p{L}()]+)", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex(
        "^(zubereitung|arbeitszeit|vorbereitung|zubereitungszeit|koch-?zeit|backzeit|garzeit|gesamt(?:zeit)?|ruhezeit)" +
            "\\s*:?\\s*(?:ca\\.?\\s*)?(\\d[^,;]{0,25})$",
        RegexOption.IGNORE_CASE,
    )
    private val stepMarker = Regex("^\\s*(?:schritt\\s*)?(\\d{1,2})\\s*[.):]\\s*", RegexOption.IGNORE_CASE)
    private val stepMarkerOnly = Regex("^\\s*schritt\\s*\\d{1,2}\\s*:?\\s*$", RegexOption.IGNORE_CASE)

    // ---- Öffentliche Einstiegspunkte ----

    /** Blöcke mit Zeilen ohne Positionen (alte Schnittstelle, Tests). */
    fun parse(blocks: List<List<String>>): Result =
        parseLines(blocks.flatMapIndexed { b, lines -> lines.map { OcrLine(it, block = b) } })

    /** Fließtext (PDF, Webseite): Leerzeilen trennen Absätze. */
    fun parseText(text: String): Result {
        val blocks = text.replace("\r\n", "\n").split(Regex("\\n\\s*\\n"))
        return parse(blocks.map { b -> b.split('\n') })
    }

    fun parseLines(input: List<OcrLine>): Result {
        val lines = input
            .mapIndexed { i, it -> it.copy(text = cleanLine(it.text), id = i) }
            .filter { it.text.isNotEmpty() && junk.none { j -> j.containsMatchIn(it.text) } }
        if (lines.isEmpty()) return Result("", null, "Portionen", emptyList(), emptyList())

        // Portionen & Zeiten einsammeln
        var servings: Int? = null
        var servingsLabel = "Portionen"
        var prep = ""
        var cook = ""
        var total = ""
        val timeLines = mutableSetOf<OcrLine>()
        for (l in lines) {
            timeRegex.matchEntire(l.text)?.let { m ->
                val value = m.groupValues[2].trim()
                when (m.groupValues[1].lowercase().take(4)) {
                    "zube", "arbe", "vorb" -> if (prep.isEmpty()) prep = value
                    "koch", "back", "garz" -> if (cook.isEmpty()) cook = value
                    "gesa" -> if (total.isEmpty()) total = value
                    else -> Unit
                }
                timeLines += l
            }
        }
        val headerServings = lines.firstOrNull { ingredientsHeader.matches(it.text) }
            ?.let { servingsInHeader.find(it.text) }
        if (headerServings != null) {
            servings = headerServings.groupValues[1].toIntOrNull()
            servingsLabel = normalizeLabel(headerServings.groupValues[2])
        } else {
            lines.firstNotNullOfOrNull { servingsRegex.find(it.text) }?.let {
                servings = it.groupValues[1].toIntOrNull()
                servingsLabel = normalizeLabel(it.groupValues[2])
            }
        }

        val content = lines.filter { it !in timeLines }
        val sectionOf = assignSections(content)

        val intro = content.filter { sectionOf[it] == Section.INTRO }
        val ingredientLines = content.filter { sectionOf[it] == Section.INGREDIENTS && !isHeader(it.text) }
        val stepLines = content.filter { sectionOf[it] == Section.STEPS && !isHeader(it.text) }
        val noteLines = content.filter { sectionOf[it] == Section.NOTES && !isHeader(it.text) }

        val title = pickTitle(intro.ifEmpty { content })
        val (ingredients, extraNotes) = buildIngredients(sorted(ingredientLines))
        val steps = buildSteps(sorted(stepLines))
        val notes = (extraNotes + joinParagraph(noteLines.map { it.text }).let { if (it.isBlank()) emptyList() else listOf(it) })
            .joinToString("\n")

        return Result(
            title = title,
            servings = servings,
            servingsLabel = servingsLabel,
            ingredients = ingredients.filter { it != title },
            steps = steps.filter { it != title },
            notes = notes,
            prepTime = prep,
            cookTime = cook,
            totalTime = total,
            nutrition = NutritionText.find(input.joinToString("\n") { it.text }),
        )
    }

    // ---- Zeilen säubern ----

    /** Entfernt Kästchen, Kreise, Häkchen usw., die die Texterkennung als Buchstaben liest. */
    fun cleanLine(raw: String): String {
        var s = raw.trim()
        s = s.trimStart('•', '·', '*', '○', '◯', '●', '□', '☐', '▢', '■', '✓', '✔', '|', ')', ']', '}', '>', '»', '-', '–', ' ')
        // "O 4 Eier", "0 4 Eier", "O3TL", "1 O220g" -> Kreis vor der Menge
        s = s.replace(Regex("^(\\d+\\s+)?[O0oQ○◯]\\s?(?=\\d)"), "")
        // "O Salz" -> einzelnes O am Anfang
        s = s.replace(Regex("^[O0o○◯]\\s+(?=\\p{L})"), "")
        // "VWeizenmehl" -> Häkchen vor einem Wort
        s = s.replace(Regex("(^|\\s)[V|]([A-ZÄÖÜ][a-zäöüß]{2,})"), "$1$2")
        return s.replace(Regex("\\s{2,}"), " ").trim()
    }

    private fun normalizeLabel(raw: String): String {
        val l = raw.trim().trimEnd('.')
        return when {
            l.startsWith("portion", true) -> "Portionen"
            l.startsWith("pers", true) -> "Personen"
            l.startsWith("st", true) -> "Stück"
            else -> l.replaceFirstChar { it.uppercase() }
        }
    }

    private fun isHeader(text: String): Boolean = headerType(text) != null

    private fun headerType(text: String): Section? {
        if (text.length > 45) return null
        return when {
            ingredientsHeader.matches(text) -> Section.INGREDIENTS
            stepsHeader.matches(text) -> Section.STEPS
            notesHeader.matches(text) -> Section.NOTES
            ignoreHeader.matches(text) -> Section.IGNORE
            else -> null
        }
    }

    // ---- Abschnitte zuordnen ----

    private fun assignSections(lines: List<OcrLine>): Map<OcrLine, Section> {
        val headers = lines.mapNotNull { l -> headerType(l.text)?.let { l to it } }
        val result = HashMap<OcrLine, Section>()

        if (headers.isEmpty()) {
            return classifyWithoutHeaders(lines)
        }

        val withBoxes = lines.all { it.hasBox }
        if (withBoxes) {
            // Jede Zeile gehört zur nächsten Überschrift darüber in derselben Spalte
            val pageWidth = lines.groupBy { it.page }.mapValues { (_, ls) -> ls.maxOf { it.right }.coerceAtLeast(1f) }
            val lastSectionOfPage = HashMap<Int, Section>()
            val pages = lines.map { it.page }.distinct().sorted()
            for (page in pages) {
                val pageLines = lines.filter { it.page == page }
                val pageHeaders = headers.filter { it.first.page == page }
                val width = pageWidth[page] ?: 1f
                for (l in pageLines) {
                    val ownHeader = headers.firstOrNull { it.first === l }
                    if (ownHeader != null) {
                        result[l] = ownHeader.second
                        continue
                    }
                    val above = pageHeaders.filter { (h, _) -> h.top <= l.top + l.height * 0.3f }
                    val sameColumn = above.filter { (h, _) -> abs(h.left - l.left) < width * 0.22f }
                    val chosen = (sameColumn.ifEmpty { above }).maxByOrNull { it.first.top }
                    result[l] = chosen?.second
                        ?: lastSectionOfPage[page - 1]
                        ?: Section.INTRO
                }
                // Abschnitt, mit dem die Seite endet (für Folgeseiten ohne Überschrift)
                pageLines.maxByOrNull { it.top }?.let { lastSectionOfPage[page] = result[it] ?: Section.INTRO }
                if (lastSectionOfPage[page] == null) lastSectionOfPage[page] = lastSectionOfPage[page - 1] ?: Section.INTRO
            }
            return result
        }

        // Ohne Positionen: in Lesereihenfolge
        var current = Section.INTRO
        for (l in lines) {
            headerType(l.text)?.let { current = it }
            result[l] = current
        }
        // Zutaten ohne Überschrift vor "Zubereitung": Zeilen im Intro, die nach Zutaten aussehen
        if (headers.none { it.second == Section.INGREDIENTS }) {
            val introBlocks = lines.filter { result[it] == Section.INTRO }.groupBy { it.block }
            for ((_, block) in introBlocks) {
                val ingCount = block.count { looksLikeIngredient(it.text) || isAmountOnly(it.text) }
                if (ingCount * 2 >= block.size && ingCount > 0) block.forEach { result[it] = Section.INGREDIENTS }
            }
        }
        return result
    }

    private fun classifyWithoutHeaders(lines: List<OcrLine>): Map<OcrLine, Section> {
        val result = HashMap<OcrLine, Section>()
        val blocks = lines.groupBy { it.page * 10_000 + it.block }.toSortedMap().values
        var first = true
        for (block in blocks) {
            val ingCount = block.count { looksLikeIngredient(it.text) || isAmountOnly(it.text) }
            val section = when {
                ingCount * 2 >= block.size && block.all { it.text.length <= 70 } && ingCount > 0 -> Section.INGREDIENTS
                first && block.size <= 2 && block.all { it.text.length <= 80 } -> Section.INTRO
                else -> Section.STEPS
            }
            block.forEach { result[it] = section }
            first = false
        }
        return result
    }

    private fun sorted(lines: List<OcrLine>): List<OcrLine> =
        if (lines.all { it.hasBox }) lines.sortedWith(compareBy({ it.page }, { it.top })) else lines

    private fun pickTitle(intro: List<OcrLine>): String {
        val candidates = intro.filter { l ->
            val t = l.text
            headerType(t) == null && !looksLikeIngredient(t) && !servingsRegex.containsMatchIn(t) &&
                t.length in 3..80 && t.count { it.isLetter() } >= 3
        }
        val best = if (candidates.all { it.hasBox } && candidates.isNotEmpty()) {
            // Größte Schrift = Titel
            candidates.maxByOrNull { it.height }
        } else {
            candidates.firstOrNull()
        }
        return best?.text?.trimEnd(':').orEmpty()
    }

    // ---- Zutaten ----

    /** Sieht die Zeile aus wie "200 g Mehl" oder "1 Prise Salz"? */
    fun looksLikeIngredient(line: String): Boolean {
        val l = line.trim()
        if (l.length > 70) return false
        if (stepMarker.containsMatchIn(l) && l.length > 30) return false
        val parsed = IngredientParser.parse(l)
        if (parsed.amount != null) return true
        return Regex("^(etwas|prise|salz|pfeffer|öl zum|fett für|butter für)", RegexOption.IGNORE_CASE).containsMatchIn(l)
    }

    /** Nur Menge (+Einheit), ohne Zutat – kommt vor, wenn Mengen in eigener Spalte stehen. */
    private fun isAmountOnly(line: String): Boolean {
        val p = IngredientParser.parse(line)
        return p.amount != null && p.name.isEmpty()
    }

    private fun isSentence(text: String) =
        text.length > 45 || (text.endsWith(".") && text.length > 25 && !looksLikeIngredient(text))

    /** Gibt Zutaten und Zeilen zurück, die eher Hinweise sind ("Wir verwenden eine Kastenform …"). */
    private fun buildIngredients(lines: List<OcrLine>): Pair<List<String>, List<String>> {
        // Fortsetzungszeilen anhängen: "(sprudelig)", "mit den Maßen …"
        val merged = mutableListOf<String>()
        for (l in lines) {
            val t = l.text
            val isContinuation = merged.isNotEmpty() &&
                (t.startsWith("(") || t.first().isLowerCase()) &&
                !merged.last().endsWith(":") && !isAmountOnly(merged.last())
            if (isContinuation) merged[merged.lastIndex] = merged.last() + " " + t else merged += t
        }
        val columns = mergeAmountColumns(merged)

        val ingredients = mutableListOf<String>()
        val notes = mutableListOf<String>()
        for (t in columns) {
            when {
                t.endsWith(":") && t.length < 50 -> ingredients += t // Zwischenüberschrift
                looksLikeIngredient(t) -> ingredients += t
                isSentence(t) -> notes += t
                else -> ingredients += t
            }
        }
        return ingredients to notes
    }

    /**
     * Steht z. B. "200 g / 2 EL / 1" untereinander und danach "Mehl / Öl / Ei",
     * werden die Zeilen paarweise zusammengeführt.
     */
    private fun mergeAmountColumns(lines: List<String>): List<String> {
        val amounts = lines.filter { isAmountOnly(it) }
        if (amounts.size >= 2 && amounts.size * 2 >= lines.size - 1) {
            val names = lines.filter { !isAmountOnly(it) && !it.endsWith(":") }
            if (names.size == amounts.size) {
                return amounts.zip(names) { a, n -> "$a $n" }
            }
        }
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (isAmountOnly(l) && i + 1 < lines.size && !looksLikeIngredient(lines[i + 1]) && !lines[i + 1].endsWith(":")) {
                out += "$l ${lines[i + 1]}"
                i += 2
            } else {
                out += l
                i++
            }
        }
        return out
    }

    // ---- Schritte ----

    private fun buildSteps(lines: List<OcrLine>): List<String> {
        val hasMarkers = lines.count { stepMarker.containsMatchIn(it.text) || stepMarkerOnly.matches(it.text) } >= 2
        val steps = mutableListOf<String>()
        val sb = StringBuilder()
        var lastBlock: Int? = null
        var lastPage: Int? = null

        fun flush() {
            val s = sb.toString().trim()
            if (s.isNotEmpty()) steps += s
            sb.clear()
        }

        for (l in lines) {
            val text = l.text
            when {
                stepMarkerOnly.matches(text) -> { flush(); lastBlock = l.block; lastPage = l.page; continue }
                hasMarkers && stepMarker.containsMatchIn(text) -> {
                    flush()
                    sb.append(text.replaceFirst(stepMarker, ""))
                }
                !hasMarkers && (l.block != lastBlock || l.page != lastPage) &&
                    (sb.isEmpty() || sb.last() in ".!?:") -> {
                    flush()
                    sb.append(text)
                }
                sb.isEmpty() -> sb.append(text)
                sb.endsWith("-") && text.firstOrNull()?.isLowerCase() == true -> {
                    sb.setLength(sb.length - 1) // Silbentrennung "Zwie-" + "beln"
                    sb.append(text)
                }
                else -> sb.append(' ').append(text)
            }
            lastBlock = l.block
            lastPage = l.page
        }
        flush()
        return steps.map { it.replace(Regex("\\s+([.,!?])"), "$1") }
    }

    private fun joinParagraph(lines: List<String>): String {
        val sb = StringBuilder()
        for (t in lines) {
            when {
                sb.isEmpty() -> sb.append(t)
                sb.endsWith("-") && t.firstOrNull()?.isLowerCase() == true -> { sb.setLength(sb.length - 1); sb.append(t) }
                else -> sb.append(' ').append(t)
            }
        }
        return sb.toString().trim()
    }
}
