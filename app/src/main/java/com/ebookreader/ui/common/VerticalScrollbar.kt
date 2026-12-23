package com.ebookreader.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * 计算可拖动垂直滚动条的连续（无级）滚动比例 0..1。
 *
 * @param firstVisibleIndex 第一个可见条目的扁平索引
 * @param firstVisibleScrollOffset 第一个可见条目内的像素子偏移（用于无级定位）
 * @param itemExtent 单个条目/行在滚动方向上的像素尺寸
 * @param totalItems 总扁平条目数
 * @param columns 列数（普通列表为 1，网格为列数）
 * @param viewportExtent 视口在滚动方向上的像素尺寸
 */
fun computeScrollFraction(
    firstVisibleIndex: Int,
    firstVisibleScrollOffset: Int,
    itemExtent: Float,
    totalItems: Int,
    columns: Int,
    viewportExtent: Float,
): Float {
    if (totalItems <= 1 || itemExtent <= 0f) return 0f
    val totalRows = (totalItems + columns - 1) / columns
    val visibleRows = (viewportExtent / itemExtent).coerceAtLeast(0.5f)
    val scrollableRows = (totalRows - visibleRows).coerceAtLeast(0.001f)
    val firstRow = firstVisibleIndex / columns
    val subRow = (firstVisibleScrollOffset.toFloat() / itemExtent).coerceIn(0f, 1f)
    return ((firstRow + subRow) / scrollableRows).coerceIn(0f, 1f)
}

/**
 * 把滚动比例映射回目标扁平索引与像素子偏移，用于无级滚动（scrollToItem(index, offset)）。
 */
fun fractionToScrollPosition(
    fraction: Float,
    itemExtent: Float,
    totalItems: Int,
    columns: Int,
    viewportExtent: Float,
): Pair<Int, Int> {
    if (totalItems <= 1) return 0 to 0
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0f) return 0 to 0
    if (itemExtent <= 0f) {
        val idx = ((f * (totalItems - 1)).toInt()).coerceIn(0, totalItems - 1)
        return idx to 0
    }
    val totalRows = (totalItems + columns - 1) / columns
    val visibleRows = (viewportExtent / itemExtent).coerceAtLeast(0.5f)
    val scrollableRows = (totalRows - visibleRows).coerceAtLeast(0f)
    val targetRowFloat = f * scrollableRows
    val targetRow = targetRowFloat.toInt()
    val offset = ((targetRowFloat - targetRow) * itemExtent).toInt().coerceAtLeast(0)
    val index = (targetRow * columns).coerceIn(0, totalItems - 1)
    return index to offset
}

/**
 * 纯数学辅助：基于可见项首尾跨度计算支持「不等高条目」的平滑滚动比例 0..1。
 *
 * 相比只取首项高度的做法，能优雅处理同一列表中同时存在超长卡片（2000px）与短行（120px）的场景，
 * 避免滑块在滚过不同高度条目时跳变。
 */
internal fun computeVariableItemFraction(
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    totalItems: Int,
    firstIndex: Int,
    firstVisiblePortionPassed: Float,
    lastIndex: Int,
    lastVisiblePortionShown: Float,
): Float {
    if (totalItems <= 0) return 0f
    if (!canScrollBackward) return 0f
    if (!canScrollForward) return 1f
    val topPos = firstIndex.toFloat() + firstVisiblePortionPassed.coerceIn(0f, 1f)
    val bottomPos = lastIndex.toFloat() + lastVisiblePortionShown.coerceIn(0f, 1f)
    val visibleSpan = (bottomPos - topPos).coerceIn(0.25f, totalItems.toFloat())
    val scrollableSpan = (totalItems.toFloat() - visibleSpan).coerceAtLeast(0.001f)
    return (topPos / scrollableSpan).coerceIn(0f, 1f)
}

