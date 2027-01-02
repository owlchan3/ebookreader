@file:OptIn(ExperimentalReadiumApi::class)

package org.readium.navigator.web.reflowable.resource

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.LayoutDirection
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.navigator.common.HtmlId
import org.readium.navigator.common.Progression
import org.readium.r2.shared.ExperimentalReadiumApi

class ReturnNavigationTest {
    private fun at(value: Double) = ReflowableResourceLocation.Progression(Progression(value)!!)

    private fun ReflowableResourceState.land(request: PendingGo = pendingGo!!) =
        acknowledgePendingLocation(request, Orientation.Horizontal, LayoutDirection.Ltr)

    @Test fun returningBeforeAnchorCallbackKeepsOriginalPageAndResumesOnce() {
        val chapter = ReflowableResourceState(0, at(0.4))
        chapter.land()
        assertTrue(chapter.pageTurnReady)
        chapter.go(ReflowableResourceLocation.HtmlId(HtmlId("section")), null)
        val stale = chapter.pendingGo!!
        var resumed = 0
        chapter.go(at(0.4), Continuation(EmptyCoroutineContext) { it.getOrThrow(); resumed++ })
        val back = chapter.pendingGo!!
        chapter.land(stale)
        assertFalse(chapter.pageTurnReady)
        assertSame(back, chapter.pendingGo)
        chapter.land(back)
        chapter.land(back)
        assertTrue(chapter.pageTurnReady)
        assertEquals(1, resumed)
        assertEquals(0.4, chapter.currentProgression!!.value, 0.0)
    }

    @Test fun previousCancellationCannotClearNewJumpToSamePage() {
        val old = at(0.0)
        val chapter = ReflowableResourceState(1, old)
        val fresh = at(0.0)
        chapter.go(fresh, null)
        chapter.cancelPendingLocation(old)
        assertSame(fresh, chapter.pendingGo!!.location)
        assertFalse(chapter.pageTurnReady)
        chapter.land()
        assertTrue(chapter.pageTurnReady)
    }

    @Test fun recycledChapterBlocksPageTurnsUntilItHasLandedAgain() {
        val chapter = ReflowableResourceState(3, at(0.5))
        chapter.land()
        chapter.positionSettled = false
        chapter.go(at(1.0), null)
        val old = chapter.pendingGo!!
        chapter.go(at(0.5), null)
        chapter.land(old)
        assertFalse(chapter.pageTurnReady)
        chapter.land()
        assertTrue(chapter.pageTurnReady)
        assertEquals(0.5, chapter.currentProgression!!.value, 0.0)
    }
}
