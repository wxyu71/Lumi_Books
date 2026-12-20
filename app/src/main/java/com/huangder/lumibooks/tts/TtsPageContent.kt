package com.huangder.lumibooks.tts

import java.security.MessageDigest

data class TtsPageLocation(
    val chapterIndex: Int,
    val pageIndex: Int
)

data class TtsPageContent(
    val location: TtsPageLocation,
    val text: String,
    val previous: TtsPageLocation?,
    val next: TtsPageLocation?,
    /** Offsets in the text source used to build the current layout. */
    val startCharacterOffset: Int = 0,
    val endCharacterOffset: Int = startCharacterOffset + text.length,
    /** A chapter-sized background fallback is playable but is not a renderer page. */
    val isVisualPage: Boolean = true
) {
    val resumeFingerprint: String
        get() = buildTtsPageFingerprint(
            location,
            startCharacterOffset,
            text,
            endCharacterOffset
        )
}

internal fun recoverTtsPageText(
    page: TtsPageContent,
    chapter: TtsChapterSnapshot
): TtsPageContent? {
    if (chapter.index != page.location.chapterIndex) return null
    val start = page.startCharacterOffset.coerceIn(0, chapter.text.length)
    val end = page.endCharacterOffset.coerceIn(start, chapter.text.length)
    if (start == end) return null
    return page.copy(text = chapter.text.substring(start, end))
}

data class TtsTextSegment(
    val text: String,
    val startCharacterOffset: Int,
    val endCharacterOffset: Int,
    val canContinueAcrossPage: Boolean = true,
    /** UTF-16 source spans, present only when speech text is not an identity slice. */
    internal val sourceRanges: List<IntRange>? = null
) {
    internal fun sourceRangeAt(index: Int): IntRange =
        sourceRanges?.get(index) ?: (startCharacterOffset + index)..(startCharacterOffset + index)

    internal fun sourceOffsetAt(index: Int): Int = sourceRangeAt(index).first

    internal fun spokenSlice(start: Int, end: Int): TtsTextSegment = TtsTextSegment(
        text = text.substring(start, end),
        startCharacterOffset = sourceOffsetAt(start),
        endCharacterOffset = sourceRangeAt(end - 1).last + 1,
        canContinueAcrossPage = false,
        sourceRanges = sourceRanges?.subList(start, end)
    )
}

internal fun List<IntRange>.nonIdentityRanges(start: Int): List<IntRange>? =
    takeUnless { ranges -> ranges.withIndex().all { (index, range) ->
        range.first == start + index && range.last == range.first
    } }

data class TtsPageTurnRequest(
    val bookId: String,
    val sessionId: Long,
    val requestId: Long,
    val location: TtsPageLocation,
    /** Current original-text anchor for in-utterance visual following. */
    val characterOffset: Int? = null,
    val paginationRevision: Long = 0L
)

enum class TtsPageChangeOrigin {
    USER,
    TTS_FOLLOW,
    LAYOUT
}


internal fun buildTtsPageFingerprint(
    location: TtsPageLocation,
    startCharacterOffset: Int,
    text: String,
    endCharacterOffset: Int = startCharacterOffset + text.length
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    listOf(
        location.chapterIndex.toString(),
        location.pageIndex.toString(),
        startCharacterOffset.toString(),
        endCharacterOffset.toString(),
        text
    ).forEach { value ->
        digest.update(value.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
    }
    return digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
