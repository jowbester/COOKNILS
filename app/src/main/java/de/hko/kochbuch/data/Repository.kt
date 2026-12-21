package de.hko.kochbuch.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.hko.kochbuch.api.AiSettings
import de.hko.kochbuch.api.BackupImportResult
import de.hko.kochbuch.api.Category
import de.hko.kochbuch.api.CheckInput
import de.hko.kochbuch.api.FlagInput
import de.hko.kochbuch.api.IdResponse
import de.hko.kochbuch.api.ImageResponse
import de.hko.kochbuch.api.LoginRequest
import de.hko.kochbuch.api.LoginResponse
import de.hko.kochbuch.api.MoveInput
import de.hko.kochbuch.api.MqttSendResult
import de.hko.kochbuch.api.MqttSettings
import de.hko.kochbuch.api.NameInput
import de.hko.kochbuch.api.PasswordChange
import de.hko.kochbuch.api.PlanInput
import de.hko.kochbuch.api.Recipe
import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.api.ServingsInput
import de.hko.kochbuch.api.SetupState
import de.hko.kochbuch.api.ShoppingState
import de.hko.kochbuch.api.User
import de.hko.kochbuch.domain.NutritionGoal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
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
    /** Bild aus dem Internet (Import), lädt der Server beim Speichern herunter */
    val imageUrl: String? = null,
    /** Bild vom Handy (Kamera/Galerie), wird beim Speichern hochgeladen */
    val imageUri: Uri? = null,
    /** Bereits gespeichertes Bild */
    val imageFile: String? = null,
    val categoryNames: List<String> = emptyList(),
    /** Kategorien (beim Bearbeiten die bisherigen, beim Import der Vorschlag des Servers) */
    val categoryIds: Set<Long>? = null,
    val favorite: Boolean = false,
    val createdAt: Long? = null,
    /** Nährwerte pro Portion (aus Import oder selbst eingetragen) */
    val nutrition: de.hko.kochbuch.domain.Nutrition? = null,
    /** Stand, der bearbeitet wird: schützt vor dem Überschreiben fremder Änderungen */
    val baseUpdatedAt: Long? = null,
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
    categoryIds = recipe.categoryIds.toSet(),
    favorite = recipe.favorite,
    createdAt = recipe.createdAt,
    nutrition = recipe.statedNutrition,
    baseUpdatedAt = recipe.updatedAt,
)

/** Entwurf aus einem Import des Servers. */
fun RecipeInput.toDraft() = RecipeDraft(
    title = title,
    description = description,
    servings = servings,
    servingsLabel = servingsLabel,
    prepTime = prepTime,
    cookTime = cookTime,
    totalTime = totalTime,
    ingredients = ingredients,
    steps = steps,
    notes = notes,
    sourceUrl = sourceUrl,
    imageUrl = imageUrl,
    imageFile = imageFile,
    categoryNames = categoryNames,
    categoryIds = categoryIds.toSet().takeIf { it.isNotEmpty() },
    nutrition = nutrition,
)

/** Rezeptbilder: liegen auf dem Server, Fotos vom Handy werden verkleinert hochgeladen. */
class ImageStore(private val context: Context, private val api: Api) {

    /** Adresse für Coil (das Token hängt der HTTP-Client an). */
    fun url(name: String?): String? = name?.let { api.imageUrl(it) }

