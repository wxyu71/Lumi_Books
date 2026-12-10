package com.huangder.lumibooks.util.epub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Literal non-overlapping matching in reading order. KMP avoids rescanning long repeated
 * prefixes; the offset ring retains only query-length source offsets, even in huge chapters.
 * Case folding matches Kotlin's Char.equals(ignoreCase = true), without changing UTF-16 offsets.
 */
internal class LiteralBookMatcher(query: String, private val ignoreWhitespace: Boolean = false) {
    private val pattern = buildString(query.length) {
        query.forEach { if (!ignoreWhitespace || !it.isSearchWhitespace()) append(it.searchFold()) }
    }
    private val failure = IntArray(pattern.length).also { table ->
        var length = 0
        for (i in 1 until pattern.length) {
            while (length > 0 && pattern[i] != pattern[length]) length = table[length - 1]
            if (pattern[i] == pattern[length]) length++
            table[i] = length
        }
    }

    val isEmpty: Boolean get() = pattern.isEmpty()

    /** onMatch receives the original UTF-16 start and exclusive end; false stops the scan. */
    suspend fun scan(text: String, onMatch: suspend (Int, Int) -> Boolean) {
        if (isEmpty) return
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        val offsets = IntArray(pattern.length)
        var next = 0
        var matched = 0
        for (index in text.indices) {
            if (index and 4095 == 0) coroutine.ensureActive()
            val char = text[index]
            if (ignoreWhitespace && char.isSearchWhitespace()) continue
            offsets[next] = index
            next = (next + 1) % offsets.size
            val folded = char.searchFold()
            while (matched > 0 && folded != pattern[matched]) matched = failure[matched - 1]
            if (folded == pattern[matched]) matched++
            if (matched == pattern.length) {
                coroutine.ensureActive()
                if (!onMatch(offsets[next], index + 1)) return
                matched = 0 // Preserve the reader's existing non-overlapping match semantics.
            }
        }
        coroutine.ensureActive()
    }
}

private fun Char.searchFold(): Char = uppercaseChar().lowercaseChar()

private fun Char.isSearchWhitespace(): Boolean =
    isWhitespace() || this == '\u00A0' || this in '\u200B'..'\u200D' ||
        this == '\u2060' || this == '\uFEFF'

/** Deliver an early first match, then bounded batches; a slow consumer applies backpressure. */
internal class SearchBatcher<T>(
    private val limit: Int,
    private val onBatch: suspend (List<T>) -> Unit
) {
    private val pending = ArrayList<T>(64)
    private var count = 0
    val isFull: Boolean get() = count >= limit

    suspend fun add(value: T): Boolean {
        if (isFull) return false
        pending.add(value)
        count++
        if (count == 1 || pending.size == 64 || isFull) flush()
        return !isFull
    }

    suspend fun flush() {
        if (pending.isEmpty()) return
        currentCoroutineContext().ensureActive()
        val batch = pending.toList()
        pending.clear()
        onBatch(batch)
        currentCoroutineContext().ensureActive()
    }
}

/** EPUB and MOBI original-layout search share the same locator and matching semantics. */
internal object BookTextSearch {
    private const val PREFIX_LENGTH = 32
    private const val SUFFIX_LENGTH = 32
    private val contextWhitespace = Regex("[\\s\\u00A0\\u200B-\\u200D\\u2060\\uFEFF]+")

    suspend fun collect(
        chapterCount: Int,
        query: String,
        maxResults: Int = Int.MAX_VALUE,
        chapterText: suspend (Int) -> String?,
        chapterHref: (Int) -> String
    ): List<EpubSearchMatch> {
        val results = ArrayList<EpubSearchMatch>()
        scan(chapterCount, query, maxResults, chapterText, chapterHref) { results.addAll(it) }
        return results
    }

    suspend fun scan(
        chapterCount: Int,
        query: String,
        maxResults: Int,
        chapterText: suspend (Int) -> String?,
        chapterHref: (Int) -> String,
        onBatch: suspend (List<EpubSearchMatch>) -> Unit
    ): Unit = withContext(Dispatchers.IO) {
        val matcher = LiteralBookMatcher(query, ignoreWhitespace = true)
        if (matcher.isEmpty || maxResults <= 0) return@withContext

        val batches = SearchBatcher(maxResults, onBatch)
        for (chapterIndex in 0 until chapterCount) {
            currentCoroutineContext().ensureActive()
            val text = chapterText(chapterIndex) ?: continue
            val href = chapterHref(chapterIndex)
            matcher.scan(text) { rawStart, rawEnd ->
                val contextStart = (rawStart - 12).coerceAtLeast(0)
                val contextEnd = (rawEnd + 100).coerceAtMost(text.length)
                batches.add(
                    EpubSearchMatch(
                        chapterIndex = chapterIndex,
                        charOffset = rawStart,
                        matchLength = rawEnd - rawStart,
                        context = text.substring(contextStart, contextEnd).replace(contextWhitespace, " ").trim(),
                        locator = EpubLocator(
                            version = 2,
                            href = href,
                            textPosition = rawStart,
                            textLength = text.length,
                            exact = text.substring(rawStart, rawEnd),
                            prefix = text.substring((rawStart - PREFIX_LENGTH).coerceAtLeast(0), rawStart),
                            suffix = text.substring(rawEnd, (rawEnd + SUFFIX_LENGTH).coerceAtMost(text.length)),
                            progression = rawStart.toFloat() / text.length.coerceAtLeast(1)
                        )
                    )
                )
            }
            if (batches.isFull) break
        }
        batches.flush()
    }
}
