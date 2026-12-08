package com.huangder.lumibooks.util.epub

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteralBookMatcherTest {
    @Test
    fun matchesAcrossInvisibleWhitespaceWithOriginalOffsets() = runBlocking {
        val text = "xA\u200BB\nC abc AB C"
        val matches = mutableListOf<Pair<Int, Int>>()
        LiteralBookMatcher("a b c", ignoreWhitespace = true).scan(text) { start, end ->
            matches.add(start to end)
            true
        }
        assertEquals(listOf("A\u200BB\nC", "abc", "AB C"), matches.map { text.substring(it.first, it.second) })
        assertEquals(1, matches.first().first)
    }

    @Test
    fun matchesKotlinLiteralSemanticsIncludingRepeatedPrefixesAndUnicode() = runBlocking {
        val text = "aaaaaaa aaaa Åå Kk Σσς İstanbul i I ı"
        for (query in listOf("aaa", "aaaaab", "å", "k", "σ", "i", "a a", " ", "不存在")) {
            val expected = mutableListOf<Int>()
            var from = 0
            while (true) {
                val at = text.indexOf(query, from, ignoreCase = true)
                if (at < 0) break
                expected.add(at)
                from = at + query.length
            }
            val actual = mutableListOf<Int>()
            LiteralBookMatcher(query).scan(text) { start, end ->
                assertEquals(query.length, end - start)
                actual.add(start)
                true
            }
            assertEquals(query, expected, actual)
        }
    }

    @Test
    fun streamsThousandsInOrderAndCanCancelBeforeReadingAnotherChapter() = runBlocking {
        val batches = mutableListOf<List<EpubSearchMatch>>()
        BookTextSearch.scan(3, "hit", Int.MAX_VALUE, { "hit ".repeat(1500) }, { it.toString() }) {
            batches.add(it)
        }
        val matches = batches.flatten()
        assertEquals(4500, matches.size)
        assertEquals(2, matches.last().chapterIndex)
        assertEquals(5996, matches.last().charOffset)
        assertTrue(batches.all { it.size in 1..64 })

        var chaptersRead = 0
        var batchesRead = 0
        try {
            BookTextSearch.scan(3, "hit", Int.MAX_VALUE, {
                chaptersRead++
                "hit ".repeat(1500)
            }, { it.toString() }) {
                batchesRead++
                throw CancellationException("cancel test")
            }
            throw AssertionError("Expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(1, chaptersRead)
            assertEquals(1, batchesRead)
        }
    }
}
