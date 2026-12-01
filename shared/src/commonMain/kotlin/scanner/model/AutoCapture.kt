package scanner.model

import kotlin.math.abs

/** A stationary, fully visible page is required; movement or loss resets the countdown. */
class AutoCaptureTracker {
    private var anchor: List<Point>? = null
    private var since = 0L
    private var samples = 0
    private var fired = false
    var progress: Float = 0f
        private set
    fun update(points: List<Point>?, now: Long): Boolean {
        if (fired) return false
        if (points == null || !validCorners(points) || points.any { it.x < .02f || it.x > .98f || it.y < .02f || it.y > .98f }) {
            anchor = null; samples = 0; progress = 0f; return false
        }
        val previous = anchor
        if (previous == null || points.indices.any { abs(points[it].x-previous[it].x) > .025f || abs(points[it].y-previous[it].y) > .025f }) {
            anchor = points; since = now; samples = 1; progress = 0f; return false
        }
        samples++
        progress = minOf(((now-since)/1400f).coerceIn(0f,1f),samples/5f)
        if (samples >= 5 && now - since >= 1400) { fired = true; return true }
        return false
    }
}

/** Rearm batch capture only after the previous page moves or disappears. */
class NextPageGate {
    private var waiting=false
    private var previous:List<Point>?=null
    private var lostFrames=0
    fun captured(points:List<Point>?) { waiting=true;previous=points;lostFrames=0 }
    fun accept(points:List<Point>?):Boolean {
        if(!waiting) return true
        if(points==null) lostFrames++ else lostFrames=0
        val old=previous
        if(lostFrames>=3 || (old!=null && points!=null && points.indices.any{abs(points[it].x-old[it].x)>.12f || abs(points[it].y-old[it].y)>.12f})) waiting=false
        return !waiting
    }
}
