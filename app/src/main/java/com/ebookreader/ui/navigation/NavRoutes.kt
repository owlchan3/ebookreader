package com.ebookreader.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import com.ebookreader.ui.common.ArcaneIcons

sealed class Screen(val route: String) {
    data object Recommend : Screen("recommend")
    data object Bookshelf : Screen("bookshelf")
    data object BookDetail : Screen("book_detail/{bookId}") {
        fun createRoute(bookId: Long) = "book_detail/$bookId"
    }
    data object Reader : Screen("reader/{bookId}?targetChapter={targetChapter}") {
        fun createRoute(bookId: Long, targetChapter: String = ""): String =
            if (targetChapter.isBlank()) "reader/$bookId"
            else "reader/$bookId?targetChapter=${android.net.Uri.encode(targetChapter)}"
    }
    data object Tags : Screen("tags")
    data object Settings : Screen("settings")
    data object SettingsAi : Screen("settings/ai")
    data object SettingsPrompts : Screen("settings/prompts")
    data object SettingsTts : Screen("settings/tts")
    data object SettingsRecommend : Screen("settings/recommend")
    data object SettingsStorage : Screen("settings/storage")
    data object Chat : Screen("chat/{bookId}") {
        fun createRoute(bookId: Long) = "chat/$bookId"
    }
    data object Decompose : Screen("decompose/{bookId}/{bookType}") {
        fun createRoute(bookId: Long, bookType: String) = "decompose/$bookId/$bookType"
    }
    data object Stats : Screen("stats")
    data object Licenses : Screen("licenses")
    data object Help : Screen("help")
}

data class BottomNavItem(
    val label: String,
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

val bottomNavItems = listOf(
    BottomNavItem("书库", Screen.Bookshelf.route, ArcaneIcons.LibraryArchive, ArcaneIcons.LibraryArchive),
    BottomNavItem("书架", Screen.Tags.route, ArcaneIcons.BookmarkCatalogue, ArcaneIcons.BookmarkCatalogue),
    BottomNavItem("设置", Screen.Settings.route, ArcaneIcons.ChronometerDial, ArcaneIcons.ChronometerDial),
)

val recommendNavItem = BottomNavItem(
    "推荐",
    Screen.Recommend.route,
    ArcaneIcons.AstrolabeCompass,
    ArcaneIcons.AstrolabeCompass,
)
