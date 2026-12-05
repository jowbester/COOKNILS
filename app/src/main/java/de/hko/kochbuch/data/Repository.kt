package de.hko.kochbuch.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import de.hko.kochbuch.domain.NutritionGoal
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

/** Ein noch nicht gespeichertes Rezept, z. B. frisch importiert oder gescannt. */
data class RecipeDraft(
    val id: String? = null,
    val title: String = "",
    val description: String = "",
    val servings: Int = 4,
    val servingsLabel: String = "Portionen",
    val prepTime: String = "",
    val cookTime: String = "",
    val totalTime: String = "",
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val notes: String = "",
    val sourceUrl: String? = null,
    /** Bild aus dem Internet (Import) */
    val imageUrl: String? = null,
    /** Bild vom Handy (Kamera/Galerie) */
    val imageUri: Uri? = null,
    /** Bereits gespeichertes Bild */
    val imageFile: String? = null,
    val categoryNames: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAt: Long? = null,
    /** Nährwerte pro Portion (aus Import oder selbst eingetragen) */
    val nutrition: de.hko.kochbuch.domain.Nutrition? = null,
)

fun RecipeWithCategories.toDraft() = RecipeDraft(
    id = recipe.id,
    title = recipe.title,
    description = recipe.description,
    servings = recipe.servings,
    servingsLabel = recipe.servingsLabel,
    prepTime = recipe.prepTime,
    cookTime = recipe.cookTime,
    totalTime = recipe.totalTime,
    ingredients = recipe.ingredients,
    steps = recipe.steps,
    notes = recipe.notes,
    sourceUrl = recipe.sourceUrl,
    imageFile = recipe.imageFile,
    categoryNames = categories.map { it.name },
    favorite = recipe.favorite,
    createdAt = recipe.createdAt,
    nutrition = recipe.statedNutrition,
)

/** Speichert Rezeptbilder verkleinert im App-Ordner. */
class ImageStore(private val context: Context, private val http: OkHttpClient) {
    val dir: File = File(context.filesDir, "images").apply { mkdirs() }

    fun file(name: String) = File(dir, name)

    suspend fun saveFromUri(uri: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = decodeScaled(context, uri, 1600)
        writeJpeg(bitmap)
    }

    suspend fun saveFromUrl(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val sample = sampleSize(opts.outWidth, opts.outHeight, 1600)
                val bmp = BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                ) ?: return@use null
                writeJpeg(bmp)
            }
        }.getOrNull()
    }

    fun saveBytes(name: String, bytes: ByteArray) {
        file(name).writeBytes(bytes)
    }

    fun delete(name: String?) {
        if (name != null) file(name).delete()
    }

    private fun writeJpeg(bitmap: Bitmap): String {
        val name = "${UUID.randomUUID()}.jpg"
        FileOutputStream(file(name)).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return name
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0 Mobile Safari/537.36"

        fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
            var sample = 1
            while (max(w, h) / (sample * 2) >= maxSide) sample *= 2
            return sample
        }

        /** Lädt ein Bild verkleinert und richtig gedreht. */
        fun decodeScaled(context: Context, uri: Uri, maxSide: Int): Bitmap {
            return if (Build.VERSION.SDK_INT >= 28) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    if (longest > maxSide) {
                        val scale = maxSide.toFloat() / longest
                        decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
                val sample = sampleSize(opts.outWidth, opts.outHeight, maxSide)
                context.contentResolver.openInputStream(uri).use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: error("Bild konnte nicht gelesen werden")
            }
        }
    }
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

class Settings(private val context: Context) {
    // Schlüsselnamen von früher beibehalten, damit gespeicherte Werte erhalten bleiben
    private val keyApi = stringPreferencesKey("claude_api_key")
    private val keyModel = stringPreferencesKey("claude_model")
    private val keyProvider = stringPreferencesKey("ai_provider")
    private val keyBaseUrl = stringPreferencesKey("ai_base_url")

    val apiKey: Flow<String> = context.settingsStore.data.map { it[keyApi].orEmpty() }

    val ai: Flow<AiConfig> = context.settingsStore.data.map {
        val provider = AiProvider.fromId(it[keyProvider])
        AiConfig(
            provider = provider,
            apiKey = it[keyApi].orEmpty(),
            model = it[keyModel] ?: provider.defaultModel,
            baseUrl = it[keyBaseUrl].orEmpty(),
        )
    }

    suspend fun aiNow() = ai.first()

    private val keyGoalKcal = intPreferencesKey("goal_kcal")
    private val keyGoalProtein = intPreferencesKey("goal_protein_pct")
    private val keyGoalCarbs = intPreferencesKey("goal_carbs_pct")
    private val keyGoalFat = intPreferencesKey("goal_fat_pct")

    val goal: Flow<NutritionGoal> = context.settingsStore.data.map {
        val d = NutritionGoal()
        NutritionGoal(
            kcal = it[keyGoalKcal] ?: d.kcal,
            proteinPct = it[keyGoalProtein] ?: d.proteinPct,
            carbsPct = it[keyGoalCarbs] ?: d.carbsPct,
            fatPct = it[keyGoalFat] ?: d.fatPct,
        )
    }

    suspend fun setGoal(goal: NutritionGoal) {
        context.settingsStore.edit {
            it[keyGoalKcal] = goal.kcal
            it[keyGoalProtein] = goal.proteinPct
            it[keyGoalCarbs] = goal.carbsPct
            it[keyGoalFat] = goal.fatPct
        }
    }

    suspend fun setAi(config: AiConfig) {
        context.settingsStore.edit {
            it[keyProvider] = config.provider.id
            it[keyApi] = config.apiKey.trim()
            it[keyModel] = config.model.trim()
            it[keyBaseUrl] = config.baseUrl.trim()
        }
    }
}

