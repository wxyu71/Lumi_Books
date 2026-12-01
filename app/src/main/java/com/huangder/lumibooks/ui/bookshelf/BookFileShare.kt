package com.huangder.lumibooks.ui.bookshelf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.huangder.lumibooks.domain.model.Book
import com.huangder.lumibooks.domain.model.BookFormat
import com.huangder.lumibooks.util.BookFileAccess
import java.io.File

/** Build the original-file share intent off the main thread. No book metadata is modified. */
internal fun buildBookShareIntent(context: Context, book: Book): Intent {
    require(!book.isCloudOnly && !book.isMissing && book.filePath.isNotBlank())
    val location = book.filePath
    val name = (book.sourceDisplayName?.takeIf { it.isNotBlank() }
        ?: BookFileAccess.displayName(context, location)?.takeIf { it.isNotBlank() }
        ?: book.title).substringAfterLast('/').substringAfterLast('\\').ifBlank { "book" }
    val uri = if (BookFileAccess.isContentUri(location)) {
        BookFileAccess.withDocumentAccess(context, Uri.parse(location)) { readable ->
            // Resolve any persisted tree grant and verify that the document is still readable.
            checkNotNull(context.contentResolver.openInputStream(readable)).use { }
            readable
        }
    } else {
        val parsed = Uri.parse(location)
        val file = File(if (parsed.scheme == "file") checkNotNull(parsed.path) else location)
        require(file.isFile && file.canRead())
        val authority = "${context.packageName}.fileprovider"
        try {
            FileProvider.getUriForFile(context, authority, file, name)
        } catch (_: IllegalArgumentException) {
            // A legacy file may be outside the existing provider roots. Stage only that
            // file in the existing cache root, rather than broadening provider access.
            val directory = File(context.cacheDir, "book-share").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            directory.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
            val suffix = name.substringAfterLast('.', "").takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) }
            val snapshot = File.createTempFile("book-", suffix?.let { ".$it" } ?: ".book", directory)
            try {
                file.inputStream().use { input -> snapshot.outputStream().use { output -> input.copyTo(output) } }
                FileProvider.getUriForFile(context, authority, snapshot, name)
            } catch (failure: Exception) {
                snapshot.delete()
                throw failure
            }
        }
    }
    val mime = when (book.format) {
        BookFormat.EPUB -> "application/epub+zip"
        BookFormat.PDF -> "application/pdf"
        BookFormat.TXT -> "text/plain"
        BookFormat.MOBI -> "application/x-mobipocket-ebook"
        BookFormat.CBZ -> "application/vnd.comicbook+zip"
        BookFormat.MARKDOWN -> if (name.endsWith(".mdpack", ignoreCase = true)) "application/zip" else "text/markdown"
        BookFormat.AZW -> "application/vnd.amazon.ebook"
        BookFormat.AZW3 -> "application/x-mobi8-ebook"
        BookFormat.DOCX -> BookFormat.DOCX_MIME
        BookFormat.DOC -> BookFormat.DOC_MIME
    }
    return Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
