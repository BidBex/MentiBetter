package com.answerai.data

/**
 * Small in-memory LRU cache of answered questions. Lookup is fuzzy (see [ParsedQuestion.isSameAs])
 * so that minor OCR differences between two captures of the same question still hit the cache.
 * Only confident answers are stored; uncertain ones should be retried.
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
        if (answer.isUncertain) return
        entries.removeAll { it.first.isSameAs(question) }
        entries.addLast(question to answer)
        while (entries.size > capacity) entries.removeFirst()
    }

    @Synchronized
    fun clear() = entries.clear()

    @get:Synchronized
    val size: Int get() = entries.size
}
