package com.huangder.lumibooks.ui.bookshelf

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextRange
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
                awaitEditor(R.string.book_author_label).performTextReplacement(revisedAuthor)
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
}