/** 计算任意（含不等高条目）`LazyListState` 的准确滚动比例 0..1。 */
fun computeLazyListScrollFraction(listState: LazyListState): Float {
    val info = listState.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty() || info.totalItemsCount <= 0) return 0f
    val first = visible.first()
    val last = visible.last()
    val firstPassed = ((info.viewportStartOffset - first.offset).toFloat() / first.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    val lastShown = ((info.viewportEndOffset - last.offset).toFloat() / last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    return computeVariableItemFraction(
        canScrollBackward = listState.canScrollBackward,
        canScrollForward = listState.canScrollForward,
        totalItems = info.totalItemsCount,
        firstIndex = first.index,
        firstVisiblePortionPassed = firstPassed,
        lastIndex = last.index,
        lastVisiblePortionShown = lastShown,
    )
}

/** 将任意（含不等高条目）`LazyListState` 无级滚动到目标比例 0..1（顶端与底端精确贴合）。 */
suspend fun scrollLazyListToFraction(listState: LazyListState, fraction: Float) {
    val info = listState.layoutInfo
    val total = info.totalItemsCount
    if (total <= 0) return
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0.001f) {
        listState.scrollToItem(0, 0)
        return
    }
    if (f >= 0.999f) {
        listState.scrollToItem(total - 1, 0)
        // 若最后一项本身高于视口，再滚到底部确保完全贴底
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat().coerceAtLeast(1000f)
        listState.scrollBy(viewport * 4f)
        return
    }
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) {
        listState.scrollToItem(((f * (total - 1)).toInt()).coerceIn(0, total - 1), 0)
        return
    }
    val first = visible.first()
    val last = visible.last()
    val firstPassed = ((info.viewportStartOffset - first.offset).toFloat() / first.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    val lastShown = ((info.viewportEndOffset - last.offset).toFloat() / last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    val topPos = first.index + firstPassed
    val bottomPos = last.index + lastShown
    val visibleSpan = (bottomPos - topPos).coerceIn(0.5f, total.toFloat())
    val scrollableSpan = (total.toFloat() - visibleSpan).coerceAtLeast(0f)

    val targetPos = f * scrollableSpan
    val targetIdx = targetPos.toInt().coerceIn(0, total - 1)
    val avgItemPx = visible.sumOf { it.size }.toFloat() / visible.size.coerceAtLeast(1)
    val targetOffset = ((targetPos - targetIdx) * avgItemPx).toInt().coerceAtLeast(0)
    listState.scrollToItem(targetIdx, targetOffset)
}

/** 计算 `LazyGridState` 的准确滚动比例 0..1。 */
fun computeLazyGridScrollFraction(gridState: LazyGridState, columns: Int): Float {
    val info = gridState.layoutInfo
    val total = info.totalItemsCount
    if (total <= 0) return 0f
    if (!gridState.canScrollBackward) return 0f
    if (!gridState.canScrollForward) return 1f
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0f
    val avgRowHeight = visible.map { it.size.height.toFloat() }.average().toFloat().coerceAtLeast(1f)
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    return computeScrollFraction(
        firstVisibleIndex = gridState.firstVisibleItemIndex,
        firstVisibleScrollOffset = gridState.firstVisibleItemScrollOffset,
        itemExtent = avgRowHeight,
        totalItems = total,
        columns = columns,
        viewportExtent = viewport,
    )
}

/** 将 `LazyGridState` 无级滚动到目标比例 0..1。 */
suspend fun scrollLazyGridToFraction(gridState: LazyGridState, columns: Int, fraction: Float) {
    val info = gridState.layoutInfo
    val total = info.totalItemsCount
    if (total <= 0) return
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0.001f) {
        gridState.scrollToItem(0, 0)
        return
    }
    if (f >= 0.999f) {
        gridState.scrollToItem(total - 1, 0)
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat().coerceAtLeast(1000f)
        gridState.scrollBy(viewport * 4f)
        return
    }
    val visible = info.visibleItemsInfo
    val avgRowHeight = if (visible.isEmpty()) 0f else visible.map { it.size.height.toFloat() }.average().toFloat()
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val (idx, offset) = fractionToScrollPosition(f, avgRowHeight, total, columns, viewport)
    gridState.scrollToItem(idx, offset)
}

/**
 * 可拖动的垂直滚动条（拉条），用于长列表/网格的快速定位。
 *
 * 注意：内部使用 `rememberUpdatedState` 与实时 `boxHeight` 状态，避免 `pointerInput` 捕获过期闭包。
 *
 * @param fraction 当前连续滚动比例（0..1，无级）
 * @param onScrollFraction 拖动时回调目标比例
 */
@Composable
fun VerticalScrollbar(
    fraction: Float,
    onScrollFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    canScroll: Boolean = true,
) {
    if (!canScroll) return
    var boxHeight by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val latestOnScrollFraction by rememberUpdatedState(onScrollFraction)

    val displayFraction = (if (dragging) dragFraction else fraction).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val thumbHeightPx = with(density) { 40.dp.toPx() }
    val travelRange = (boxHeight - thumbHeightPx).coerceAtLeast(0f)

    Box(
        modifier
            .width(20.dp)
            .fillMaxHeight()
            .onSizeChanged { boxHeight = it.height.toFloat() }
            .pointerInput(thumbHeightPx) {
                fun updateFromPointerY(y: Float) {
                    val liveTravel = (boxHeight - thumbHeightPx).coerceAtLeast(1f)
                    val frac = ((y - thumbHeightPx / 2f) / liveTravel).coerceIn(0f, 1f)
                    dragFraction = frac
                    latestOnScrollFraction(frac)
                }
                detectDragGestures(
                    onDragStart = { startOffset ->
                        dragging = true
                        updateFromPointerY(startOffset.y)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    updateFromPointerY(change.position.y)
                }
            },
    ) {
        // 滑块
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(-4, (displayFraction * travelRange).toInt()) }
                .width(6.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = if (dragging) 0.85f else 0.5f)),
        )
    }
}
