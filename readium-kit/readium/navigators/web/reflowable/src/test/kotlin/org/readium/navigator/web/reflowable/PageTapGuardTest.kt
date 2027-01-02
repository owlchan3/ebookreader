package org.readium.navigator.web.reflowable

import org.junit.Assert.assertEquals
import org.junit.Test
import org.readium.navigator.web.reflowable.PageTapGuard.Action

class PageTapGuardTest {
    @Test fun loadingAndTransientZeroCannotSkipChapter() {
        val guard = PageTapGuard()
        repeat(20) { assertEquals(Action.WAIT, guard.decide(false, false, false, 0, 0)) }
        repeat(3) { assertEquals(Action.WAIT, guard.decide(true, false, false, 0, 0)) }
        assertEquals(Action.MOVE, guard.decide(true, true, false, 2400, 2400))
    }

    @Test fun lastPageMustHaveLanded() {
        val guard = PageTapGuard()
        assertEquals(Action.MOVE, guard.decide(true, true, true, 2400, 1500))
        assertEquals(Action.IGNORE, guard.decide(true, false, true, 2400, 700))
        assertEquals(Action.MOVE, guard.decide(true, false, false, 2400, 300))
        assertEquals(Action.WAIT, guard.decide(true, false, false, 2400, 0))
        assertEquals(Action.CROSS, guard.decide(true, false, false, 2400, 0))
    }

    @Test fun singlePageCanStillTurnAfterStableLayout() {
        val guard = PageTapGuard()
        repeat(4) { assertEquals(Action.WAIT, guard.decide(true, false, false, 0, 0)) }
        assertEquals(Action.CROSS, guard.decide(true, false, false, 0, 0))
    }
}
