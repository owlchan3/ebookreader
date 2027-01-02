package com.ebookreader

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.webkit.WebView
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ebookreader.di.Injector
import kotlinx.coroutines.flow.MutableStateFlow
import com.ebookreader.ui.common.EditorialBottomBar
import com.ebookreader.ui.navigation.AppNavGraph
import com.ebookreader.ui.navigation.Screen
import com.ebookreader.ui.navigation.bottomNavItems
import com.ebookreader.ui.navigation.recommendNavItem
import com.ebookreader.ui.reader.BookOpenTransitionOverlay
import com.ebookreader.ui.reader.LocalBookOpenTransitionController
import com.ebookreader.ui.reader.rememberBookOpenTransitionController
import com.ebookreader.ui.theme.EBookReaderTheme
import com.ebookreader.ui.theme.EBookTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeDecomposeIntent(intent)
        consumeImportIntent(intent)
        enableEdgeToEdge()
        setContent {
            EBookReaderTheme {
                MainScreen()
            }
        }
        scheduleWebViewIdleWarmup()
    }

    /**
     * 主页首帧绘制完成后，在主线程完全空闲时机预热一次 Chromium WebView 底层进程与库加载，
     * 把首次点击打开书籍时的 300–800ms 冷启耗时前置消化在书架浏览间隙中。
     */
    private fun scheduleWebViewIdleWarmup() {
        if (!webViewWarmedUp.compareAndSet(false, true)) return
        window.decorView.post {
            Looper.myQueue().addIdleHandler {
                runCatching {
                    WebView(applicationContext).destroy()
                }
                false
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeDecomposeIntent(intent)
        consumeImportIntent(intent)
    }

    private fun consumeDecomposeIntent(intent: Intent?) {
        val bookId = intent?.getLongExtra("decompose_book_id", -1L) ?: -1L
        if (bookId > 0) {
            val bookType = intent?.getStringExtra("decompose_book_type") ?: "general"
            pendingDecompose.value = bookId to bookType
            intent?.removeExtra("decompose_book_id")
            intent?.removeExtra("decompose_book_type")
        }
    }

    private fun consumeImportIntent(intent: Intent?) {
        val data = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
        if (data != null) importRequests.value = data
    }

    companion object {
        private val webViewWarmedUp = AtomicBoolean(false)

        val pendingDecompose = MutableStateFlow<Pair<Long, String>?>(null)

        /** 「打开方式」传入的待导入文件 Uri（BookshelfScreen 消费后置 null）。 */
        val importRequests = MutableStateFlow<Uri?>(null)
    }
}

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // 从拆书通知栏进入：直接导航到拆书页
    LaunchedEffect(Unit) {
        MainActivity.pendingDecompose.collect { request ->
            if (request != null) {
                val (bookId, bookType) = request
                navController.navigate(Screen.Decompose.createRoute(bookId, bookType)) {
                    launchSingleTop = true
                }
                MainActivity.pendingDecompose.compareAndSet(request, null)
            }
        }
    }

    val context = LocalContext.current
    var recommendEnabled by remember {
        mutableStateOf(Injector.apiKeyManager().isRecommendEnabled())
    }
    DisposableEffect(Unit) {
        val prefs = context.getSharedPreferences("ai_plugin_prefs", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "recommend_enabled") {
                recommendEnabled = prefs.getBoolean(key, false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val navItems = buildList {
        if (recommendEnabled) add(recommendNavItem)
        addAll(bottomNavItems)
    }

    val showBottomBar = navItems.any { it.route == currentRoute }
    val bookTransitionController = rememberBookOpenTransitionController()

    CompositionLocalProvider(LocalBookOpenTransitionController provides bookTransitionController) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    bookTransitionController.rootOriginInWindow = coords.positionInWindow()
                    bookTransitionController.rootSizePx = coords.size.toSize()
                },
        ) {
            Scaffold(
                containerColor = EBookTheme.colors.background,
                bottomBar = {
                    AnimatedVisibility(
                        visible = showBottomBar,
                        enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
                        exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(140)),
                    ) {
                        EditorialBottomBar(
                            items = navItems,
                            currentRoute = currentRoute,
                            onSelect = { item ->
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }
                },
            ) { padding ->
                AppNavGraph(
                    navController = navController,
                    modifier = Modifier
                        .padding(padding)
                        .consumeWindowInsets(padding),
                )
            }

            BookOpenTransitionOverlay(
                controller = bookTransitionController,
                modifier = Modifier.zIndex(99f),
            )
        }
    }
}
