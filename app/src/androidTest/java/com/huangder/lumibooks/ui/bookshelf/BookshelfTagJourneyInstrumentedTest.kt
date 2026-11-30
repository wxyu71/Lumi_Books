package com.huangder.lumibooks.ui.bookshelf

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.util.regex.Pattern
import com.huangder.lumibooks.R
import com.huangder.lumibooks.data.local.DataStoreManager
import com.huangder.lumibooks.data.local.entity.BookEntity
import com.huangder.lumibooks.domain.model.AppFontSize
import com.huangder.lumibooks.domain.model.TagTypes
import com.huangder.lumibooks.ui.components.TagPickerEntryPoint
import com.huangder.lumibooks.ui.settings.DetailActivity
import com.huangder.lumibooks.util.LocaleHelper
import com.huangder.lumibooks.widget.WidgetDataEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Starts real production Activities; no replacement composable, navigation or database. */
@RunWith(AndroidJUnit4::class)
class BookshelfTagJourneyInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val device = UiDevice.getInstance(instrumentation)
    private val settings = DataStoreManager(context)
    private val repository = EntryPointAccessors.fromApplication(context, TagPickerEntryPoint::class.java)
        .tagManagementRepository()
    private val books = EntryPointAccessors.fromApplication(context, WidgetDataEntryPoint::class.java).bookDao()
    private fun label(id: Int) = LocaleHelper.applyLanguage(context).getString(id)

    private fun awaitText(value: String) {
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun capture(name: String) {
        val file = File(context.cacheDir, name)
        try {
            assertTrue("Could not capture $name", device.takeScreenshot(file))
            assertTrue(file.length() > 0)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LumiCI")
                }
                val resolver = context.contentResolver
                val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                checkNotNull(resolver.openOutputStream(uri)).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                }
            }
        } finally {
            file.delete()
        }
    }

    private fun captureHierarchy(name: String = "tag-journey-failure.xml") {
        if (Build.VERSION.SDK_INT < 29) return
        val file = File(context.cacheDir, name)
        try {
            device.dumpWindowHierarchy(file)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/xml")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/LumiCI")
            }
            val resolver = context.contentResolver
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                file.inputStream().use { it.copyTo(output) }
            }
        } finally {
            file.delete()
        }
    }

    // AOSP Quickstep and Google Pixel Launcher can leave a system ANR dialog
    // above a resumed app. Compose semantic actions do not prove window focus.
    // Handle only these observed external dialogs, never an arbitrary ANR.
    private enum class JourneyPage(
        val activity: Class<out Activity>,
        val detailCategory: String? = null
    ) {
        CATEGORIES(BookshelfCategoriesActivity::class.java),
        MANAGER(DetailActivity::class.java, "book_tags"),
        BOOKS(BookshelfCategoryBooksActivity::class.java)
    }

    private fun awaitAppInputFocus(checkpoint: String, page: JourneyPage) {
        val launcherAnr = By.res("android", "alertTitle").text(
            Pattern.compile("^(Quickstep|Pixel Launcher) isn't responding$")
        )
        var recovered = false
        compose.waitUntil(timeoutMillis = 20_000) {
            val dialog = device.findObject(launcherAnr)
            if (dialog != null) {
                check(!recovered) { "Launcher ANR recurred at $checkpoint" }
                val title = dialog.text
                android.util.Log.w("LumiDeviceCI", "External launcher ANR at $checkpoint: $title")
                capture("tag-journey-launcher-anr-$checkpoint.png")
                captureHierarchy("tag-journey-launcher-anr-$checkpoint.xml")
                // Recheck the exact title before using the system ANR action.
                check(device.hasObject(launcherAnr)) { "Launcher ANR changed during evidence capture" }
                val close = device.findObjects(By.res("android", "aerr_close"))
                check(close.size == 1) { "Expected one external launcher Close app action, found ${close.size}" }
                close.single().click()
                check(device.wait(Until.gone(launcherAnr), 5_000L) == true) {
                    "External launcher ANR did not close at $checkpoint"
                }
                recovered = true
            }
            var focused = false
            instrumentation.runOnMainSync {
                focused = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .any {
                        page.activity.isInstance(it) && it.packageName == context.packageName &&
                            it.hasWindowFocus() && !it.isFinishing &&
                            (page.detailCategory == null ||
                                it.intent.getStringExtra("category") == page.detailCategory)
                    }
            }
            focused
        }
    }

    private fun pressAppBack(checkpoint: String, page: JourneyPage) {
        awaitAppInputFocus(checkpoint, page)
        // UiDevice.pressBack waits for a particular accessibility event and
        // returns false when it is absent, not necessarily when key injection
        // failed. Use Espresso's in-app Back action, as AndroidX PopupTest does.
        // Do not call the Activity dispatcher directly or retry a Back.
        Espresso.pressBack()
    }

    @Test fun realLibraryTagJourneyPersistsSelection() {
        val old = runBlocking {
            Preferences(settings.appLanguage.first(), settings.appTheme.first(),
                settings.bookshelfLayoutMode.first(), settings.darkMode.first(), settings.appFontSize.first())
        }
        val extended = InstrumentationRegistry.getArguments().getString("lumiExtended") == "true"
        val language = if (extended) "zh-CN" else "en"
        val id = UUID.randomUUID().toString()
        val suffix = id.take(8)
        // Unique names prevent a failed previous test from being mistaken for
        // this run's data (or being deleted by this run's cleanup).
        val tag = "Loose $suffix"
        val folder = "Folder $suffix"
        val member = "Grouped $suffix"
        val title = "CI Book $suffix"
        val file = File(context.filesDir, "$id.txt").apply { writeText("An isolated CI test book.") }
        try {
            runBlocking {
                settings.saveAppLanguage(language)
                settings.saveAppTheme(if (extended) "liquid_glass" else "lumi")
                settings.saveDarkMode(if (extended) "dark" else "light")
                settings.saveAppFontSize(if (extended) AppFontSize.LARGE else AppFontSize.STANDARD)
                settings.saveBookshelfLayoutMode(2)
                val now = System.currentTimeMillis()
                books.insertBook(BookEntity(id, title, "CI", file.absolutePath, null, "TXT", 0, 0f, createdAt = now))
                assertTrue(repository.createTag(TagTypes.BOOK, tag).success)
                assertTrue(repository.createGroup(TagTypes.BOOK, folder).success)
                val groupId = repository.observeGroups(TagTypes.BOOK).first().single { it.name == folder }.id
                assertTrue(repository.createTag(TagTypes.BOOK, member, groupId).success)
            }
            ActivityScenario.launch<BookshelfCategoriesActivity>(
                Intent(context, BookshelfCategoriesActivity::class.java)
            ).use {
                try {
                    // Drive the real navigation using the same synchronized Compose
                    // semantics tree that located the scroll target. Espresso drives
                    // in-app Back; UI Automator observes external windows and evidence.
                    awaitAppInputFocus("categories-entry", JourneyPage.CATEGORIES)
                    val manage = label(R.string.community_manage_book_tags)
                    awaitText(label(R.string.filter_all))
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription(manage))
                    compose.onNode(hasContentDescription(manage) and hasClickAction())
                        .assertIsDisplayed().performClick()
                    awaitAppInputFocus("manager-entry", JourneyPage.MANAGER)
                    awaitText(member)
                    compose.onNodeWithText(tag).assertIsDisplayed()
                    compose.onNodeWithText(label(R.string.tag_picker_uncategorized)).assertDoesNotExist()
                    capture("tag-journey-manager.png")
                    compose.onNodeWithContentDescription(label(R.string.more_options)).performClick()
                    awaitText(label(R.string.community_create_group))
                    compose.onNodeWithText(label(R.string.community_create_tag)).assertIsDisplayed()
                    awaitAppInputFocus("menu-screenshot", JourneyPage.MANAGER)
                    capture("tag-journey-menu.png")
                    pressAppBack("menu-back", JourneyPage.MANAGER)
                    compose.waitUntil(timeoutMillis = 20_000) {
                        compose.onAllNodesWithText(label(R.string.community_create_group)).fetchSemanticsNodes().isEmpty()
                    }
                    // The collapsing scaffold composes both large and small titles.
                    // Prove the actual foreground Activity and route, not a unique
                    // title node (nor the absence of a title in an inactive root).
                    awaitAppInputFocus("menu-dismissed", JourneyPage.MANAGER)
                    compose.onNodeWithText(tag).assertIsDisplayed()
                    compose.onNodeWithText(label(R.string.community_create_tag)).assertDoesNotExist()
                    pressAppBack("manager-back", JourneyPage.MANAGER)
                    awaitAppInputFocus("categories-return", JourneyPage.CATEGORIES)
                    awaitText(label(R.string.bookshelf_user_tags))
                    val manageAction = hasContentDescription(manage) and hasClickAction()
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(manageAction)
                    compose.onNode(manageAction).assertIsDisplayed()
                    val allCategory = hasText(label(R.string.filter_all)) and hasClickAction()
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(allCategory)
                    compose.onNode(allCategory).assertIsDisplayed().performClick()
                    awaitAppInputFocus("books-entry", JourneyPage.BOOKS)
                    awaitText(title)
                    fun openPicker() {
                        compose.onNode(hasText(title) and hasClickAction()).performTouchInput { longClick() }
                        awaitText(label(R.string.add_tag))
                        compose.onNodeWithText(label(R.string.add_tag)).performClick()
                        awaitText(tag)
                        compose.onNodeWithText(label(R.string.tag_picker_uncategorized)).assertDoesNotExist()
                    }
                    openPicker()
                    compose.onNodeWithText(tag).assertIsOff()
                    compose.onNodeWithText(folder).assertIsDisplayed()
                    compose.onNodeWithText(tag).performClick()
                    compose.onNodeWithText(folder).performClick()
                    awaitText(member)
                    compose.onNodeWithText(member).assertIsOff().performClick()
                    // The underlying book Activity also has a Back action.
                    // Scope this action to the picker rather than selecting by index.
                    compose.onNode(hasContentDescription(label(R.string.back)) and
                        hasAnyAncestor(hasTestTag("annotation-tag-sheet")))
                        .assertIsDisplayed().performClick()
                    awaitText(tag)
                    compose.onNodeWithText(tag).assertIsOn()
                    capture("tag-journey-picker.png")
                    compose.onNodeWithText(label(R.string.confirm)).performClick()
                    compose.waitUntil(timeoutMillis = 20_000) {
                        runBlocking {
                            val selected = repository.observeCatalog(TagTypes.BOOK).first()
                                .filter { it.name == tag || it.name == member }
                            selected.size == 2 && selected.all { it.usageCount == 1 }
                        }
                    }
                    compose.waitUntil(timeoutMillis = 20_000) {
                        compose.onAllNodesWithText(label(R.string.tag_sheet_title)).fetchSemanticsNodes().isEmpty()
                    }
                    openPicker()
                    compose.onNodeWithText(tag).assertIsOn()
                    compose.onNodeWithText(folder).performClick()
                    awaitText(member)
                    compose.onNodeWithText(member).assertIsOn().performClick()
                    // Cancel a changed draft: both saved associations must remain.
                    compose.onNodeWithText(label(R.string.cancel)).performClick()
                    compose.waitUntil(timeoutMillis = 20_000) {
                        compose.onAllNodesWithText(label(R.string.tag_sheet_title)).fetchSemanticsNodes().isEmpty()
                    }
                    val persisted = runBlocking {
                        repository.observeCatalog(TagTypes.BOOK).first()
                            .filter { it.name == tag || it.name == member }
                    }
                    assertTrue(persisted.size == 2 && persisted.all { it.usageCount == 1 })
                    pressAppBack("books-back", JourneyPage.BOOKS)
                    awaitAppInputFocus("books-return", JourneyPage.CATEGORIES)
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(allCategory)
                    compose.onNode(allCategory).assertIsDisplayed()
                } catch (failure: Throwable) {
                    // Collect the failing window before ActivityScenario teardown.
                    // Preserve the original assertion/exception if evidence capture fails.
                    runCatching { capture("tag-journey-failure.png") }
                    runCatching { captureHierarchy() }
                    throw failure
                }
            }
        } finally {
            // Only delete fixtures owned by this test. Do not clear the application DB.
            runBlocking {
                repository.observeCatalog(TagTypes.BOOK).first().filter { it.name == tag || it.name == member }
                    .forEach { repository.deleteTag(TagTypes.BOOK, it.key) }
                repository.observeGroups(TagTypes.BOOK).first().filter { it.name == folder }
                    .forEach { repository.deleteGroup(TagTypes.BOOK, it.id) }
                books.deleteBookWithRelatedData(id)
                settings.saveAppLanguage(old.language)
                settings.saveAppTheme(old.theme)
                settings.saveBookshelfLayoutMode(old.layout)
                settings.saveDarkMode(old.dark)
                settings.saveAppFontSize(old.font)
            }
            file.delete()
        }
    }

    private data class Preferences(
        val language: String, val theme: String, val layout: Int, val dark: String, val font: AppFontSize
    )
}
