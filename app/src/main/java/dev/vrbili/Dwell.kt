package dev.vrbili

/** Times are monotonic milliseconds. A new page under a stationary gaze never auto-clicks. */
internal class Dwell {
    private var id: String? = null
    private var since = 0L
    private var blockedUntil = 0L
    private var originX = Float.NaN
    private var originY = Float.NaN
    private var latched = false
    var progress = 0f
        private set

    fun block(now: Long) {
        id = null
        blockedUntil = now + 1800L
        progress = 0f
        latched = true
    }

    fun step(now: Long, target: String?, x: Float, y: Float): Boolean {
        if (now < blockedUntil || !originX.isFinite()) {
            originX = x
            originY = y
            return false
        }
        val distance = (x-originX)*(x-originX) + (y-originY)*(y-originY)
        if (latched && distance < 36*36) return false
        if (latched && id == target && id != null) return false
        latched = false
        if (target == null || target != id || distance > 22*22) {
            id = target
            originX = x
            originY = y
            since = now
            progress = 0f
            return false
        }
        val deliberate = listOf("like","share","login","external","-vr","local","favorite","later","web").any(target::contains)
        progress = ((now - since) / (if (deliberate) 1900f else 1100f)).coerceIn(0f, 1f)
        if (progress < 1f) return false
        latched = true
        progress = 0f
        return true
    }
}
