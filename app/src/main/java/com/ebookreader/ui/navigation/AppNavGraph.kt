package com.ebookreader.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.ebookreader.di.Injector
import com.ebookreader.ui.bookshelf.BookshelfScreen
import com.ebookreader.ui.chat.ChatScreen
import com.ebookreader.ui.detail.BookDetailScreen
import com.ebookreader.ui.reader.ReaderScreen
import com.ebookreader.ui.tags.TagManagementScreen
import com.ebookreader.ui.stats.StatsScreen
import com.ebookreader.ui.settings.PromptPresetScreen
import com.ebookreader.ui.settings.SettingsAiScreen
import com.ebookreader.ui.settings.SettingsRecommendScreen
import com.ebookreader.ui.settings.SettingsScreen
import com.ebookreader.ui.settings.SettingsStorageScreen
import com.ebookreader.ui.settings.SettingsTtsScreen
import com.ebookreader.ui.settings.SettingsViewModel
import com.ebookreader.ui.licenses.LicensesScreen
import com.ebookreader.ui.help.HelpScreen
import com.ebookreader.ui.recommend.RecommendScreen
import com.ebookreader.ui.decompose.DecomposeScreen

@Composable
fun AppNavGraph(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(
        navController = navController,
        startDestination = Screen.Bookshelf.route,
        modifier = modifier,
        enterTransition = {
            slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 5 } +
                fadeIn(tween(220))
        },
        exitTransition = {
            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 10 } +
                fadeOut(tween(180))
        },
        popEnterTransition = {
            slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 10 } +
                fadeIn(tween(220))
        },
        popExitTransition = {
            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 5 } +
                fadeOut(tween(180))
        },
    ) {
        val rootTabOrder = listOf(
            Screen.Recommend.route,
            Screen.Bookshelf.route,
            Screen.Tags.route,
            Screen.Settings.route,
        )
        val rootTabRoutes = rootTabOrder.toSet()
        fun isReaderRoute(route: String?): Boolean = route?.startsWith("reader/") == true

        fun AnimatedContentTransitionScope<NavBackStackEntry>.rootTabEnter(): EnterTransition {
            val fromRoute = initialState.destination.route
            val toRoute = targetState.destination.route
            // 从阅读页返回书架时温和淡现，配合顶层封面聚焦缩回（无白闪、无横滑）
            if (isReaderRoute(fromRoute)) {
                return fadeIn(tween(240, easing = FastOutSlowInEasing))
            }
            if (fromRoute in rootTabRoutes && toRoute in rootTabRoutes) {
                val forward = rootTabOrder.indexOf(toRoute) >= rootTabOrder.indexOf(fromRoute)
                // 主页 Tab 切换：更长更柔的方向滑移 + 延迟淡入 + 微缩放，让切换方向清晰可感
                return slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) {
                    if (forward) it / 6 else -it / 6
                } + fadeIn(tween(340, delayMillis = 60)) +
                    scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing))
            }
            return slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 10 } +
                fadeIn(tween(220))
        }

        fun AnimatedContentTransitionScope<NavBackStackEntry>.rootTabExit(): ExitTransition {
            val fromRoute = initialState.destination.route
            val toRoute = targetState.destination.route
            // 从书架进入阅读页时温和淡出，配合顶层封面 1.6x 放大虚化（无白闪、无横滑）
            if (isReaderRoute(toRoute)) {
                return fadeOut(tween(240, easing = FastOutSlowInEasing))
            }
            if (fromRoute in rootTabRoutes && toRoute in rootTabRoutes) {
                val forward = rootTabOrder.indexOf(toRoute) >= rootTabOrder.indexOf(fromRoute)
                return slideOutHorizontally(tween(360, easing = FastOutSlowInEasing)) {
                    if (forward) -it / 8 else it / 8
                } + fadeOut(tween(260))
            }
            return slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 10 } +
                fadeOut(tween(180))
        }

        composable(
            route = Screen.Recommend.route,
            enterTransition = { rootTabEnter() },
            exitTransition = { rootTabExit() },
            popEnterTransition = { rootTabEnter() },
            popExitTransition = { rootTabExit() },
        ) {
            RecommendScreen(
                onBookClick = { bookId ->
                    navController.navigate(Screen.BookDetail.createRoute(bookId))
                },
            )
        }
        composable(
            route = Screen.Bookshelf.route,
            enterTransition = { rootTabEnter() },
            exitTransition = { rootTabExit() },
            popEnterTransition = { rootTabEnter() },
            popExitTransition = { rootTabExit() },
        ) {
            BookshelfScreen(
                onBookClick = { bookId ->
                    navController.navigate(Screen.BookDetail.createRoute(bookId))
                },
                onBookRead = { bookId ->
                    navController.navigate(Screen.Reader.createRoute(bookId))
                },
            )
        }
        composable(
            route = Screen.BookDetail.route,
            arguments = listOf(navArgument("bookId") { type = NavType.LongType }),
            enterTransition = {
                fadeIn(tween(240)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
                    slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 18 }
            },
            exitTransition = {
                if (isReaderRoute(targetState.destination.route)) {
                    fadeOut(tween(240, easing = FastOutSlowInEasing))
                } else {
                    slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 10 } +
                        fadeOut(tween(180))
                }
            },
            popEnterTransition = {
                if (isReaderRoute(initialState.destination.route)) {
                    fadeIn(tween(260, easing = FastOutSlowInEasing))
                } else {
                    slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 10 } +
                        fadeIn(tween(220))
                }
            },
            popExitTransition = {
                fadeOut(tween(200)) +
                    scaleOut(targetScale = 0.95f, animationSpec = tween(220)) +
                    slideOutVertically(tween(220)) { it / 20 }
            },
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
            BookDetailScreen(
                bookId = bookId,
                onReadClick = { navController.navigate(Screen.Reader.createRoute(bookId)) },
                onBack = { navController.popBackStack() },
                onBookClick = { otherBookId ->
                    navController.navigate(Screen.BookDetail.createRoute(otherBookId))
                },
                onDecomposeClick = { bookType ->
                    navController.navigate(Screen.Decompose.createRoute(bookId, bookType))
                },
            )
        }
        composable(
            route = Screen.Reader.route,
            arguments = listOf(
                navArgument("bookId") { type = NavType.LongType },
                navArgument("targetChapter") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
            // 阅读页进出采用温和原地交叉淡化，与顶层封面 1.6x 柔焦动效同步；开书动效期间延后挂 WebView 零卡顿
            enterTransition = { fadeIn(tween(260, easing = FastOutSlowInEasing)) },
            exitTransition = { fadeOut(tween(140)) },
            popEnterTransition = { fadeIn(tween(140)) },
            popExitTransition = { fadeOut(tween(240, easing = FastOutSlowInEasing)) },
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
            val targetChapter = backStackEntry.arguments?.getString("targetChapter").orEmpty()
            ReaderScreen(
                bookId = bookId,
                targetChapter = targetChapter,
                onBack = { navController.popBackStack() },
                onChatClick = {
                    navController.navigate(Screen.Chat.createRoute(bookId))
                },
            )
        }
        composable(
            route = Screen.Chat.route,
            arguments = listOf(navArgument("bookId") { type = NavType.LongType }),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
            // Guard: reject navigation if AI plugin is disabled
            if (!Injector.apiKeyManager().isEnabled()) {
                navController.popBackStack()
                return@composable
            }
            ChatScreen(
                bookId = bookId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Screen.Decompose.route,
            arguments = listOf(
                navArgument("bookId") { type = NavType.LongType },
                navArgument("bookType") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
            val bookType = backStackEntry.arguments?.getString("bookType") ?: "general"
            if (!Injector.apiKeyManager().isEnabled()) {
                navController.popBackStack()
                return@composable
            }
            DecomposeScreen(
                bookId = bookId,
                bookType = bookType,
                onBack = { navController.popBackStack() },
                onJumpToChapter = { chapterTitle ->
                    navController.navigate(Screen.Reader.createRoute(bookId, chapterTitle))
                },
            )
        }
        composable(
            route = Screen.Tags.route,
            enterTransition = { rootTabEnter() },
            exitTransition = { rootTabExit() },
            popEnterTransition = { rootTabEnter() },
            popExitTransition = { rootTabExit() },
        ) {
            TagManagementScreen()
        }
        composable(
            route = Screen.Settings.route,
            enterTransition = { rootTabEnter() },
            exitTransition = { rootTabExit() },
            popEnterTransition = { rootTabEnter() },
            popExitTransition = { rootTabExit() },
        ) {
            SettingsScreen(
                onNavigateToAi = { navController.navigate(Screen.SettingsAi.route) },
                onNavigateToTts = { navController.navigate(Screen.SettingsTts.route) },
                onNavigateToRecommend = { navController.navigate(Screen.SettingsRecommend.route) },
                onNavigateToStorage = { navController.navigate(Screen.SettingsStorage.route) },
                onNavigateToStats = { navController.navigate(Screen.Stats.route) },
                onNavigateToLicenses = { navController.navigate(Screen.Licenses.route) },
                onNavigateToHelp = { navController.navigate(Screen.Help.route) },
            )
        }
        composable(Screen.SettingsAi.route) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Settings.route) }.getOrNull()
            }
            val settingsVm: SettingsViewModel = if (parentEntry != null) viewModel(parentEntry) else viewModel()
            SettingsAiScreen(
                viewModel = settingsVm,
                onBack = { navController.popBackStack() },
                onNavigateToPromptPresets = { navController.navigate(Screen.SettingsPrompts.route) },
            )
        }
        composable(Screen.SettingsPrompts.route) {
            PromptPresetScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.SettingsTts.route) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Settings.route) }.getOrNull()
            }
            val settingsVm: SettingsViewModel = if (parentEntry != null) viewModel(parentEntry) else viewModel()
            SettingsTtsScreen(viewModel = settingsVm, onBack = { navController.popBackStack() })
        }
        composable(Screen.SettingsRecommend.route) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Settings.route) }.getOrNull()
            }
            val settingsVm: SettingsViewModel = if (parentEntry != null) viewModel(parentEntry) else viewModel()
            SettingsRecommendScreen(viewModel = settingsVm, onBack = { navController.popBackStack() })
        }
        composable(Screen.SettingsStorage.route) { backStackEntry ->
            val parentEntry = remember(backStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Settings.route) }.getOrNull()
            }
            val settingsVm: SettingsViewModel = if (parentEntry != null) viewModel(parentEntry) else viewModel()
            SettingsStorageScreen(viewModel = settingsVm, onBack = { navController.popBackStack() })
        }
        composable(Screen.Stats.route) {
            StatsScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Licenses.route) {
            LicensesScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Help.route) {
            HelpScreen(onBack = { navController.popBackStack() })
        }
    }
}
