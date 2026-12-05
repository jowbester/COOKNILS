package de.hko.kochbuch.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
abstract class RecipeDao {
    @Transaction
    @Query("SELECT * FROM recipes ORDER BY title COLLATE NOCASE")
    abstract fun observeAll(): Flow<List<RecipeWithCategories>>

    @Transaction
    @Query("SELECT * FROM recipes ORDER BY title COLLATE NOCASE")
    abstract suspend fun getAll(): List<RecipeWithCategories>

    @Transaction
    @Query("SELECT * FROM recipes WHERE id = :id")
    abstract fun observe(id: String): Flow<RecipeWithCategories?>

    @Transaction
    @Query("SELECT * FROM recipes WHERE id = :id")
    abstract suspend fun get(id: String): RecipeWithCategories?

    @Query("SELECT id FROM recipes WHERE sourceUrl = :url LIMIT 1")
    abstract suspend fun findIdBySourceUrl(url: String): String?

    @Upsert
    abstract suspend fun upsert(recipe: RecipeEntity)

    @Query("DELETE FROM recipes WHERE id = :id")
    abstract suspend fun delete(id: String)

    @Query("UPDATE recipes SET favorite = :favorite WHERE id = :id")
    abstract suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE recipes SET preferStatedNutrition = :prefer WHERE id = :id")
    abstract suspend fun setPreferStatedNutrition(id: String, prefer: Boolean)

