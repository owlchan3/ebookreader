package com.ebookreader.ui.reader

import android.content.Context
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ebookreader.ui.common.BookCover
import com.ebookreader.ui.theme.EBookTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 详情页与转场覆层共用解码尺寸，确保 0ms 命中 Coil 内存缓存无闪白。 */
internal const val BOOK_TRANSITION_COVER_DECODE_W = 540
internal const val BOOK_TRANSITION_COVER_DECODE_H = 760

/** 触发开关书动效时采集的封面信息与原位窗口坐标。 */
data class BookCoverSnapshot(
    val bookId: Long,
    val title: String,
    val author: String,
    val format: String,
    val coverPath: String?,
    val sourceBoundsInWindow: Rect? = null,
    val themeKey: String = "default",
)

enum class BookTransitionPhase {
    IDLE,
    OPENING,
    CLOSING,
}

/**
 * 极简丝滑的「封面温和放大虚化打开 / 对称聚焦缩回关闭」转场协调器：
 * - 单段一气呵成（开书 320ms / 合书 300ms），放大倍率严格控制在温润的 `1.0x ↔ 1.60x`，绝不突脸；
 * - 开书期间 `ReaderScreen` 仅渲染轻量纸底并在后台 IO 加载书籍，延后至 320ms 动画落地后再挂载 WebView，
 *   彻底避免动画中途主线程卡顿停住，也无需用全屏白幕或 5 倍巨幅封面强行遮挡。
 */
