package com.example.myapplication

/** Scroll frames update only this small in-memory accumulator, never preferences or the library. */
internal class ProgressBuffer {
    data class Entry(val page: Int, val part: Int, val offset: Float, val count: Int, val seen: Set<Int>)
    private val seen = mutableSetOf<Int>()
    private var latest: Entry? = null
    private var saved: Entry? = null
    fun record(page: Int, part: Int, offset: Float, count: Int, viewed: Set<Int>) {
        seen.addAll(viewed)
        latest = Entry(page, part, offset, count, emptySet())
    }
    fun flush(save: (Int, Int, Float, Int, Set<Int>) -> Unit) {
        val current = latest?.copy(seen = seen.toSet()) ?: return
        if (current != saved) { save(current.page, current.part, current.offset, current.count, current.seen); saved = current }
    }
}
internal class ReadingOffset(var fraction: Float)