    /** Lädt ein Foto vom Handy hoch und gibt den Dateinamen auf dem Server zurück. */
    suspend fun upload(uri: Uri, maxSide: Int = 1600): String {
        val bytes = jpeg(context, uri, maxSide)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "foto.jpg", bytes.toRequestBody(Api.JPEG))
            .build()
        return api.upload<ImageResponse>("api/images", body).file
    }

    companion object {
        fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
            var sample = 1
            while (max(w, h) / (sample * 2) >= maxSide) sample *= 2
            return sample
        }

        /** Foto verkleinert als JPEG (für Uploads). */
        suspend fun jpeg(context: Context, uri: Uri, maxSide: Int, quality: Int = 85): ByteArray =
            withContext(Dispatchers.IO) {
                val bitmap = decodeScaled(context, uri, maxSide)
                ByteArrayOutputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)
                    it.toByteArray()
                }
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

        /** Dateiname einer geteilten/gewählten Datei. */
        fun fileName(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Angemeldet bei [server] als [user]. */
data class Session(val server: String, val token: String, val user: User)

/** Serveradresse und Anmeldung (auf dem Handy gespeichert). */
class ServerSettings(private val context: Context, private val api: Api) {
    private val keyServer = stringPreferencesKey("server_url")
    private val keyToken = stringPreferencesKey("server_token")
    private val keyUserId = longPreferencesKey("server_user_id")
    private val keyUserName = stringPreferencesKey("server_user_name")
    private val keyAdmin = booleanPreferencesKey("server_user_admin")

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session

    /** Zuletzt genutzte Serveradresse (auch nach dem Abmelden). */
    val lastServer: Flow<String> = context.settingsStore.data.map { it[keyServer].orEmpty() }

    /** Liest die gespeicherte Anmeldung (beim App-Start). */
    suspend fun load(): Session? {
        val prefs = context.settingsStore.data.first()
        val server = prefs[keyServer]
        val token = prefs[keyToken]
        val name = prefs[keyUserName]
        val session = if (server != null && token != null && name != null) {
            Session(server, token, User(prefs[keyUserId] ?: 0, name, prefs[keyAdmin] ?: false))
        } else {
            null
        }
        api.configure(server, session?.token)
        _session.value = session
        return session
    }

    /** Prüft die Adresse: gibt es dort einen Kochbuch-Server? */
    suspend fun check(server: String): SetupState {
        val base = Api.normalizeServer(server) ?: throw ApiException(0, "Bitte eine Adresse eingeben")
        val request = Request.Builder().url(base.resolve("api/setup")!!).build()
        val text = api.execute(request) { it.body?.string().orEmpty() }
        return runCatching { api.json.decodeFromString(SetupState.serializer(), text) }
            .getOrElse { throw ApiException(0, "Unter dieser Adresse läuft kein Kochbuch-Server") }
    }

    /** Anmelden ([setup] = erster Start: Konto anlegen). */
    suspend fun login(server: String, name: String, password: String, setup: Boolean = false): Session {
        val base = Api.normalizeServer(server) ?: throw ApiException(0, "Bitte eine Adresse eingeben")
        val body = api.encode(LoginRequest(name.trim(), password, client = "android"))
        val request = Request.Builder().url(base.resolve(if (setup) "api/setup" else "api/login")!!).post(body).build()
        val text = api.execute(request) { it.body?.string().orEmpty() }
        val response = api.json.decodeFromString(LoginResponse.serializer(), text)
        val token = response.token ?: throw ApiException(0, "Der Server hat kein Anmelde-Token geschickt")
        val session = Session(base.toString().trimEnd('/'), token, response.user)
        save(session)
        return session
    }

    suspend fun changePassword(old: String, new: String) {
        val response: LoginResponse = api.put("api/me/password", PasswordChange(old, new))
        // Alle Sitzungen wurden beendet: mit dem neuen Token weitermachen
        val current = _session.value ?: return
        response.token?.let { save(current.copy(token = it)) }
    }

    suspend fun logout() {
        runCatching { api.call("POST", "api/logout", ByteArray(0).toRequestBody(null)) }
        clearToken()
    }

    /** Anmeldung ungültig (z. B. Passwort geändert): zurück zum Anmelde-Bildschirm. */
    suspend fun clearToken() {
        context.settingsStore.edit { it.remove(keyToken) }
        api.configure(api.baseUrl?.toString(), null)
        _session.value = null
    }

    private suspend fun save(session: Session) {
        context.settingsStore.edit {
            it[keyServer] = session.server
            it[keyToken] = session.token
            it[keyUserId] = session.user.id
            it[keyUserName] = session.user.name
            it[keyAdmin] = session.user.admin
        }
        api.configure(session.server, session.token)
        _session.value = session
    }
}

/** Einstellungen der angemeldeten Person, die auf dem Server liegen (Ziele, KI). */
class Settings(private val api: Api, private val live: Live) {

    val goal: Flow<NutritionGoal> = live.watch(Live.GOAL) { api.get<NutritionGoal>("api/goal") }

    suspend fun setGoal(goal: NutritionGoal) {
        api.send("PUT", "api/goal", goal)
        live.touch(Live.GOAL)
    }

    /** KI-Einstellungen; der Schlüssel kommt nur maskiert ("…abcd") zurück. */
    val ai: Flow<AiConfig> = live.watch(Live.AI) { api.get<AiSettings>("api/settings/ai") }.map {
        val provider = AiProvider.fromId(it.provider)
        AiConfig(provider = provider, apiKey = it.apiKey, model = it.model.ifBlank { provider.defaultModel }, baseUrl = it.baseUrl)
    }

    val hasAiKey: Flow<Boolean> = ai.map { it.apiKey.isNotBlank() }

    /** [AiConfig.apiKey] unverändert (maskiert) = Schlüssel behalten, "-" = löschen. */
    suspend fun setAi(config: AiConfig) {
        api.put<AiSettings, AiSettings>(
            "api/settings/ai",
            AiSettings(provider = config.provider.id, apiKey = config.apiKey, model = config.model, baseUrl = config.baseUrl),
        )
        live.touch(Live.AI)
    }

    /** Home Assistant (MQTT) – gilt für den ganzen Server, nur für Admins. Passwort kommt nie zurück. */
    suspend fun mqtt(): MqttSettings = api.get("api/settings/mqtt")

    /** [MqttSettings.password] leer = behalten, "-" = löschen. */
    suspend fun setMqtt(settings: MqttSettings): MqttSettings = api.put("api/settings/mqtt", settings)

    /** Summen von heute sofort senden. */
    suspend fun sendMqtt(): MqttSendResult = api.post<Map<String, String>, MqttSendResult>("api/settings/mqtt/send", emptyMap())
}

/** Rezepte, Kategorien, Wochenplan und Einkaufsliste (für alle gemeinsam). */
class RecipeRepository(
    private val api: Api,
    private val live: Live,
    val images: ImageStore,
    scope: CoroutineScope,
) {
    private val recipes: Flow<List<RecipeEntity>> =
        live.watch(Live.RECIPES) { api.get<List<Recipe>>("api/recipes").map { it.toEntity() } }
            .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val categories: Flow<List<CategoryEntity>> =
        live.watch(Live.CATEGORIES) { api.get<List<Category>>("api/categories") }
            .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val plan: Flow<List<PlanEntry>> =
        live.watch(Live.PLAN) { api.get<List<PlanEntry>>("api/plan") }
            .shareIn(scope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private fun withCategories(recipe: RecipeEntity, all: List<CategoryEntity>): RecipeWithCategories {
        val byId = all.associateBy { it.id }
        return RecipeWithCategories(recipe, recipe.categoryIds.mapNotNull { byId[it] })
    }

    fun observeRecipes(): Flow<List<RecipeWithCategories>> =
        combine(recipes, categories) { list, cats -> list.map { withCategories(it, cats) } }

    fun observeRecipe(id: String): Flow<RecipeWithCategories?> =
        combine(live.watch(Live.RECIPES) { fetchRecipe(id) }, categories) { r, cats ->
            r?.let { withCategories(it, cats) }
        }

    fun observeCategories(): Flow<List<CategoryEntity>> = categories

    private suspend fun fetchRecipe(id: String): RecipeEntity? = try {
        api.get<Recipe>("api/recipes/${Uri.encode(id)}").toEntity()
    } catch (e: ApiException) {
        if (e.code == 404) null else throw e
    }

    suspend fun getRecipe(id: String): RecipeWithCategories? =
        fetchRecipe(id)?.let { withCategories(it, getCategories()) }

    suspend fun getCategories(): List<CategoryEntity> = api.get("api/categories")

    suspend fun setFavorite(id: String, favorite: Boolean) {
        api.send("PUT", "api/recipes/${Uri.encode(id)}/favorite", FlagInput(favorite))
        live.touch(Live.RECIPES)
    }

    /** Speichert einen Entwurf (neu oder geändert) und gibt die Rezept-ID zurück. */
    suspend fun saveDraft(draft: RecipeDraft, categoryIds: Set<Long>): String {
        var imageFile = draft.imageFile
        var imageUrl: String? = null
        when {
            draft.imageUri != null -> imageFile = images.upload(draft.imageUri)
            draft.imageUrl != null -> imageUrl = draft.imageUrl
        }
        val input = RecipeInput(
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
            imageUrl = imageUrl,
            categoryIds = categoryIds.toList(),
            nutrition = draft.nutrition,
            favorite = draft.favorite,
            baseUpdatedAt = draft.baseUpdatedAt,
            createdAt = draft.createdAt,
        )
        val response: IdResponse = if (draft.id == null) {
            api.post("api/recipes", input)
        } else {
            api.put("api/recipes/${Uri.encode(draft.id)}", input)
        }
        live.touch(Live.RECIPES, Live.PLAN, Live.SHOPPING)
        return response.id
    }

    suspend fun deleteRecipe(id: String) {
        api.delete("api/recipes/${Uri.encode(id)}")
        live.touch(Live.RECIPES, Live.PLAN, Live.SHOPPING)
    }

    suspend fun addCategory(name: String): Long {
        val response: IdResponse = api.post("api/categories", NameInput(name.trim()))
        live.touch(Live.CATEGORIES)
        return response.id.toLong()
    }

    suspend fun renameCategory(category: CategoryEntity, name: String) {
        api.send("PUT", "api/categories/${category.id}", NameInput(name.trim()))
        live.touch(Live.CATEGORIES)
    }

    suspend fun deleteCategory(id: Long) {
        api.delete("api/categories/$id")
        live.touch(Live.CATEGORIES, Live.RECIPES)
    }

    suspend fun moveCategory(category: CategoryEntity, delta: Int) {
        api.send("POST", "api/categories/${category.id}/move", MoveInput(delta))
        live.touch(Live.CATEGORIES)
    }

    // ---- Wochenplan ----

    fun observePlan(): Flow<List<PlanItem>> = combine(plan, recipes) { entries, list ->
        val byId = list.associateBy { it.id }
        entries.map { PlanItem(it, it.recipeId?.let(byId::get)) }
    }

    fun observePlannedIds(): Flow<List<String>> = plan.map { entries -> entries.mapNotNull { it.recipeId } }

    suspend fun addToPlan(recipeId: String?, note: String = "") {
        api.post<PlanInput, IdResponse>("api/plan", PlanInput(recipeId, note.trim()))
        live.touch(Live.PLAN, Live.SHOPPING)
    }

    suspend fun removeFromPlan(entryId: Long) {
        api.delete("api/plan/$entryId")
        live.touch(Live.PLAN, Live.SHOPPING)
    }

    suspend fun removeRecipeFromPlan(recipeId: String) {
        api.delete("api/plan/recipe/${Uri.encode(recipeId)}")
        live.touch(Live.PLAN, Live.SHOPPING)
    }

    suspend fun clearPlan() {
        api.delete("api/plan")
        live.touch(Live.PLAN, Live.SHOPPING)
    }

    suspend fun movePlanEntry(entryId: Long, delta: Int) {
        api.send("POST", "api/plan/$entryId/move", MoveInput(delta))
        live.touch(Live.PLAN)
    }

    // ---- Einkaufsliste (gemeinsam, mit abgehakten Zutaten) ----

    fun observeShopping(): Flow<ShoppingState> =
        live.watch(Live.SHOPPING, Live.PLAN, Live.RECIPES) { api.get<ShoppingState>("api/shopping") }

    suspend fun setShoppingServings(recipeId: String, servings: Int) {
        api.put<ServingsInput, ShoppingState>("api/shopping/servings/${Uri.encode(recipeId)}", ServingsInput(servings))
        live.touch(Live.SHOPPING)
    }

    suspend fun setChecked(key: String, checked: Boolean) {
        api.put<CheckInput, ShoppingState>("api/shopping/checked", CheckInput(key, checked))
        live.touch(Live.SHOPPING)
    }

    suspend fun clearChecked() {
        api.delete("api/shopping/checked")
        live.touch(Live.SHOPPING)
    }

    // ---- Kategorie-Vorschläge ----

    /** Kategorie-Vorschlag für einen neuen Entwurf (vom Server oder aus Quelle + Stichworten im Titel). */
    suspend fun guessCategoryIds(draft: RecipeDraft): Set<Long> {
        draft.categoryIds?.let { return it }
        val existing = getCategories()
        val names = de.hko.kochbuch.domain.CategoryGuesser.guess(
            draft.title, draft.categoryNames, existing.map { it.name },
        )
        return existing.filter { c -> names.any { it.equals(c.name, ignoreCase = true) } }.map { it.id }.toSet()
    }

    /** Kategorien eines Entwurfs; Namen (z. B. aus Import/KI) werden bestehenden Kategorien zugeordnet. */
    suspend fun matchCategoryIds(draft: RecipeDraft): Set<Long> {
        draft.categoryIds?.let { return it }
        val all = getCategories()
        return draft.categoryNames.mapNotNull { n ->
            all.firstOrNull { it.name.equals(n.trim(), ignoreCase = true) }?.id
        }.toSet()
    }
}

/** Sicherung als ZIP: wird auf dem Server erstellt bzw. eingelesen. */
class Backup(private val context: Context, private val api: Api) {

    suspend fun export(uri: Uri) {
        val request = Request.Builder().url(api.url("api/backup")).build()
        api.execute(request) { response ->
            val body = response.body ?: throw ApiException(0, "Leere Antwort")
            context.contentResolver.openOutputStream(uri, "wt").use { out ->
                requireNotNull(out) { "Datei kann nicht geschrieben werden" }
                body.byteStream().copyTo(out)
            }
        }
    }

    suspend fun import(uri: Uri): BackupImportResult {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri).use { requireNotNull(it) { "Datei kann nicht gelesen werden" }.readBytes() }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "kochbuch.zip", bytes.toRequestBody(null))
            .build()
        return api.upload("api/backup", body)
    }
}