@Stable
class BookOpenTransitionController(
    private val scope: CoroutineScope,
    private val context: Context,
) {
    var phase by mutableStateOf(BookTransitionPhase.IDLE)
        private set

    var activeSnapshot by mutableStateOf<BookCoverSnapshot?>(null)
        private set

    /** 动效进行中隐藏详情页原位静态封面的 bookId（防止双影重叠）。 */
    var hiddenSourceBookId by mutableStateOf<Long?>(null)
        private set

    /** 唯一连续进度 `0f..1f`：0f = 原位清晰 1.0x 封面；1f = 1.60x 柔和虚化并完全消散。 */
    val progress = Animatable(0f)

    /** 根容器在窗口中的左上角偏移与尺寸（由 MainScreen 根 Box 实时上报）。 */
    var rootOriginInWindow by mutableStateOf(Offset.Zero)
    var rootSizePx by mutableStateOf(Size.Zero)

    val isTransitioning: Boolean
        get() = phase != BookTransitionPhase.IDLE

    private val liveSourceBounds = mutableMapOf<Long, Rect>()
    private var lastOpenedSnapshot: BookCoverSnapshot? = null
    private var activeJob: Job? = null

    fun registerCoverBounds(bookId: Long, boundsInWindow: Rect) {
        if (boundsInWindow.width > 1f && boundsInWindow.height > 1f) {
            liveSourceBounds[bookId] = boundsInWindow
        }
    }

    fun markReaderReady(@Suppress("UNUSED_PARAMETER") bookId: Long) {
        // 轻量交叉淡化 + 延后挂载 WebView 方案下无需阻塞动画
    }

    fun updateLiveThemeKey(themeKey: String) {
        activeSnapshot = activeSnapshot?.copy(themeKey = themeKey)
        lastOpenedSnapshot = lastOpenedSnapshot?.copy(themeKey = themeKey)
    }

    fun updateLiveBookMeta(
        bookId: Long,
        title: String,
        author: String,
        format: String,
        coverPath: String?,
        themeKey: String,
    ) {
        val current = lastOpenedSnapshot
        if (current == null || current.bookId == bookId) {
            lastOpenedSnapshot = BookCoverSnapshot(
                bookId = bookId,
                title = title,
                author = author,
                format = format,
                coverPath = coverPath,
                sourceBoundsInWindow = liveSourceBounds[bookId] ?: current?.sourceBoundsInWindow,
                themeKey = themeKey,
            )
        }
        val act = activeSnapshot
        if (act != null && act.bookId == bookId) {
            activeSnapshot = act.copy(
                title = title.ifBlank { act.title },
                author = author.ifBlank { act.author },
                format = format.ifBlank { act.format },
                coverPath = coverPath ?: act.coverPath,
                themeKey = themeKey,
            )
        }
    }

    private fun readSavedThemeKey(): String =
        context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
            .getString("reader_theme", "default") ?: "default"

    /**
     * 开书（单段 320ms）：
     * 立即切入轻量阅读纸底做柔和交叉淡化，同时封面从原位温和放大至 1.60x、渐进虚化并消散；
     * 动画结束瞬间 `phase` 恢复 `IDLE`，`ReaderScreen` 随即挂载已准备好的正文 WebView。
     */
    fun startOpen(
        snapshot: BookCoverSnapshot,
        onNavigateToReader: () -> Unit,
    ) {
        if (phase != BookTransitionPhase.IDLE) return
        val savedTheme = readSavedThemeKey()
        val liveBounds = snapshot.sourceBoundsInWindow ?: liveSourceBounds[snapshot.bookId]
        val resolved = snapshot.copy(
            sourceBoundsInWindow = liveBounds,
            themeKey = savedTheme,
        )
        lastOpenedSnapshot = resolved
        activeSnapshot = resolved
        hiddenSourceBookId = resolved.bookId
        phase = BookTransitionPhase.OPENING

        activeJob?.cancel()
        activeJob = scope.launch {
            var navigated = false
            try {
                progress.snapTo(0f)
                navigated = true
                onNavigateToReader()
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 320,
                        easing = CubicBezierEasing(0.25f, 0.10f, 0.25f, 1.0f),
                    ),
                )
            } finally {
                if (!navigated) {
                    onNavigateToReader()
                }
                phase = BookTransitionPhase.IDLE
                hiddenSourceBookId = null
                activeSnapshot = null
            }
        }
    }

    /**
     * 合书（单段 300ms，与开书 100% 对称倒放）：
     * 底层阅读页柔和淡回详情页，同时封面从 1.60x 虚化透明态一边聚焦清晰、一边轻盈缩回详情页原封面框。
     */
    fun startClose(
        bookId: Long,
        title: String,
        author: String,
        format: String,
        coverPath: String?,
        themeKey: String,
        onPopBackStack: () -> Unit,
    ) {
        if (phase != BookTransitionPhase.IDLE) return
        val prev = lastOpenedSnapshot?.takeIf { it.bookId == bookId }
        val resolved = BookCoverSnapshot(
            bookId = bookId,
            title = title.ifBlank { prev?.title.orEmpty() },
            author = author.ifBlank { prev?.author.orEmpty() },
            format = format.ifBlank { prev?.format.orEmpty() },
            coverPath = coverPath ?: prev?.coverPath,
            sourceBoundsInWindow = liveSourceBounds[bookId] ?: prev?.sourceBoundsInWindow,
            themeKey = themeKey,
        )
        activeSnapshot = resolved
        hiddenSourceBookId = bookId
        phase = BookTransitionPhase.CLOSING

        activeJob?.cancel()
        activeJob = scope.launch {
            var popped = false
            try {
                progress.snapTo(1f)
                popped = true
                onPopBackStack()
                withFrameNanos { }
                liveSourceBounds[bookId]?.let { latestBounds ->
                    activeSnapshot = activeSnapshot?.copy(sourceBoundsInWindow = latestBounds)
                }
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = 300,
                        easing = CubicBezierEasing(0.25f, 0.10f, 0.25f, 1.0f),
                    ),
                )
            } finally {
                if (!popped) {
                    onPopBackStack()
                }
                phase = BookTransitionPhase.IDLE
                hiddenSourceBookId = null
                activeSnapshot = null
            }
        }
    }
}

val LocalBookOpenTransitionController = compositionLocalOf<BookOpenTransitionController?> { null }

@Composable
fun rememberBookOpenTransitionController(): BookOpenTransitionController {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(scope, context) {
        BookOpenTransitionController(scope = scope, context = context)
    }
}

