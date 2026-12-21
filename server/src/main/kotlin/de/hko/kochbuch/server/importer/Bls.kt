package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.Food
import de.hko.kochbuch.api.NutritionExtra
import de.hko.kochbuch.domain.FoodSearch

/**
 * Grundnahrungsmittel aus dem Bundeslebensmittelschlüssel (BLS) 4.0 des Max Rubner-Instituts
 * (CC BY 4.0, DOI 10.25826/Data20251217-134202-0). Rund 7 000 Lebensmittel mit Nährwerten pro 100 g,
 * die mit dem Server ausgeliefert werden – für Obst, Gemüse, Mehl & Co., die bei Open Food Facts
 * oft ohne Nährwerte stehen.
 */
class Bls(val foods: List<Food>) {
    private val byCode = foods.associateBy { it.code }

    fun byCode(code: String): Food? = byCode[code]

    /** Passende Lebensmittel, die besten zuerst. Gerichte (BLS-Gruppen X, Y) stehen hinter einzelnen Lebensmitteln. */
    fun search(query: String, limit: Int = 30): List<Pair<Food, FoodSearch.Rank>> {
        val q = FoodSearch.Query(query)
        if (q.isEmpty) return emptyList()
        return foods.mapNotNull { f -> FoodSearch.rank(q, f.name, penalty = penalty(f))?.let { f to it } }
            .sortedBy { it.second }
            .take(limit)
    }

    companion object {
        const val ATTRIBUTION = "Bundeslebensmittelschlüssel (BLS) 4.0, Max Rubner-Institut, CC BY 4.0"
        private const val RESOURCE = "/bls/bls_4_0.tsv"

        /** Fertige Gerichte/Menükomponenten: bei gleicher Passung nach hinten. */
        fun penalty(food: Food) = if (food.code?.firstOrNull() in setOf('X', 'Y')) 10 else 0

        fun load(): Bls {
            val stream = Bls::class.java.getResourceAsStream(RESOURCE) ?: error("$RESOURCE fehlt")
            return Bls(stream.bufferedReader(Charsets.UTF_8).useLines { parse(it) })
        }

        /** Zeilen: code, name, kcal, protein, kohlenhydrate, fett, ges. Fett, einfach/mehrfach unges., Zucker, Ballaststoffe, Salz. */
        fun parse(lines: Sequence<String>): List<Food> = lines
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line ->
                val c = line.split('\t')
                if (c.size < 12) return@mapNotNull null
                fun num(i: Int) = c[i].trim().toDoubleOrNull()
                Food(
                    name = c[1].trim(),
                    source = Food.SOURCE_BLS,
                    code = c[0].trim(),
                    kcal100 = num(2) ?: return@mapNotNull null,
                    protein100 = num(3) ?: 0.0,
                    carbs100 = num(4) ?: 0.0,
                    fat100 = num(5) ?: 0.0,
                    extra100 = NutritionExtra.orNull(
                        NutritionExtra(
                            saturatedFat = num(6),
                            monounsaturatedFat = num(7),
                            polyunsaturatedFat = num(8),
                            sugar = num(9),
                            fiber = num(10),
                            salt = num(11),
                        ),
                    ),
                )
            }
            .toList()
    }
}
