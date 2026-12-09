package dev.spearhead.pluskey.core.engine

/**
 * Bounded FIFO deduplicator for logcat events keyed on (action, downTime) (AGENTS.md §8.3).
 */
class EventDeduplicator(
    private val capacity: Int = DEFAULT_CAPACITY,
) {
    private data class EventKey(val action: Int, val downTimeMs: Long)

    private val recent = ArrayDeque<EventKey>(capacity)
    private val lookup = HashSet<EventKey>(capacity * 2)

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    /**
     * Returns true if (action, downTimeMs) was seen within the last [capacity] distinct events.
     * Otherwise records it and returns false.
     */
    fun isDuplicateAndRecord(action: Int, downTimeMs: Long): Boolean {
        val key = EventKey(action, downTimeMs)
        if (lookup.contains(key)) {
            return true
        }
        if (recent.size >= capacity) {
            val evicted = recent.removeFirst()
            lookup.remove(evicted)
        }
        recent.addLast(key)
        lookup.add(key)
        return false
    }

    fun clear() {
        recent.clear()
        lookup.clear()
    }

    companion object {
        const val DEFAULT_CAPACITY = 20
    }
}
