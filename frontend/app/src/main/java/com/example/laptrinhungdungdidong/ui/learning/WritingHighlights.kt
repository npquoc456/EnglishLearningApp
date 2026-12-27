package com.example.laptrinhungdungdidong.ui.learning

/** Longest, whole-term matches first so overlapping AI corrections are painted once. */
object WritingHighlights {
    data class Range(val start: Int, val end: Int)
    fun ranges(text: String, terms: List<String>): List<Range> {
        val used = BooleanArray(text.length)
        val result = mutableListOf<Range>()
        terms.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }.forEach { term ->
            val regex = Regex("(?<![\\p{L}\\p{N}])${Regex.escape(term)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            regex.findAll(text).forEach { match ->
                val start = match.range.first
                val end = match.range.last + 1
                if ((start until end).none { used[it] }) {
                    (start until end).forEach { used[it] = true }
                    result.add(Range(start, end))
                }
            }
        }
        return result.sortedBy { it.start }
    }
}
