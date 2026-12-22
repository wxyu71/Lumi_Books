package com.huangder.lumibooks.ui.bookshelf

import com.huangder.lumibooks.domain.model.Bookmark
import com.huangder.lumibooks.domain.model.Note

internal data class BookmarkExportItem(
    val bookmark: Bookmark,
    val chapterTitle: String,
    val pageText: String?
)

internal data class BookNotesExportLabels(
    val highlightSection: String,
    val highlightContent: String,
    val chapter: String,
    val book: String,
    val noteSection: String,
    val noteSource: String,
    val userNote: String,
    val bookmarkSection: String,
    val bookmarkPage: String,
    val bookmarkRemark: String,
    val tags: String = "标签",
    val pageUnavailable: String,
    val fileSuffix: String,
    val chapterNumber: (Int) -> String,
    val underlineSection: String = highlightSection,
    val photoCount: (Int) -> String = { "【照片】$it 张" }
)

internal object BookNotesExportFormatter {

    fun format(
        bookTitle: String,
        notes: List<Note>,
        bookmarks: List<BookmarkExportItem>,
        chapterTitles: Map<Int, String>,
        labels: BookNotesExportLabels
    ): String = buildString {
        appendLine("【${labels.highlightSection}：】")
        notes.filter { !it.isNoteEntry }.forEach { note ->
            appendLine()
            appendLine("【${labels.highlightContent}】${note.selectedText.trim()}")
            appendTags(note.tags, labels.tags)
            appendLine("【${labels.chapter}】${chapterTitle(note.chapterIndex, chapterTitles, labels)}")
            appendLine("【${labels.book}】$bookTitle")
        }

        appendLine()
        appendLine("【${labels.noteSection}：】")
        notes.filter { it.isNoteEntry }.forEach { note ->
            appendLine()
            appendLine("【${labels.noteSource}】${note.selectedText.trim()}")
            if (note.note.isNotBlank() || note.photos.isEmpty()) appendLine("【${labels.userNote}】${note.note.trim()}")
            if (note.photos.isNotEmpty()) appendLine(labels.photoCount(note.photos.size))
            appendTags(note.tags, labels.tags)
            appendLine("【${labels.chapter}】${chapterTitle(note.chapterIndex, chapterTitles, labels)}")
            appendLine("【${labels.book}】$bookTitle")
        }

        appendLine()
        appendLine("【${labels.bookmarkSection}：】")
        bookmarks.forEach { item ->
            appendLine()
            appendLine(
                "【${labels.bookmarkPage}】${pageExcerpt(item.pageText, item.bookmark.title, labels.pageUnavailable)}"
            )
            item.bookmark.remark.trim().takeIf(String::isNotEmpty)?.let { remark ->
                appendLine("【${labels.bookmarkRemark}】$remark")
            }
            appendTags(item.bookmark.tags, labels.tags)
            appendLine("【${labels.chapter}】${item.chapterTitle}")
            appendLine("【${labels.book}】$bookTitle")
        }
    }.trimEnd() + "\n"


    /** Human-readable local export. Preserve selected text verbatim, but escape Markdown syntax. */
    fun formatMarkdown(
        bookTitle: String,
        notes: List<Note>,
        bookmarks: List<BookmarkExportItem>,
        chapterTitles: Map<Int, String>,
        labels: BookNotesExportLabels
    ): String = buildString {
        appendLine("# ${markdownEscape(bookTitle)}")
        appendLine()
        appendLine("## ${markdownEscape(labels.highlightSection)}")
        notes.filter { !it.isNoteEntry }.forEach { note ->
            appendLine()
            appendQuote(note.selectedText)
            appendLine()
            appendLine("- **${markdownEscape(labels.chapter)}：** ${markdownEscape(chapterTitle(note.chapterIndex, chapterTitles, labels))}")
            appendMarkdownTags(note.tags, labels.tags)
        }
        appendLine()
        appendLine("## ${markdownEscape(labels.noteSection)}")
        notes.filter { it.isNoteEntry }.forEach { note ->
            appendLine()
            appendQuote(note.selectedText)
            appendLine()
            if (note.note.isNotBlank()) {
                appendLine("**${markdownEscape(labels.userNote)}**")
                appendLine()
                appendLine(markdownEscape(note.note.trim()))
                appendLine()
            }
            appendLine("- **${markdownEscape(labels.chapter)}：** ${markdownEscape(chapterTitle(note.chapterIndex, chapterTitles, labels))}")
            appendMarkdownTags(note.tags, labels.tags)
        }
        appendLine()
        appendLine("## ${markdownEscape(labels.bookmarkSection)}")
        bookmarks.forEach { item ->
            appendLine()
            appendQuote(pageExcerpt(item.pageText, item.bookmark.title, labels.pageUnavailable))
            appendLine()
            if (item.bookmark.remark.isNotBlank()) {
                appendLine("**${markdownEscape(labels.bookmarkRemark)}：** ${markdownEscape(item.bookmark.remark.trim())}")
                appendLine()
            }
            appendLine("- **${markdownEscape(labels.chapter)}：** ${markdownEscape(item.chapterTitle)}")
            appendMarkdownTags(item.bookmark.tags, labels.tags)
        }
    }.trimEnd() + "\n"

