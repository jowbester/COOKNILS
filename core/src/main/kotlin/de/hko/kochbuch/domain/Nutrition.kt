package de.hko.kochbuch.domain

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** Nährwerte: Energie in kcal, Makros in Gramm. */
@Serializable
data class Nutrition(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
) {
    operator fun plus(o: Nutrition) = Nutrition(kcal + o.kcal, protein + o.protein, carbs + o.carbs, fat + o.fat)
    operator fun times(f: Double) = Nutrition(kcal * f, protein * f, carbs * f, fat * f)

    val isZero get() = kcal == 0.0 && protein == 0.0 && carbs == 0.0 && fat == 0.0

    companion object {
        val ZERO = Nutrition()

        /** Werte pro 100 g -> Werte für [grams] Gramm. */
        fun per100(per100: Nutrition, grams: Double) = per100 * (grams / 100.0)
    }
}

/** Tagesziel: maximale kcal und Aufteilung der Makros in Prozent der Energie. */
@Serializable
data class NutritionGoal(
    val kcal: Int = 2000,
    val proteinPct: Int = 30,
    val carbsPct: Int = 40,
    val fatPct: Int = 30,
) {
    val proteinGrams get() = kcal * proteinPct / 100.0 / KCAL_PER_G_PROTEIN
    val carbsGrams get() = kcal * carbsPct / 100.0 / KCAL_PER_G_CARBS
    val fatGrams get() = kcal * fatPct / 100.0 / KCAL_PER_G_FAT
    val pctSum get() = proteinPct + carbsPct + fatPct

    companion object {
        const val KCAL_PER_G_PROTEIN = 4.0
        const val KCAL_PER_G_CARBS = 4.0
        const val KCAL_PER_G_FAT = 9.0
    }
}

/** Zahlen deutsch formatieren: 12,5 / 1.234 */
fun formatNumber(value: Double, decimals: Int = 0): String {
    if (decimals == 0) return value.roundToInt().toString()
    val f = Math.pow(10.0, decimals.toDouble())
    val r = (value * f).roundToInt() / f
    return if (r == Math.floor(r)) r.toInt().toString() else r.toString().replace('.', ',')
}

/** Liest "12,5", "12.5", " 7 " als Zahl. */
fun parseDecimal(text: String?): Double? =
    text?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

/**
 * Findet Nährwertangaben in Freitext, wie sie in Kochbüchern und auf Webseiten stehen, z. B.
 * "Pro Portion: 450 kcal, 20 g E, 15 g F, 50 g KH" oder "Eiweiß: 25,7 g · Fett 12 g · Kohlenhydrate 40 g".
 */
object NutritionText {
    private const val NUM = "(\\d+(?:[.,]\\d+)?)"

    private val kcal = listOf(
        Regex("$NUM\\s*(?:kcal|kilokalorien|cal\\b)", RegexOption.IGNORE_CASE),
        Regex("(?:kalorien|energie|brennwert)\\s*[:=]?\\s*(?:ca\\.?\\s*)?$NUM(?![\\d.,]|\\s*kj)", RegexOption.IGNORE_CASE),
    )
    private val kj = Regex("$NUM\\s*kj\\b", RegexOption.IGNORE_CASE)

    private fun macro(words: String) = listOf(
        // "Eiweiß: 20 g", "E 20 g", "Eiweiß 20g"
        Regex("(?<![\\p{L}])(?:$words)\\.?\\s*[:=]?\\s*(?:ca\\.?\\s*)?$NUM\\s*g\\b", RegexOption.IGNORE_CASE),
        // "20 g Eiweiß", "20 g E"
        Regex("$NUM\\s*g\\s+(?:$words)(?![\\p{L}])", RegexOption.IGNORE_CASE),
    )

    private val protein = macro("eiweiß|eiweiss|protein|proteine|e|eiw")
    private val carbs = macro("kohlenhydrate|kohlenhydrat|kh|carbs|ch")
    private val fat = macro("fett|fette|f|fat")

    /** Gibt die gefundenen Nährwerte zurück oder null, wenn mindestens kcal fehlen. */
    fun find(text: String): Nutrition? {
        val kcalValue = kcal.firstNotNullOfOrNull { first(it, text) }
            ?: first(kj, text)?.let { it / 4.184 }
            ?: return null
        return Nutrition(
            kcal = kcalValue,
            protein = protein.firstNotNullOfOrNull { first(it, text) } ?: 0.0,
            carbs = carbs.firstNotNullOfOrNull { first(it, text) } ?: 0.0,
            fat = fat.firstNotNullOfOrNull { first(it, text) } ?: 0.0,
        )
    }