/**
 * 顶层开关书覆层：单段连续 `1.0x ↔ 1.60x` 温和放大 + `0 ↔ 8dp` 柔焦 + `1 ↔ 0` 淡出（关闭完全对称）。
 */
@Composable
fun BookOpenTransitionOverlay(
    controller: BookOpenTransitionController,
    modifier: Modifier = Modifier,
) {
    val phase = controller.phase
    val snapshot = controller.activeSnapshot
    if (phase == BookTransitionPhase.IDLE || snapshot == null) return

    val rootW = controller.rootSizePx.width
    val rootH = controller.rootSizePx.height
    if (rootW <= 1f || rootH <= 1f) return

    val density = LocalDensity.current
    val p = controller.progress.value.coerceIn(0f, 1f)

    val origin = controller.rootOriginInWindow
    val rawBounds = snapshot.sourceBoundsInWindow
    val hasVisibleOrigin = rawBounds != null &&
        rawBounds.right > origin.x &&
        rawBounds.left < origin.x + rootW &&
        rawBounds.bottom > origin.y &&
        rawBounds.top < origin.y + rootH

    val startRect = if (hasVisibleOrigin) {
        Rect(
            left = rawBounds.left - origin.x,
            top = rawBounds.top - origin.y,
            right = rawBounds.right - origin.x,
            bottom = rawBounds.bottom - origin.y,
        )
    } else {
        val fallbackW = rootW * 0.34f
        val fallbackH = fallbackW / 0.71f
        val cx = rootW * 0.5f
        val cy = rootH * 0.44f
        Rect(cx - fallbackW * 0.5f, cy - fallbackH * 0.5f, cx + fallbackW * 0.5f, cy + fallbackH * 0.5f)
    }

    // 温和放大（1.0x ↔ 1.60x），微向视觉中心浮起 30% 距离，克制不突脸
    val curScale = 1f + 0.60f * p
    val startCx = startRect.left + startRect.width * 0.5f
    val startCy = startRect.top + startRect.height * 0.5f
    val tx = (rootW * 0.5f - startCx) * 0.30f * p
    val ty = (rootH * 0.44f - startCy) * 0.30f * p

    // 同步柔焦（0 ↔ 8dp Unbounded）与连续淡出（1 ↔ 0），单段丝滑无顿挫
    val localBlurDp = (8f * p).dp
    val originFade = if (hasVisibleOrigin) 1f else (p / 0.20f).coerceIn(0f, 1f)
    val coverAlpha = (1f - p).coerceIn(0f, 1f) * originFade

    val startWidthDp = with(density) { startRect.width.toDp() }
    val startHeightDp = with(density) { startRect.height.toDp() }
    val coverShape = RoundedCornerShape(EBookTheme.radius.bookCover)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { it.consume() }
                    }
                }
            },
    ) {
        if (coverAlpha > 0.004f) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(startRect.left.roundToInt(), startRect.top.roundToInt()) }
                    .size(width = startWidthDp, height = startHeightDp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin.Center
                        translationX = tx
                        translationY = ty
                        scaleX = curScale
                        scaleY = curScale
                        alpha = coverAlpha
                    }
                    .then(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && localBlurDp > 0.2.dp) {
                            Modifier.blur(
                                radius = localBlurDp,
                                edgeTreatment = BlurredEdgeTreatment.Unbounded,
                            )
                        } else {
                            Modifier
                        }
                    ),
            ) {
                BookCover(
                    title = snapshot.title,
                    author = snapshot.author,
                    format = snapshot.format,
                    coverModel = snapshot.coverPath,
                    elevation = (8f * (1f - p)).coerceAtLeast(0f).dp,
                    decodeWidthPx = BOOK_TRANSITION_COVER_DECODE_W,
                    decodeHeightPx = BOOK_TRANSITION_COVER_DECODE_H,
                    crossfadeMillis = 0,
                    modifier = Modifier.fillMaxSize(),
                )
                if (p > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(coverShape)
                            .background(Color(0xFF181410).copy(alpha = 0.10f * p)),
                    )
                }
            }
        }
    }
}