    private fun StringBuilder.appendQuote(text: String) {
        val normalized = text.trim().replace("\r\n", "\n").replace('\r', '\n')
        normalized.lineSequence().forEach { line -> appendLine("> ${markdownEscape(line)}") }
    }

    private fun StringBuilder.appendMarkdownTags(tags: List<String>, name: String) {
        if (tags.isNotEmpty()) {
            appendLine("- **${markdownEscape(name)}：** ${tags.joinToString("、", transform = ::markdownEscape)}")
        }
    }

    /** Escape Markdown syntax without changing a reader's actual line breaks or prose.
     * In particular, an annotation beginning with "- " or "1. " must not turn into
     * an unintended list inside a blockquote or a multiline note.
     */
    private fun markdownEscape(text: String): String = text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .split('\n')
        .joinToString("\n") { line ->
            val indent = line.indexOfFirst { it != ' ' }.let { if (it < 0) line.length else it }
            val rest = line.drop(indent)
            val numbered = Regex("""^\d+[.)](?=\s)""").find(rest)
            val firstMarker = indent <= 3 &&
                (rest.startsWith("- ") || rest.startsWith("+ ") || rest.startsWith("* "))
            val markerIndex = when {
                indent > 3 -> -1
                numbered != null -> indent + numbered.value.length - 1
                firstMarker -> indent
                else -> -1
            }
            buildString {
                line.forEachIndexed { index, ch ->
                    if (index == markerIndex || ch == '\\' || ch in "`*_[]<>#|!") append('\\')
                    append(ch)
                }
            }
        }

    private fun StringBuilder.appendTags(tags: List<String>, label: String) {
        if (tags.isNotEmpty()) appendLine("【$label】${tags.joinToString("、")}")
    }

    fun pageExcerpt(pageText: String?, fallback: String, pageUnavailable: String): String {
        val normalizedPage = pageText
            ?.replace("\r\n", "\n")
            ?.replace('\r', '\n')
            ?.trim()
            .orEmpty()
        if (normalizedPage.isBlank()) return fallback.trim().ifBlank { pageUnavailable }

        val firstParagraph = normalizedPage
            .lineSequence()
            .map(String::trim)
            .firstOrNull(String::isNotEmpty)
            .orEmpty()
            .collapseWhitespace()
        val flattenedPage = normalizedPage.collapseWhitespace()
        if (flattenedPage.codePointCount(0, flattenedPage.length) <= EXCERPT_CODE_POINTS * 2) {
            return flattenedPage
        }
        return firstParagraph.takeCodePoints(EXCERPT_CODE_POINTS) +
            "…" +
            flattenedPage.takeLastCodePoints(EXCERPT_CODE_POINTS)
    }

    fun suggestedFileName(bookTitle: String, fileSuffix: String, extension: String = "txt"): String {
        val safeTitle = bookTitle
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "LumiBooks" }
        return "$safeTitle-$fileSuffix.$extension"
    }

    private fun chapterTitle(
        chapterIndex: Int,
        chapterTitles: Map<Int, String>,
        labels: BookNotesExportLabels
    ): String {
        return chapterTitles[chapterIndex]
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?: labels.chapterNumber(chapterIndex + 1)
    }

    private fun String.collapseWhitespace(): String = replace(Regex("\\s+"), " ").trim()

    private fun String.takeCodePoints(count: Int): String {
        if (isEmpty() || count <= 0) return ""
        val end = offsetByCodePoints(0, minOf(count, codePointCount(0, length)))
        return substring(0, end)
    }

    private fun String.takeLastCodePoints(count: Int): String {
        if (isEmpty() || count <= 0) return ""
        val total = codePointCount(0, length)
        val start = offsetByCodePoints(0, (total - count).coerceAtLeast(0))
        return substring(start)
    }

    private const val EXCERPT_CODE_POINTS = 5
}
