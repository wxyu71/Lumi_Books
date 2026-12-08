package com.huangder.lumibooks.ui.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.ui.theme.LocalAppTheme
import com.huangder.lumibooks.ui.theme.LocalEInkMode
import com.huangder.lumibooks.ui.theme.LocalIsDarkTheme
import com.huangder.lumibooks.ui.theme.LocalMotionEnabled
import org.junit.Assert.assertEquals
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
}
