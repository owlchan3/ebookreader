package org.readium.navigator.web.reflowable

/** A transient zero scroll range is not proof of a single-page chapter. */
internal class PageTapGuard {
    enum class Action { WAIT, MOVE, CROSS, IGNORE }

    private var previousRange: Int? = null
    private var stableFrames = 0

    fun decide(ready: Boolean, canMove: Boolean, animating: Boolean, range: Int, distanceToEdge: Int): Action {
        if (!ready || range < 0) {
            previousRange = null
            return Action.WAIT
        }
        if (canMove) return Action.MOVE
        // Do not promote a second tap to a chapter turn while landing on the final page.
        if (animating) return Action.IGNORE
        // A partial swipe can leave less than half a page. Snap to the actual edge first.
        if (distanceToEdge > 2) return Action.MOVE
        if (distanceToEdge < -2) {
            previousRange = null
            return Action.WAIT
        }
        stableFrames = if (previousRange == range) stableFrames + 1 else 0
        previousRange = range
        val required = if (range == 0) 4 else 1
        return if (stableFrames >= required) Action.CROSS else Action.WAIT
    }
}
