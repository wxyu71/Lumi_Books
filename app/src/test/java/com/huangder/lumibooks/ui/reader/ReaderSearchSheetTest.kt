package com.huangder.lumibooks.ui.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.ui.theme.EBookReaderTheme
import com.huangder.lumibooks.ui.theme.MotionPreference
import com.huangder.lumibooks.ui.theme.LocalAppTheme
import com.huangder.lumibooks.ui.theme.LocalEInkMode
import com.huangder.lumibooks.ui.theme.LocalIsDarkTheme
import com.huangder.lumibooks.ui.theme.LocalMotionEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h740dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderSearchSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun resultsUseAvailableHeightAndCanSelectBeyondTwoHundred() {
        val results = List(350) { ReaderViewModel.SearchResult(0, "第一章", it * 4, "hit result " + it, 3) }
        var selected: ReaderViewModel.SearchResult? = null
        compose.setContent {
            CompositionLocalProvider(
                LocalMotionEnabled provides false,
                LocalIsDarkTheme provides false,
                LocalEInkMode provides false,
                LocalAppTheme provides "lumi"
            ) {
                Box(Modifier.fillMaxSize()) {
                    SearchSheet(
                        visible = true, query = "hit", results = results,
                        isSearching = false, hasSearched = true,
                        onQueryChange = {}, onSearch = {},
                        onResultClick = { selected = it }, onDismiss = {}
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("找到 350 条结果").assertIsDisplayed()
        val list = compose.onNodeWithTag("reader_search_results")
        list.assertHeightIsAtLeast(350.dp)
        list.performScrollToIndex(349)
        compose.onNodeWithText("hit result 349").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(results.last(), selected) }
    }
    @Test
    fun sharedInputSubmitsClearsAndCancelsInEInkMode() {
        val query = mutableStateOf("")
        val searching = mutableStateOf(false)
        val searched = mutableStateOf(false)
        val status = mutableStateOf<Int?>(null)
        var submitted = ""
        var cancelled = false
        compose.setContent {
            CompositionLocalProvider(
                LocalMotionEnabled provides false,
                LocalIsDarkTheme provides false,
                LocalEInkMode provides true,
                LocalAppTheme provides "lumi"
            ) {
                Box(Modifier.fillMaxSize()) {
                    SearchSheet(
                        visible = true, query = query.value, results = emptyList(),
                        isSearching = searching.value, hasSearched = searched.value,
                        onQueryChange = {
                            query.value = it
                            searching.value = false
                            searched.value = false
                            status.value = null
                        },
                        onSearch = {
                            submitted = query.value
                            searching.value = true
                            searched.value = true
                        },
                        onResultClick = {}, onDismiss = {},
                        onCancel = {
                            cancelled = true
                            searching.value = false
                            status.value = com.huangder.lumibooks.R.string.reader_search_cancelled
                        },
                        statusMessage = status.value
                    )
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("needle")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.runOnIdle { assertEquals("needle", submitted) }
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertTrue(cancelled) }
        compose.onNodeWithText("搜索已取消（结果不完整）").assertIsDisplayed()
        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.runOnIdle { assertEquals("", query.value) }
        compose.onNodeWithText("搜索已取消（结果不完整）").assertDoesNotExist()
    }
    @Test
    fun emptyStateAndResultsWorkUnderDarkTheme() {
        val results = mutableStateOf<List<ReaderViewModel.SearchResult>>(emptyList())
        compose.setContent {
            EBookReaderTheme(
                cardOutlinesEnabled = false,
                appTheme = "lumi", darkTheme = true,
                motionPreference = MotionPreference.REDUCED
            ) {
                Box(Modifier.fillMaxSize()) {
                    SearchSheet(
                        visible = true, query = "needle", results = results.value,
                        isSearching = false, hasSearched = true,
                        onQueryChange = {}, onSearch = {},
                        onResultClick = {}, onDismiss = {}
                    )
                }
            }
        }
        compose.onNodeWithText("未找到匹配结果").assertIsDisplayed()
        compose.runOnIdle {
            results.value = listOf(ReaderViewModel.SearchResult(0, "第一章", 5, "needle", 6))
        }
        compose.onNodeWithText("未找到匹配结果").assertDoesNotExist()
        compose.onNodeWithText("找到 1 条结果").assertIsDisplayed()
        compose.onNodeWithTag("reader_search_results").assertIsDisplayed()
    }
}
