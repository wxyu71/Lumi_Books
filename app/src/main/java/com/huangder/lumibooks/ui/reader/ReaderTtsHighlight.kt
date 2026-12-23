package com.huangder.lumibooks.ui.reader

import com.huangder.lumibooks.tts.TtsListeningFrame

/** Keep the complete spoken range and its page in the same playback snapshot. */
internal fun TtsListeningFrame.readerHighlightPosition(fullscreen: Boolean): TtsSentencePosition? {
    if (fullscreen) return null
    val sentence = utterance ?: return null
    val sourcePage = page ?: return null
    return TtsSentencePosition(
        chapterIndex = sourcePage.location.chapterIndex,
        startOffset = sentence.startCharacterOffset,
        endOffset = sentence.endCharacterOffset
    )
}

/** The full utterance is still painted; only navigation/visibility uses this narrow anchor. */
internal fun TtsListeningFrame.readerFollowPosition(fullscreen: Boolean): TtsSentencePosition? {
    val highlight = readerHighlightPosition(fullscreen) ?: return null
    val offset = spokenOffset?.takeIf { it in highlight.startOffset until highlight.endOffset }
        ?: return highlight
    return TtsSentencePosition(highlight.chapterIndex, offset, offset + 1)
}
