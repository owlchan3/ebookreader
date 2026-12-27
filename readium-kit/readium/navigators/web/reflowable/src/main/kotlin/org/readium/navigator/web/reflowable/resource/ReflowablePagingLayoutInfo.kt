/*
 * Copyright 2025 Readium Foundation. All rights reserved.
 * Use of this source code is governed by the BSD-style license
 * available in the top-level LICENSE file of the project.
 */

package org.readium.navigator.web.reflowable.resource

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.readium.navigator.web.internals.pager.PagingLayoutInfo
import timber.log.Timber

internal class ReflowablePagingLayoutInfo(
    private val pagerState: PagerState,
    private val pageStates: List<ReflowableResourceState>,
    private val direction: LayoutDirection,
    override val density: Density,
) : PagingLayoutInfo {

    override val orientation: Orientation = Orientation.Horizontal

    override val pageSize: Int get() =
        pagerState.layoutInfo.pageSize

    override val pageSpacing: Int get() =
        0

    override val upDownDifference: Offset
        get() = Offset.Zero

    override val reverseLayout: Boolean get() =
        direction == LayoutDirection.Rtl && orientation == Orientation.Horizontal

    override val canScrollForward: Boolean
        get() = pagerState.layoutInfo.visiblePagesInfo.last()
            .let { pageInfo -> pageInfo.index < pagerState.pageCount - 1 || pageInfo.offset > 0 } || run {
            val lastResourceState = pageStates[pagerState.pageCount - 1]
            val scrollController = lastResourceState.scrollController.value ?: return false
            return scrollController.canMoveForward(orientation, direction)
        }

    override val canScrollBackward: Boolean
        get() = pagerState.layoutInfo.visiblePagesInfo.first()
            .let { pageInfo -> pageInfo.index > 0 || pageInfo.offset < 0 } || run {
            val scrollController = pageStates[0].scrollController.value ?: return false
            return scrollController.canMoveBackward(orientation, direction)
        }

    override val visiblePageOffsets: List<Int>
        get() = buildList<Int> {
            val pagerVisible = pagerState.layoutInfo.visiblePagesInfo
                .map { it.index to it.offset }
            val webViewVisible = pagerVisible.map {
                pageStates[it.first].scrollController.value?.scrollX to
                    pageStates[it.first].scrollController.value?.maxScrollX
            }
            Timber.d("pager $pagerVisible webview $webViewVisible")

            val pageSize = pageSize
            val firstPage = pagerState.layoutInfo.visiblePagesInfo.first()
            val lastPage = pagerState.layoutInfo.visiblePagesInfo.last()

            if (firstPage.index == lastPage.index) {
                val index = firstPage.index
                val scrollX = pageStates[index].scrollController.value?.scrollX ?: 0
                if (direction == LayoutDirection.Ltr) {
                    add(-scrollX % pageSize)
                    add(-scrollX % pageSize + pageSize)
                } else {
                    add(scrollX % pageSize - pageSize)
                    add(scrollX % pageSize)
                }
                Timber.d("visiblePageOffsets if $this pageSize $pageSize")
            } else {
                // EBookReader patch (模块 G)：快速跨章滑动时相邻章 scrollController 可能尚未就绪，
                // 按 0 兜底保证松手后 snapFlingBehavior 始终能正确吸附到整页边界，不再半卡在两章中间。
                val firstScrollController = pageStates[firstPage.index].scrollController.value
                val lastScrollController = pageStates[lastPage.index].scrollController.value
                val firstScrollX = firstScrollController?.scrollX ?: 0
                val firstMaxScrollX = firstScrollController?.maxScrollX ?: 0
                val lastScrollX = lastScrollController?.scrollX ?: 0
                val lastMaxScrollX = lastScrollController?.maxScrollX ?: 0
                if (direction == LayoutDirection.Ltr) {
                    // To get to the left bound, we first need to scroll the last visible page to zero.
                    add(lastPage.offset - pageSize - lastScrollX)
                    // To get to the right bound, we first need to scroll the first visible page
                    // as far as possible.
                    add(lastPage.offset + firstMaxScrollX - firstScrollX)
                } else {
                    // To get to the right bound, we first need to scroll the last visible page as far as possible.
                    add(lastPage.offset - pageSize + lastMaxScrollX - lastScrollX)
                    // To get to the left bound, we first need to scroll the first visible page to zero.
                    add(lastPage.offset - firstScrollX)
                }
                Timber.d("visiblePageOffsets else $this")
            }
        }
}
