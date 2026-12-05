package de.hko.kochbuch.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import de.hko.kochbuch.domain.Nutrition

@Entity(tableName = "recipes")
data class RecipeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    /** Anzahl Portionen, für die das Rezept geschrieben ist */
    val servings: Int = 4,
    /** z. B. "Portionen", "Stück", "Kuchen" */
    val servingsLabel: String = "Portionen",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    /** Eine Zutat pro Eintrag, z. B. "200 g Mehl" */
    val ingredients: List<String> = emptyList(),
    /** Ein Arbeitsschritt pro Eintrag */
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val sourceUrl: String? = null,
    /** Dateiname im App-Ordner images/ */
    val imageFile: String? = null,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Nährwerte pro Portion laut Rezept (Import oder selbst eingetragen) */
    val kcal: Double? = null,
    val protein: Double? = null,
    val carbs: Double? = null,
    val fat: Double? = null,
    /** true = Angabe aus dem Rezept statt der aus den Zutaten berechneten Werte nutzen */
    val preferStatedNutrition: Boolean = false,
) {
    val statedNutrition: Nutrition?
        get() = kcal?.let { Nutrition(it, protein ?: 0.0, carbs ?: 0.0, fat ?: 0.0) }
}

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int = 0,
)

@Entity(
    tableName = "recipe_categories",
    primaryKeys = ["recipeId", "categoryId"],
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("categoryId")],
)
data class RecipeCategoryCrossRef(
    val recipeId: String,
    @ColumnInfo(name = "categoryId") val categoryId: Long,
)

data class RecipeWithCategories(
    @Embedded val recipe: RecipeEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = RecipeCategoryCrossRef::class,
            parentColumn = "recipeId",
            entityColumn = "categoryId",
        ),
    )
    val categories: List<CategoryEntity>,
)

class Converters {
    private val listSerializer = ListSerializer(String.serializer())

    @TypeConverter
    fun fromList(list: List<String>): String = Json.encodeToString(listSerializer, list)

    @TypeConverter
    fun toList(json: String): List<String> =
        if (json.isBlank()) emptyList() else Json.decodeFromString(listSerializer, json)
}

/** Eintrag im Wochenplan: ein Rezept oder ein freier Text ("Pizza bestellen"). */
@Entity(
    tableName = "plan_entries",
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("recipeId")],
)
data class PlanEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeId: String?,
    val note: String = "",
    val position: Int = 0,
)

data class PlanItem(
    @Embedded val entry: PlanEntry,
    @Relation(parentColumn = "recipeId", entityColumn = "id")
    val recipe: RecipeEntity?,
)

// ---- Kalorien-Tracking ----

/** Lebensmittel mit Nährwerten pro 100 g: selbst angelegt oder von Open Food Facts übernommen. */
@Entity(tableName = "foods", indices = [Index("barcode")])
data class FoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val brand: String = "",
    val barcode: String? = null,
    /** "custom" oder "off" (Open Food Facts) */
    val source: String = SOURCE_CUSTOM,
    val kcal100: Double,
    val protein100: Double = 0.0,
    val carbs100: Double = 0.0,
    val fat100: Double = 0.0,
    /** Gewicht einer Portion/eines Stücks in Gramm (optional) */
    val servingGrams: Double? = null,
    val lastUsed: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Favorit: oben in der Auswahl, dauerhaft lokal gespeichert und damit auch offline verfügbar */
    val favorite: Boolean = false,
) {
    val per100 get() = Nutrition(kcal100, protein100, carbs100, fat100)
    val isCustom get() = source == SOURCE_CUSTOM
    val displayName get() = if (brand.isBlank()) name else "$name ($brand)"

    companion object {
        const val SOURCE_CUSTOM = "custom"
        const val SOURCE_OFF = "off"
    }
}

/**
 * Ein Eintrag im Ernährungstagebuch. Die Nährwerte werden beim Eintragen festgehalten,
 * damit der Verlauf stimmt, auch wenn Lebensmittel oder Rezepte später geändert werden.
 */
@Entity(tableName = "log_entries", indices = [Index("day")])
data class LogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Tag als LocalDate.toEpochDay() */
    val day: Long,
    val time: Long = System.currentTimeMillis(),
    val name: String,
    /** Menge und Einheit, z. B. 150 "g" oder 40 "%" (vom Rezept) oder 1 "" (Schnelleintrag) */
    val amount: Double = 1.0,
    val amountUnit: String = "",
    val kcal: Double,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val foodId: Long? = null,
    val recipeId: String? = null,
) {
    val nutrition get() = Nutrition(kcal, protein, carbs, fat)
}

/** Zuordnung einer Rezeptzutat zu einem Lebensmittel. */
@Entity(
    tableName = "ingredient_foods",
    primaryKeys = ["recipeId", "ingredientKey"],
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = FoodEntity::class,
            parentColumns = ["id"],
            childColumns = ["foodId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("foodId")],
)
data class IngredientFood(
    val recipeId: String,
    /** Zutatenname in Kleinbuchstaben, siehe GramEstimator.key */
    val ingredientKey: String,
    val foodId: Long,
    /** Gramm pro Mengeneinheit der Zutat (z. B. 1 bei "200 g", 80 bei "2 Zwiebeln") */
    val gramsPerUnit: Double,
)

data class IngredientFoodWithFood(
    @Embedded val link: IngredientFood,
    @Relation(parentColumn = "foodId", entityColumn = "id")
    val food: FoodEntity?,
)
