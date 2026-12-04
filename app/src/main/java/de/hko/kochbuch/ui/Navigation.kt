package de.hko.kochbuch.ui

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import de.hko.kochbuch.AppContainer
import de.hko.kochbuch.Incoming

object Routes {
    const val HOME = "home"
    const val DETAIL = "recipe/{id}"
    const val EDIT = "edit/{id}"
    const val COOK = "cook/{id}/{servings}"
    const val IMPORT_URL = "import?url={url}"
    const val SCAN = "scan"
    const val CATEGORIES = "categories"
    const val SETTINGS = "settings"
    const val PLAN = "plan"
    const val SHOPPING = "shopping"
    const val BROWSER = "browser?url={url}"
    fun browser(url: String = "https://www.chefkoch.de/") = "browser?url=${Uri.encode(url)}"
    const val BATCH = "batch?pickPdf={pickPdf}"
    fun batch(pickPdf: Boolean = false) = "batch?pickPdf=$pickPdf"

    fun detail(id: String) = "recipe/$id"
    fun edit(id: String) = "edit/$id"
    fun newFromDraft() = "edit/$NEW"
    fun cook(id: String, servings: Int) = "cook/$id/$servings"
    fun importUrl(url: String = "") = "import?url=${Uri.encode(url)}"

    const val NEW = "new"
}

@Composable
fun AppNavigation(container: AppContainer) {
    val nav = rememberNavController()
    val incoming by container.incoming.collectAsState()

    // Geteilte Links/Fotos aus anderen Apps
    LaunchedEffect(incoming) {
        when (val inc = incoming) {
            is Incoming.Link -> nav.navigate(Routes.importUrl(inc.url))
            is Incoming.Images -> {
                container.pendingScanImages.value = inc.uris
                nav.navigate(Routes.SCAN)
            }
            is Incoming.Pdfs -> {
                container.pendingBatchPdfs.value = inc.uris
                nav.navigate(Routes.batch())
            }
            null -> Unit
        }
        container.incoming.value = null
    }

    NavHost(
        navController = nav,
        startDestination = Routes.HOME,
        // Bildschirmwechsel ohne Animation
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                container = container,
                onOpen = { nav.navigate(Routes.detail(it)) },
                onNew = {
                    container.pendingDraft.value = null
                    nav.navigate(Routes.newFromDraft())
                },
                onImportUrl = { nav.navigate(Routes.importUrl()) },
                onScan = {
                    container.pendingScanImages.value = emptyList()
                    nav.navigate(Routes.SCAN)
                },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onPlan = { nav.navigate(Routes.PLAN) },
                onBatch = { nav.navigate(Routes.batch()) },
                onPdf = { nav.navigate(Routes.batch(pickPdf = true)) },
            )
        }
        composable(
            Routes.BATCH,
            arguments = listOf(navArgument("pickPdf") { type = NavType.BoolType; defaultValue = false }),
        ) { entry ->
            BatchImportScreen(
                container = container,
                pickPdfOnStart = entry.arguments?.getBoolean("pickPdf") ?: false,
                onBack = { nav.popBackStack() },
                onOpenRecipe = { nav.navigate(Routes.detail(it)) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onBrowser = { nav.navigate(Routes.browser()) },
            )
        }
        composable(Routes.PLAN) {
            PlanScreen(
                container = container,
                onBack = { nav.popBackStack() },
                onOpenRecipe = { nav.navigate(Routes.detail(it)) },
                onShoppingList = { nav.navigate(Routes.SHOPPING) },
            )
        }
        composable(
            Routes.BROWSER,
            arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "https://www.chefkoch.de/" }),
        ) { entry ->
            BrowserImportScreen(
                container = container,
                startUrl = entry.arguments?.getString("url") ?: "https://www.chefkoch.de/",
                onBack = { nav.popBackStack() },
                onImportStarted = {
                    nav.navigate(Routes.batch()) { popUpTo(Routes.HOME) }
                },
            )
        }
        composable(Routes.SHOPPING) {
            ShoppingListScreen(container = container, onBack = { nav.popBackStack() })
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            RecipeDetailScreen(
                container = container,
                recipeId = id,
                onBack = { nav.popBackStack() },
                onEdit = { nav.navigate(Routes.edit(id)) },
                onCook = { servings -> nav.navigate(Routes.cook(id, servings)) },
            )
        }
        composable(
            Routes.EDIT,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            EditRecipeScreen(
                container = container,
                recipeId = id.takeIf { it != Routes.NEW },
                onDone = { savedId ->
                    if (id == Routes.NEW) {
                        // Nach dem Anlegen direkt zum Rezept, Import-Bildschirme überspringen
                        nav.navigate(Routes.detail(savedId)) {
                            popUpTo(Routes.HOME)
                        }
                    } else {
                        nav.popBackStack()
                    }
                },
                onCancel = { nav.popBackStack() },
                onManageCategories = { nav.navigate(Routes.CATEGORIES) },
            )
        }
        composable(
            Routes.COOK,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("servings") { type = NavType.IntType },
            ),
        ) { entry ->
            CookModeScreen(
                container = container,
                recipeId = entry.arguments?.getString("id").orEmpty(),
                initialServings = entry.arguments?.getInt("servings") ?: 0,
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            Routes.IMPORT_URL,
            arguments = listOf(navArgument("url") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            ImportUrlScreen(
                container = container,
                initialUrl = entry.arguments?.getString("url").orEmpty(),
                onBack = { nav.popBackStack() },
                onImported = { nav.navigate(Routes.newFromDraft()) },
            )
        }
        composable(Routes.SCAN) {
            ScanScreen(
                container = container,
                onBack = { nav.popBackStack() },
                onScanned = { nav.navigate(Routes.newFromDraft()) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.CATEGORIES) {
            CategoriesScreen(container = container, onBack = { nav.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                container = container,
                onBack = { nav.popBackStack() },
                onImportPdfs = { nav.navigate(Routes.batch(pickPdf = true)) },
                onImportBrowser = { nav.navigate(Routes.browser()) },
                onManageCategories = { nav.navigate(Routes.CATEGORIES) },
            )
        }
    }
}
