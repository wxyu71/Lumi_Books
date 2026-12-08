package com.huangder.lumibooks.ui.bookshelf

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.huangder.lumibooks.R
import com.huangder.lumibooks.data.local.entity.BookEntity
import com.huangder.lumibooks.util.LocaleHelper
import com.huangder.lumibooks.widget.WidgetDataEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the actual detail Activity and the production Room repository. */
@RunWith(AndroidJUnit4::class)
class BookInlineMetadataInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val dao = EntryPointAccessors.fromApplication(context, WidgetDataEntryPoint::class.java).bookDao()
    private fun label(id: Int) = LocaleHelper.applyLanguage(context).getString(id)

    private fun editable(value: String) = hasText(value) and hasClickAction()

    private fun awaitField(value: String) {
        val matcher = editable(value)
        compose.waitUntil(20_000) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 &&
                compose.onNode(matcher).isDisplayed()
        }
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun awaitEditor(labelId: Int): SemanticsNodeInteraction {
        val matcher = hasTestTag("inline-book-metadata-editor") and
            hasContentDescription(label(labelId))
        // combinedClickable defers a single tap until the double-tap window ends.
        // Wait for the actual visible editor, advancing the Compose clock, not another tap.
        compose.waitUntil(5_000) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 &&
                compose.onNode(matcher).isDisplayed()
        }
        return compose.onNode(matcher).assertIsDisplayed()
    }

    // getUnclippedBoundsInRoot returns DpRect; derive height from its vertical edges.
    private fun editorHeightDp(editor: SemanticsNodeInteraction): Float {
        val bounds = editor.getUnclippedBoundsInRoot()
        return (bounds.bottom - bounds.top).value
    }

    private fun awaitSaved(id: String, title: String, author: String) {
        compose.waitUntil(20_000) {
            runBlocking { dao.getBookById(id)?.let { it.title == title && it.author == author } == true }
        }
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("inline-book-metadata-editor").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test fun inlineTitleAndAuthorSaveCancelAndSurviveReopening() {
        val id = UUID.randomUUID().toString()
        val original = "CI title ${id.take(8)}"
        val author = "CI author ${id.take(8)}"
        val longTitle = "A very long title " + "abcdefghijklmnopqrstuvwxyz ".repeat(5) + id.take(8)
        val revised = "Beginning $longTitle end"
        val revisedAuthor = "Revised ${id.take(8)}"
        val file = File(context.filesDir, "$id.txt").apply { writeText("Independent test book.") }
        try {
            runBlocking {
                dao.insertBook(BookEntity(id, original, author, file.absolutePath, null,
                    "TXT", 0L, .25f, locatorJson = "initial-position", createdAt = System.currentTimeMillis()))
            }
            val intent = Intent(context, BookDetailsActivity::class.java)
                .putExtra(BookDetailsActivity.EXTRA_BOOK_ID, id)
            ActivityScenario.launch<BookDetailsActivity>(intent).use {
                awaitField(original)
                compose.onNode(editable(original)).performTouchInput { doubleClick() }
                val editor = awaitEditor(R.string.book_title_label)
                val shortHeight = editorHeightDp(editor)
                editor.performTextReplacement(longTitle)
                val layouts = mutableListOf<TextLayoutResult>()
                editor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("Long title must wrap", layouts.single().lineCount > 1)
                val boundedHeight = editorHeightDp(editor)
                assertTrue("Long title editor must grow", boundedHeight > shortHeight)
                editor.performTextReplacement(longTitle.repeat(4))
                assertEquals("Long title editor must stop growing at its line cap",
                    boundedHeight, editorHeightDp(editor), 1f)
                editor.performTextReplacement(longTitle)
                editor.performTextInputSelection(TextRange(0))
                editor.performTextInput("Beginning ")
                editor.performTextInputSelection(TextRange("Beginning ".length + longTitle.length))
                editor.performTextInput(" end")
                editor.assertTextEquals(revised)
                // A concurrent progress update must not be overwritten by metadata save.
                runBlocking { dao.updateReadingPosition(id, .6f, "current-position") }
                editor.performImeAction()
                awaitSaved(id, revised, author)
                awaitField(revised)

                awaitField(author)
                compose.onNode(editable(author)).performTouchInput { longClick() }
                val authorEditor = awaitEditor(R.string.book_author_label)
                val shortAuthorHeight = editorHeightDp(authorEditor)
                authorEditor.performTextReplacement(("Long author name ").repeat(20))
                val authorLayouts = mutableListOf<TextLayoutResult>()
                authorEditor.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(authorLayouts) }
                assertTrue("Long author must wrap", authorLayouts.single().lineCount > 1)
                val authorHeight = editorHeightDp(authorEditor)
                assertTrue(authorHeight >= shortAuthorHeight)
                authorEditor.performTextReplacement(("Long author name ").repeat(40))
                assertEquals(authorHeight, editorHeightDp(authorEditor), 1f)
                authorEditor.performTextReplacement(revisedAuthor)
                compose.onNodeWithContentDescription(label(R.string.save)).performClick()
                awaitSaved(id, revised, revisedAuthor)
                awaitField(revisedAuthor)

                compose.onNode(editable(revisedAuthor)).performClick()
                awaitEditor(R.string.book_author_label).performTextReplacement("Discard this draft")
                compose.onNodeWithContentDescription(label(R.string.cancel)).performClick()
                awaitSaved(id, revised, revisedAuthor)
                awaitField(revisedAuthor)
                compose.onNodeWithText(label(R.string.edit_book_info)).assertDoesNotExist()
            }
            ActivityScenario.launch<BookDetailsActivity>(intent).use {
                awaitField(revised)
                awaitField(revisedAuthor)
            }
            val saved = runBlocking { checkNotNull(dao.getBookById(id)) }
            assertEquals(.6f, saved.readingProgress, 0f)
            assertEquals("current-position", saved.locatorJson)
            assertEquals(file.absolutePath, saved.filePath)
        } finally {
            runBlocking { dao.deleteBookWithRelatedData(id) }
            file.delete()
        }
    }
    @Test fun detailDockSharesTheOriginalBookWithAndroidChooser() {
        val id = UUID.randomUUID().toString()
        val title = "Share test $id"
        val bytes = "Original book contents $id"
        val file = File(context.getExternalFilesDir("books"), "$id.txt").apply {
            parentFile?.mkdirs()
            writeText(bytes)
        }
        val captured = AtomicReference<Intent>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                captured.set(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        try {
            runBlocking {
                dao.insertBook(BookEntity(id, title, "Share author", file.absolutePath, null,
                    "TXT", 0L, 0f, createdAt = System.currentTimeMillis()))
            }
            ActivityScenario.launch<BookDetailsActivity>(
                Intent(context, BookDetailsActivity::class.java).putExtra(BookDetailsActivity.EXTRA_BOOK_ID, id)
            ).use {
                awaitField(title)
                instrumentation.addMonitor(monitor)
                compose.onNodeWithContentDescription(label(R.string.book_share_file)).assertIsDisplayed().performClick()
                compose.waitUntil(10_000) { captured.get() != null }
                val send = checkNotNull(IntentCompat.getParcelableExtra(
                    captured.get(), Intent.EXTRA_INTENT, Intent::class.java))
                assertEquals(Intent.ACTION_SEND, send.action)
                assertEquals("text/plain", send.type)
                val uri = checkNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
                assertEquals("content", uri.scheme)
                assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
                assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                assertEquals(bytes, context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() })
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            runBlocking { dao.deleteBookWithRelatedData(id) }
            file.delete()
        }
    }

}