class RecipeRepository(
    private val db: KochbuchDatabase,
    val images: ImageStore,
) {
    private val recipes = db.recipeDao()
    private val categories = db.categoryDao()
    private val plan = db.planDao()

    fun observeRecipes() = recipes.observeAll()
    fun observeRecipe(id: String) = recipes.observe(id)
    fun observeCategories() = categories.observeAll()

    suspend fun getRecipe(id: String) = recipes.get(id)
    suspend fun getAllRecipes() = recipes.getAll()
    suspend fun getCategories() = categories.getAll()

    suspend fun setFavorite(id: String, favorite: Boolean) = recipes.setFavorite(id, favorite)

    /** Speichert einen Entwurf (neu oder geändert) und gibt die Rezept-ID zurück. */
    suspend fun saveDraft(draft: RecipeDraft, categoryIds: Set<Long>): String {
        val id = draft.id ?: UUID.randomUUID().toString()
        val old = draft.id?.let { recipes.get(it) }?.recipe

        var imageFile = draft.imageFile
        when {
            draft.imageUri != null -> imageFile = images.saveFromUri(draft.imageUri)
            draft.imageUrl != null -> imageFile = images.saveFromUrl(draft.imageUrl) ?: imageFile
        }
        if (old?.imageFile != null && old.imageFile != imageFile) images.delete(old.imageFile)

        val now = System.currentTimeMillis()
        val entity = RecipeEntity(
            id = id,
            title = draft.title.trim().ifEmpty { "Ohne Titel" },
            description = draft.description.trim(),
            servings = draft.servings.coerceAtLeast(1),
            servingsLabel = draft.servingsLabel.trim().ifEmpty { "Portionen" },
            prepTime = draft.prepTime.trim(),
            cookTime = draft.cookTime.trim(),
            totalTime = draft.totalTime.trim(),
            ingredients = draft.ingredients.map { it.trim() }.filter { it.isNotEmpty() },
            steps = draft.steps.map { it.trim() }.filter { it.isNotEmpty() },
            notes = draft.notes.trim(),
            sourceUrl = draft.sourceUrl?.trim()?.ifEmpty { null },
            imageFile = imageFile,
            favorite = draft.favorite,
            createdAt = old?.createdAt ?: draft.createdAt ?: now,
            updatedAt = now,
            kcal = draft.nutrition?.kcal,
            protein = draft.nutrition?.protein,
            carbs = draft.nutrition?.carbs,
            fat = draft.nutrition?.fat,
            preferStatedNutrition = old?.preferStatedNutrition ?: false,
        )
        recipes.save(entity, categoryIds)
        return id
    }

    /** Für den Backup-Import: Rezept 1:1 übernehmen. */
    suspend fun putRecipe(entity: RecipeEntity, categoryIds: Set<Long>) = recipes.save(entity, categoryIds)

    suspend fun deleteRecipe(id: String) {
        val r = recipes.get(id)
        recipes.delete(id)
        images.delete(r?.recipe?.imageFile)
    }

    suspend fun addCategory(name: String): Long {
        val clean = name.trim()
        categories.getAll().firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return it.id }
        return categories.insert(CategoryEntity(name = clean, position = categories.nextPosition()))
    }

    suspend fun renameCategory(category: CategoryEntity, name: String) =
        categories.update(listOf(category.copy(name = name.trim())))

    suspend fun deleteCategory(id: Long) = categories.delete(id)

    suspend fun moveCategory(category: CategoryEntity, delta: Int) {
        val list = categories.getAll().toMutableList()
        val index = list.indexOfFirst { it.id == category.id }
        val target = index + delta
        if (index < 0 || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        categories.update(list.mapIndexed { i, c -> c.copy(position = i) })
    }

    // ---- Wochenplan ----

    fun observePlan() = plan.observeAll()
    fun observePlannedIds() = plan.observePlannedIds()
    suspend fun getPlan() = plan.getAll()

    suspend fun addToPlan(recipeId: String?, note: String = "") {
        plan.insert(PlanEntry(recipeId = recipeId, note = note.trim(), position = plan.nextPosition()))
    }

    suspend fun removeFromPlan(entryId: Long) = plan.delete(entryId)
    suspend fun removeRecipeFromPlan(recipeId: String) = plan.deleteByRecipe(recipeId)
    suspend fun clearPlan() = plan.clear()

    suspend fun movePlanEntry(entryId: Long, delta: Int) {
        val list = plan.getAll().map { it.entry }.toMutableList()
        val index = list.indexOfFirst { it.id == entryId }
        val target = index + delta
        if (index < 0 || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        plan.update(list.mapIndexed { i, e -> e.copy(position = i) })
    }

    suspend fun findBySourceUrl(url: String) = recipes.findIdBySourceUrl(url)

    /** Kategorie-Vorschlag für einen neuen Entwurf (Quelle + Stichworte im Titel). */
    suspend fun guessCategoryIds(draft: RecipeDraft): Set<Long> {
        val existing = categories.getAll()
        val names = de.hko.kochbuch.domain.CategoryGuesser.guess(
            draft.title, draft.categoryNames, existing.map { it.name },
        )
        return existing.filter { c -> names.any { it.equals(c.name, ignoreCase = true) } }.map { it.id }.toSet()
    }

    /** Ordnet Kategorienamen (z. B. aus Import/KI) bestehenden Kategorien zu. */
    suspend fun matchCategoryIds(names: List<String>): Set<Long> {
        val all = categories.getAll()
        return names.mapNotNull { n ->
            all.firstOrNull { it.name.equals(n.trim(), ignoreCase = true) }?.id
        }.toSet()
    }
}