    /** Einzelwert aus schema.org, z. B. "601 kcal", "25,73g", "12". kJ wird in kcal umgerechnet. */
    fun value(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val m = Regex(NUM).find(text) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return if (Regex("kj", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
            !Regex("kcal", RegexOption.IGNORE_CASE).containsMatchIn(text)
        ) v / 4.184 else v
    }

    private fun first(regex: Regex, text: String): Double? =
        regex.find(text)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
}

/** Schätzt, wie viel Gramm eine Zutatenmenge wiegt. */
object GramEstimator {
    private val perUnit = mapOf(
        "g" to 1.0, "gr" to 1.0, "gramm" to 1.0, "kg" to 1000.0, "kilo" to 1000.0, "mg" to 0.001,
        "ml" to 1.0, "l" to 1000.0, "liter" to 1000.0, "cl" to 10.0, "dl" to 100.0,
        "el" to 15.0, "esslöffel" to 15.0, "tbsp" to 15.0,
        "tl" to 5.0, "teelöffel" to 5.0, "tsp" to 5.0,
        "msp" to 0.5, "messerspitze" to 0.5, "messerspitzen" to 0.5,
        "prise" to 0.5, "prisen" to 0.5,
        "tasse" to 150.0, "tassen" to 150.0, "cup" to 240.0, "cups" to 240.0,
        "becher" to 200.0, "dose" to 400.0, "dosen" to 400.0,
        "pfund" to 500.0, "lb" to 454.0, "lbs" to 454.0, "oz" to 28.35,
        "zehe" to 4.0, "zehen" to 4.0, "scheibe" to 25.0, "scheiben" to 25.0,
        "bund" to 50.0, "bunde" to 50.0, "handvoll" to 30.0, "schuss" to 10.0, "spritzer" to 2.0,
        "würfel" to 42.0, "pck" to 10.0, "päckchen" to 10.0, "pkt" to 10.0,
    )

    /**
     * Gramm pro Mengeneinheit der Zutat (z. B. 1 für "200 g", 15 für "2 EL").
     * Für Stück-Angaben ohne Einheit wird [pieceGrams] (z. B. Portionsgröße des Lebensmittels) genutzt.
     */
    fun gramsPerUnit(ingredient: Ingredient, pieceGrams: Double? = null): Double? {
        val unit = ingredient.unit.lowercase().removeSuffix(".")
        if (unit.isEmpty() || unit in setOf("stück", "stk", "st", "kugel", "kugeln", "knolle", "knollen", "kopf")) {
            return pieceGrams
        }
        return perUnit[unit]
    }

    /** Gesamtgewicht der Zutat in Gramm oder null, wenn nicht abschätzbar. */
    fun grams(ingredient: Ingredient, pieceGrams: Double? = null): Double? {
        val per = gramsPerUnit(ingredient, pieceGrams) ?: return null
        return (ingredient.amount ?: 1.0) * per
    }

    /** Menge, mit der die gespeicherten Gramm pro Einheit multipliziert werden. */
    fun units(ingredient: Ingredient): Double = ingredient.amount?.takeIf { it > 0 } ?: 1.0

    /** Schlüssel, unter dem eine Zutat einem Lebensmittel zugeordnet wird (Mengenänderungen bleiben erhalten). */
    fun key(ingredient: Ingredient): String =
        ingredient.name.lowercase().replace(Regex("\\s+"), " ").trim().ifEmpty { ingredient.raw.lowercase().trim() }
}

/** Nährwerte eines Rezepts aus den zugeordneten Lebensmitteln. */
object RecipeNutritionCalc {
    /** Zuordnung: Nährwerte pro 100 g und Gramm pro Mengeneinheit der Zutat. */
    data class Link(val per100: Nutrition, val gramsPerUnit: Double)

    data class Result(
        /** Summe für das ganze Rezept (Grundmenge) */
        val total: Nutrition,
        val mapped: Int,
        val ingredients: Int,
    ) {
        val hasAny get() = mapped > 0
        fun perServing(servings: Int) = total * (1.0 / servings.coerceAtLeast(1))
    }

    fun compute(ingredients: List<Ingredient>, links: Map<String, Link>): Result {
        val real = ingredients.filter { !it.isHeader }
        var total = Nutrition.ZERO
        var mapped = 0
        for (ing in real) {
            val link = links[GramEstimator.key(ing)] ?: continue
            mapped++
            total += Nutrition.per100(link.per100, GramEstimator.units(ing) * link.gramsPerUnit)
        }
        return Result(total, mapped, real.size)
    }
}

/**
 * Zutatenliste aus getrackten Lebensmitteln: gleiche Lebensmittel werden zusammengezählt,
 * jede Zeile lautet „200 g Name“ und ist dem Lebensmittel mit genau dieser Grammzahl zugeordnet.
 */
object RecipeFromFoods {
    data class Item(val foodId: Long, val name: String, val grams: Double)

    data class Line(
        val text: String,
        /** Schlüssel der Zuordnung, siehe [GramEstimator.key] */
        val key: String,
        val foodId: Long,
        val gramsPerUnit: Double,
    )

    fun build(items: List<Item>): List<Line> {
        // Reihenfolge wie eingetragen, gleiche Lebensmittel zusammen
        val merged = LinkedHashMap<Long, Item>()
        items.filter { it.grams > 0 && it.grams.isFinite() }.forEach { item ->
            val old = merged[item.foodId]
            merged[item.foodId] = old?.copy(grams = old.grams + item.grams) ?: item
        }
        val usedKeys = HashSet<String>()
        return merged.values.map { item ->
            val base = item.name.trim().replace(Regex("\\s+"), " ").trimEnd(':').ifEmpty { "Lebensmittel" }
            // Gleich benannte, aber verschiedene Lebensmittel bekommen eigene Schlüssel
            var n = 1
            var line: String
            var ing: Ingredient
            do {
                val name = if (n == 1) base else "$base ($n)"
                line = "${formatNumber(item.grams, 1)} g $name"
                ing = IngredientParser.parse(line)
                n++
            } while (!usedKeys.add(GramEstimator.key(ing)))
            Line(line, GramEstimator.key(ing), item.foodId, item.grams / GramEstimator.units(ing))
        }
    }
}
