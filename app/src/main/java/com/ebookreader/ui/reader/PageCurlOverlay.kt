package com.ebookreader.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.readium.navigator.web.reflowable.ReflowableWebRenditionController
import org.readium.r2.shared.ExperimentalReadiumApi
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 书内可选「拟真翻页」手势与渲染覆层（仅在用户于「阅读排版 → 翻页方式」选择「拟真翻页」时挂载）：
 * - **点按右缘 / 左缘**：截帧当前页 → 底层无动画瞬跳至目标页 → 播放 360ms 对角拟真折角翻页动画；
 * - **手指左右拖拽**：实时 120fps 跟手掀角翻页（上三分之一抓右上角，其余抓右下角），松手按进度/速度平滑完成或弹回；
 * - **长按选词零冲突**：`down` 事件不消费，原地长按直接透传至底层 `RelaxedWebView` 触发自定义选词手柄；
 * - **中心轻点**：照常切出/隐藏阅读顶底工具栏。
 */
@OptIn(ExperimentalReadiumApi::class)
@Composable
internal fun PageCurlOverlay(
    controller: ReflowableWebRenditionController?,
    themeKey: String,
    enabled: Boolean,
    onCenterTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val latestController by rememberUpdatedState(controller)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnCenterTap by rememberUpdatedState(onCenterTap)

    var boundsInWindow by remember { mutableStateOf<Rect?>(null) }
    var frontBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var underBitmap by remember { mutableStateOf<Bitmap?>(null) }
    // 1 页轻量缓存：刚正向翻走的那一页保留 1 份快照，紧接着回翻上一页时 0ms 零闪烁直接带真实文字翻回
    var lastTurnedForwardBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeSolution by remember { mutableStateOf<PageCurlSolution?>(null) }
    var isAnimating by remember { mutableStateOf(false) }

    fun clearCurlVisuals(cacheFrontForBackTurn: Boolean = false) {
        activeSolution = null
        val oldFront = frontBitmap
        val oldUnder = underBitmap
        frontBitmap = null
        underBitmap = null
        if (cacheFrontForBackTurn && oldFront != null && !oldFront.isRecycled) {
            val prevCached = lastTurnedForwardBitmap
            lastTurnedForwardBitmap = oldFront
            if (prevCached != null && prevCached !== oldFront && !prevCached.isRecycled) {
                prevCached.recycle()
            }
        } else if (oldFront != null && oldFront !== lastTurnedForwardBitmap && !oldFront.isRecycled) {
            oldFront.recycle()
        }
        if (oldUnder != null && oldUnder !== lastTurnedForwardBitmap && !oldUnder.isRecycled) {
            oldUnder.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            clearCurlVisuals(cacheFrontForBackTurn = false)
            lastTurnedForwardBitmap?.let { if (!it.isRecycled) it.recycle() }
            lastTurnedForwardBitmap = null
        }
    }

    /** 播放程序化点按翻页（下一页：0 -> 1 翻走当前页；上一页：1 -> 0 翻回上一页）。 */
    fun launchTapCurl(forward: Boolean, anchorTop: Boolean) {
        val ctrl = latestController ?: return
        val rect = boundsInWindow ?: return
        if (isAnimating) return
        if (forward && !ctrl.canMoveForward) return
        if (!forward && !ctrl.canMoveBackward) return

        val w = rect.width().toFloat()
        val h = rect.height().toFloat()
        if (w <= 1f || h <= 1f) return

        isAnimating = true
        scope.launch {
            var completedForward = false
            try {
                if (forward) {
                    val snap = captureRegionBitmap(context, view, rect) ?: return@launch
                    frontBitmap = snap
                    underBitmap = null
                    activeSolution = PageCurlSolution(isFlat = true)
                    // 底层无动画瞬跳到下一页（覆层此时 100% 不透明盖住当前页，零闪烁）
                    val moved = ctrl.jumpForward()
                    if (!moved) return@launch
                    // 等 1 帧让 WebView 完成底层下一页绘制后再掀起页角
                    withFrameNanos { }
                    val anim = Animatable(0f)
                    anim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = 360,
                            easing = CubicBezierEasing(0.22f, 0.16f, 0.20f, 1.0f),
                        ),
                    ) {
                        val pt = BezierPageCurlGeometry.touchPointForProgress(value, w, h, anchorTop)
                        activeSolution = BezierPageCurlGeometry.solve(w, h, pt.x, pt.y, anchorTop)
                    }
                    completedForward = true
                } else {
                    val leaving = captureRegionBitmap(context, view, rect) ?: return@launch
                    underBitmap = leaving
                    val cachedPrev = lastTurnedForwardBitmap?.takeIf { !it.isRecycled }
                    lastTurnedForwardBitmap = null
                    val moved = ctrl.jumpBackward()
                    if (!moved) return@launch

                    val prevSnap = if (cachedPrev != null) {
                        // 命中刚翻走的上一页缓存：0ms 零闪烁直接带真实正文翻回
                        cachedPrev
                    } else {
                        withFrameNanos { }
                        withFrameNanos { }
                        val savedUnder = underBitmap
                        underBitmap = null
                        activeSolution = null
                        withFrameNanos { }
                        val captured = captureRegionBitmap(context, view, rect)
                        underBitmap = savedUnder
                        captured
                    }
                    if (prevSnap == null) return@launch
                    frontBitmap = prevSnap
                    val anim = Animatable(1f)
                    anim.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = 340,
                            easing = CubicBezierEasing(0.24f, 0.12f, 0.22f, 1.0f),
                        ),
                    ) {
                        val pt = BezierPageCurlGeometry.touchPointForProgress(value, w, h, anchorTop)
                        activeSolution = BezierPageCurlGeometry.solve(w, h, pt.x, pt.y, anchorTop)
                    }
                }
            } finally {
                clearCurlVisuals(cacheFrontForBackTurn = completedForward)
                isAnimating = false
            }
        }
    }

    val edgeZonePx = with(density) { 120.dp.toPx() }
    val touchSlopPx = with(density) { 14.dp.toPx() }
    val palette = pageCurlPaletteFor(themeKey)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val r = coords.boundsInWindow()
                val width = r.width.roundToInt()
                val height = r.height.roundToInt()
                if (width > 0 && height > 0) {
                    boundsInWindow = Rect(
                        r.left.roundToInt(),
                        r.top.roundToInt(),
                        r.right.roundToInt(),
                        r.bottom.roundToInt(),
                    )
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                        val downChange = downEvent.changes.firstOrNull { it.pressed } ?: continue
                        if (!latestEnabled || isAnimating) continue

                        val downId = downChange.id
                        val downPos = downChange.position
                        val downTime = System.currentTimeMillis()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        if (w <= 1f || h <= 1f) continue

                        var dragging = false
                        var pointerActive = true
                        var dragForward = true
                        val anchorTop = downPos.y < h * 0.33f
                        var dragStartedSuccessfully = false
                        var lastPos = downPos
                        var prevPos = downPos
                        var lastMoveTime = downTime

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == downId } ?: break
                            if (!change.pressed) {
                                pointerActive = false
                                val elapsed = System.currentTimeMillis() - downTime
                                val totalDist = hypot(change.position.x - downPos.x, change.position.y - downPos.y)
                                if (dragging && dragStartedSuccessfully) {
                                    change.consume()
                                    val dxVel = (change.position.x - prevPos.x) /
                                        (System.currentTimeMillis() - lastMoveTime).coerceAtLeast(16L).toFloat()
                                    val finalTouch = lastPos
                                    val shouldComplete = if (dragForward) {
                                        finalTouch.x < w * 0.72f || dxVel < -0.35f
                                    } else {
                                        finalTouch.x > w * 0.28f || dxVel > 0.35f
                                    }
                                    val startX = finalTouch.x
                                    val startY = finalTouch.y
                                    val targetCornerY = if (anchorTop) 0f else h
                                    isAnimating = true
                                    scope.launch {
                                        try {
                                            val endX = if (dragForward) {
                                                if (shouldComplete) -w * 1.02f else w
                                            } else {
                                                if (shouldComplete) w else -w * 1.02f
                                            }
                                            val endY = if ((shouldComplete && dragForward) || (!shouldComplete && !dragForward)) {
                                                if (anchorTop) h * 0.24f else h * 0.76f
                                            } else {
                                                targetCornerY
                                            }
                                            val anim = Animatable(0f)
                                            anim.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(
                                                    durationMillis = if (shouldComplete) 240 else 200,
                                                    easing = CubicBezierEasing(0.22f, 0.16f, 0.20f, 1.0f),
                                                ),
                                            ) {
                                                val cx = startX + (endX - startX) * value
                                                val cy = startY + (endY - startY) * value
                                                activeSolution = BezierPageCurlGeometry.solve(w, h, cx, cy, anchorTop)
                                            }
                                            if (!shouldComplete) {
                                                if (dragForward) latestController?.jumpBackward()
                                                else latestController?.jumpForward()
                                            }
                                        } finally {
                                            clearCurlVisuals(cacheFrontForBackTurn = dragForward && shouldComplete)
                                            isAnimating = false
                                        }
                                    }
                                } else if (!dragging && elapsed < 320L && totalDist < touchSlopPx) {
                                    change.consume()
                                    when {
                                        downPos.x > w - edgeZonePx -> launchTapCurl(forward = true, anchorTop = downPos.y < h * 0.33f)
                                        downPos.x < edgeZonePx -> launchTapCurl(forward = false, anchorTop = downPos.y < h * 0.33f)
                                        else -> latestOnCenterTap()
                                    }
                                }
                                break
                            }

                            val dx = change.position.x - downPos.x
                            val dy = change.position.y - downPos.y
                            if (!dragging) {
                                if (System.currentTimeMillis() - downTime > 360L && hypot(dx, dy) < touchSlopPx) {
                                    break
                                }
                                if (abs(dx) > touchSlopPx && abs(dx) > abs(dy) * 1.25f) {
                                    val ctrl = latestController
                                    val rect = boundsInWindow
                                    dragForward = dx < 0f
                                    val canMove = if (dragForward) ctrl?.canMoveForward == true else ctrl?.canMoveBackward == true
                                    if (ctrl != null && rect != null && canMove) {
                                        dragging = true
                                        change.consume()
                                        isAnimating = true
                                        scope.launch {
                                            var prepared = false
                                            if (dragForward) {
                                                val snap = captureRegionBitmap(context, view, rect)
                                                if (snap != null) {
                                                    frontBitmap = snap
                                                    underBitmap = null
                                                    if (ctrl.jumpForward()) {
                                                        prepared = true
                                                    } else {
                                                        clearCurlVisuals()
                                                    }
                                                }
                                            } else {
                                                val leaving = captureRegionBitmap(context, view, rect)
                                                val cachedPrev = lastTurnedForwardBitmap?.takeIf { !it.isRecycled }
                                                lastTurnedForwardBitmap = null
                                                if (leaving != null && ctrl.jumpBackward()) {
                                                    val prevSnap = cachedPrev ?: run {
                                                        withFrameNanos { }
                                                        withFrameNanos { }
                                                        captureRegionBitmap(context, view, rect)
                                                    }
                                                    if (prevSnap != null) {
                                                        underBitmap = leaving
                                                        frontBitmap = prevSnap
                                                        prepared = true
                                                    } else {
                                                        leaving.recycle()
                                                        ctrl.jumpForward()
                                                    }
                                                } else {
                                                    leaving?.recycle()
                                                }
                                            }

                                            if (prepared && pointerActive) {
                                                dragStartedSuccessfully = true
                                                activeSolution = BezierPageCurlGeometry.solve(
                                                    w, h, lastPos.x, lastPos.y, anchorTop,
                                                )
                                                isAnimating = false
                                            } else if (prepared) {
                                                // 极快甩手在截帧期间就已松手：直接丝滑播完本次翻页并清理，绝不卡死覆层
                                                try {
                                                    val anim = Animatable(if (dragForward) 0.18f else 0.82f)
                                                    anim.animateTo(
                                                        targetValue = if (dragForward) 1f else 0f,
                                                        animationSpec = tween(
                                                            durationMillis = 260,
                                                            easing = CubicBezierEasing(0.22f, 0.16f, 0.20f, 1.0f),
                                                        ),
                                                    ) {
                                                        val pt = BezierPageCurlGeometry.touchPointForProgress(value, w, h, anchorTop)
                                                        activeSolution = BezierPageCurlGeometry.solve(w, h, pt.x, pt.y, anchorTop)
                                                    }
                                                } finally {
                                                    clearCurlVisuals(cacheFrontForBackTurn = dragForward)
                                                    isAnimating = false
                                                }
                                            } else {
                                                isAnimating = false
                                            }
                                        }
                                    } else {
                                        break
                                    }
                                }
                            } else {
                                change.consume()
                                prevPos = lastPos
                                lastPos = change.position
                                lastMoveTime = System.currentTimeMillis()
                                if (dragStartedSuccessfully) {
                                    activeSolution = BezierPageCurlGeometry.solve(
                                        w, h, lastPos.x, lastPos.y, anchorTop,
                                    )
                                }
                            }
                        }
                    }
                }
            },
    ) {
        val sol = activeSolution
        if (sol != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawBezierPageCurl(
                    solution = sol,
                    palette = palette,
                    frontBitmap = frontBitmap,
                    underBitmap = underBitmap,
                )
            }
        }
    }
}

/** 毫秒级截取阅读区域像素（优先走 API 26+ GPU PixelCopy，失败时回退软件 View.draw）。 */
private suspend fun captureRegionBitmap(
    context: Context,
    view: View,
    rectInWindow: Rect,
): Bitmap? {
    val w = rectInWindow.width()
    val h = rectInWindow.height()
    if (w <= 0 || h <= 0) return null
    val bitmap = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull()
        ?: return null
    val window = context.findActivity()?.window
    if (window != null) {
        val ok = suspendCancellableCoroutine { cont ->
            try {
                PixelCopy.request(
                    window,
                    rectInWindow,
                    bitmap,
                    { result ->
                        if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                    },
                    Handler(Looper.getMainLooper()),
                )
            } catch (_: Exception) {
                if (cont.isActive) cont.resume(false)
            }
        }
        if (ok) return bitmap
    }
    // 回退：直接绘制当前视图（兼容无 Window 场景）
    return runCatching {
        val c = android.graphics.Canvas(bitmap)
        c.translate(-rectInWindow.left.toFloat(), -rectInWindow.top.toFloat())
        view.rootView.draw(c)
        bitmap
    }.getOrElse {
        bitmap.recycle()
        null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
