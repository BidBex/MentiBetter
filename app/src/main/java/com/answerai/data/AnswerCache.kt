package com.answerai.data

/**
 * Small in-memory LRU cache of answered questions. Lookup is fuzzy (see [ParsedQuestion.isSameAs])
 * so that minor OCR differences between two captures of the same question still hit the cache.
 *
 * Both confident and uncertain answers are stored. Caching an uncertain result stops the auto
 * pipeline from asking the model again every poll while the same (unanswerable) question is on
 * screen. A manual refresh bypasses the cache (see [AnswerCache.put] / the pipeline), so the user
 * can still force a retry.
 */
class AnswerCache(private val capacity: Int = 100) {
    private val entries = ArrayDeque<Pair<ParsedQuestion, AiAnswer>>()

    @Synchronized
    fun get(question: ParsedQuestion): AiAnswer? {
        val index = entries.indexOfFirst { it.first.isSameAs(question) }
        if (index < 0) return null
        val entry = entries.removeAt(index)
        entries.addLast(entry) // mark most recently used
        return entry.second
    }

    @Synchronized
    fun put(question: ParsedQuestion, answer: AiAnswer) {
        entries.removeAll { it.first.isSameAs(question) }
        entries.addLast(question to answer)
        while (entries.size > capacity) entries.removeFirst()
    }

    /** Remove a cached entry so the next lookup misses and the question is asked again. */
    @Synchronized
    fun invalidate(question: ParsedQuestion) {
        entries.removeAll { it.first.isSameAs(question) }
    }

    @Synchronized
    fun clear() = entries.clear()

    @get:Synchronized
    val size: Int get() = entries.size
}