    @Query("DELETE FROM recipe_categories WHERE recipeId = :recipeId")
    abstract suspend fun clearCategories(recipeId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addCategoryRefs(refs: List<RecipeCategoryCrossRef>)

    @Transaction
    open suspend fun save(recipe: RecipeEntity, categoryIds: Collection<Long>) {
        upsert(recipe)
        clearCategories(recipe.id)
        if (categoryIds.isNotEmpty()) {
            addCategoryRefs(categoryIds.map { RecipeCategoryCrossRef(recipe.id, it) })
        }
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY position, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY position, name COLLATE NOCASE")
    suspend fun getAll(): List<CategoryEntity>

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(categories: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM categories")
    suspend fun nextPosition(): Int
}

@Dao
interface PlanDao {
    @Transaction
    @Query("SELECT * FROM plan_entries ORDER BY position, id")
    fun observeAll(): Flow<List<PlanItem>>

    @Transaction
    @Query("SELECT * FROM plan_entries ORDER BY position, id")
    suspend fun getAll(): List<PlanItem>

    @Query("SELECT recipeId FROM plan_entries WHERE recipeId IS NOT NULL")
    fun observePlannedIds(): Flow<List<String>>

    @Insert
    suspend fun insert(entry: PlanEntry): Long

    @Update
    suspend fun update(entries: List<PlanEntry>)

    @Query("DELETE FROM plan_entries WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM plan_entries WHERE recipeId = :recipeId")
    suspend fun deleteByRecipe(recipeId: String)

    @Query("DELETE FROM plan_entries")
    suspend fun clear()

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM plan_entries")
    suspend fun nextPosition(): Int
}

/** Tagessumme im Ernährungstagebuch */
data class DayTotal(
    val day: Long,
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
)

@Dao
interface FoodDao {
    @Query("SELECT * FROM foods WHERE source = 'custom' ORDER BY name COLLATE NOCASE")
    fun observeCustom(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<FoodEntity>

    @Query(
        "SELECT * FROM foods WHERE name LIKE '%' || :query || '%' OR brand LIKE '%' || :query || '%' " +
            "ORDER BY favorite DESC, (source = 'custom') DESC, lastUsed DESC, name COLLATE NOCASE LIMIT 50",
    )
    suspend fun search(query: String): List<FoodEntity>

    @Query("SELECT * FROM foods WHERE lastUsed > 0 ORDER BY lastUsed DESC LIMIT 30")
    fun observeRecent(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods WHERE favorite = 1 ORDER BY name COLLATE NOCASE")
    fun observeFavorites(): Flow<List<FoodEntity>>

    @Query("SELECT * FROM foods WHERE source = 'custom' OR favorite = 1 ORDER BY favorite DESC, name COLLATE NOCASE")
    fun observeOwnAndFavorites(): Flow<List<FoodEntity>>

    @Query("UPDATE foods SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("SELECT * FROM foods WHERE barcode = :barcode ORDER BY (source = 'custom') DESC LIMIT 1")
    suspend fun byBarcode(barcode: String): FoodEntity?

    @Query("SELECT * FROM foods WHERE id = :id")
    suspend fun get(id: Long): FoodEntity?

    @Insert
    suspend fun insert(food: FoodEntity): Long

    @Update
    suspend fun update(food: FoodEntity)

    @Query("UPDATE foods SET lastUsed = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("DELETE FROM foods WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface LogDao {
    @Query("SELECT * FROM log_entries WHERE day = :day ORDER BY time, id")
    fun observeDay(day: Long): Flow<List<LogEntry>>

    @Query(
        "SELECT day, SUM(kcal) AS kcal, SUM(protein) AS protein, SUM(carbs) AS carbs, SUM(fat) AS fat " +
            "FROM log_entries WHERE day BETWEEN :from AND :to GROUP BY day ORDER BY day",
    )
    fun observeTotals(from: Long, to: Long): Flow<List<DayTotal>>

    @Query("SELECT * FROM log_entries ORDER BY day, time, id")
    suspend fun getAll(): List<LogEntry>

    @Query("SELECT COUNT(*) FROM log_entries WHERE day = :day AND time = :time AND name = :name")
    suspend fun count(day: Long, time: Long, name: String): Int

    @Insert
    suspend fun insert(entry: LogEntry): Long

    @Update
    suspend fun update(entry: LogEntry)

    @Query("DELETE FROM log_entries WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface IngredientFoodDao {
    @Transaction
    @Query("SELECT * FROM ingredient_foods WHERE recipeId = :recipeId")
    fun observeForRecipe(recipeId: String): Flow<List<IngredientFoodWithFood>>

    @Transaction
    @Query("SELECT * FROM ingredient_foods WHERE recipeId = :recipeId")
    suspend fun getForRecipe(recipeId: String): List<IngredientFoodWithFood>

    @Query("SELECT * FROM ingredient_foods")
    suspend fun getAll(): List<IngredientFood>

    @Upsert
    suspend fun upsert(link: IngredientFood)

    @Query("DELETE FROM ingredient_foods WHERE recipeId = :recipeId AND ingredientKey = :key")
    suspend fun delete(recipeId: String, key: String)
}

/** Version 3 -> 4: Lebensmittel als Favorit */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `foods` ADD COLUMN `favorite` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 2 -> 3: Nährwerte und Kalorien-Tracking */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `recipes` ADD COLUMN `kcal` REAL")
        db.execSQL("ALTER TABLE `recipes` ADD COLUMN `protein` REAL")
        db.execSQL("ALTER TABLE `recipes` ADD COLUMN `carbs` REAL")
        db.execSQL("ALTER TABLE `recipes` ADD COLUMN `fat` REAL")
        db.execSQL("ALTER TABLE `recipes` ADD COLUMN `preferStatedNutrition` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `foods` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `brand` TEXT NOT NULL, " +
                "`barcode` TEXT, `source` TEXT NOT NULL, `kcal100` REAL NOT NULL, `protein100` REAL NOT NULL, " +
                "`carbs100` REAL NOT NULL, `fat100` REAL NOT NULL, `servingGrams` REAL, " +
                "`lastUsed` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_foods_barcode` ON `foods` (`barcode`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `log_entries` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `day` INTEGER NOT NULL, `time` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL, `amount` REAL NOT NULL, `amountUnit` TEXT NOT NULL, `kcal` REAL NOT NULL, " +
                "`protein` REAL NOT NULL, `carbs` REAL NOT NULL, `fat` REAL NOT NULL, `foodId` INTEGER, `recipeId` TEXT)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_log_entries_day` ON `log_entries` (`day`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ingredient_foods` (" +
                "`recipeId` TEXT NOT NULL, `ingredientKey` TEXT NOT NULL, `foodId` INTEGER NOT NULL, " +
                "`gramsPerUnit` REAL NOT NULL, PRIMARY KEY(`recipeId`, `ingredientKey`), " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`foodId`) REFERENCES `foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ingredient_foods_foodId` ON `ingredient_foods` (`foodId`)")
    }
}

/** Version 1 -> 2: Wochenplan */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `plan_entries` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`recipeId` TEXT, " +
                "`note` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`recipeId`) REFERENCES `recipes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_entries_recipeId` ON `plan_entries` (`recipeId`)")
    }
}

@Database(
    entities = [
        RecipeEntity::class, CategoryEntity::class, RecipeCategoryCrossRef::class, PlanEntry::class,
        FoodEntity::class, LogEntry::class, IngredientFood::class,
    ],
    version = 4,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class KochbuchDatabase : RoomDatabase() {
    abstract fun recipeDao(): RecipeDao
    abstract fun categoryDao(): CategoryDao
    abstract fun planDao(): PlanDao
    abstract fun foodDao(): FoodDao
    abstract fun logDao(): LogDao
    abstract fun ingredientFoodDao(): IngredientFoodDao

    companion object {
        val DEFAULT_CATEGORIES = listOf("Salat", "Hauptgericht", "Süßes", "Soßen")

        fun create(context: Context): KochbuchDatabase =
            Room.databaseBuilder(context, KochbuchDatabase::class.java, "kochbuch.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        DEFAULT_CATEGORIES.forEachIndexed { index, name ->
                            db.execSQL(
                                "INSERT INTO categories (name, position) VALUES (?, ?)",
                                arrayOf<Any>(name, index),
                            )
                        }
                    }
                })
                .build()
    }
}
