package com.swiffle.app.ui.canvas

/**
 * Keep a slow or corrupt tile from blocking the rest of the visible page.
 * Keys from old viewports are dropped; the next visit is allowed to try again.
 */
internal class ViewportTileRetry<Key>(private val cooldownMs: Long = 750L) {
    private val failedUntil = HashMap<Key, Long>()

    fun next(
        prioritized: List<Key>,
        nowMs: Long,
        isReady: (Key) -> Boolean
    ): Key? {
        if (failedUntil.isNotEmpty()) {
            val active = prioritized.toHashSet()
            failedUntil.keys.retainAll(active)
        }
        return prioritized.firstOrNull {
            !isReady(it) && (failedUntil[it]?.let { retryAt -> nowMs >= retryAt } != false)
        }
    }

    fun failed(key: Key, nowMs: Long) {
        failedUntil[key] = nowMs + cooldownMs
    }

    fun clear(key: Key) {
        failedUntil.remove(key)
    }
}
