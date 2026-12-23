package com.huangder.lumibooks.ui.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.ui.theme.EBookReaderTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w400dp-h850dp-mdpi")
class AutoReadingSpeedSliderTest {
    @get:Rule val compose = createComposeRule()
    private val commits = mutableListOf<Float>()

    private fun mount(initial: Float = 1f) {
        compose.setContent {
            EBookReaderTheme(cardOutlinesEnabled = false, appTheme = "lumi", darkTheme = false, eInkMode = true) {
                Box(Modifier.width(220.dp)) {
                    AutoReadingSpeedSlider(initial, Color.Black, enabled = true) { commits.add(it) }
                }
            }
        }
    }

    private fun slider() = compose.onNodeWithTag("auto-reading-speed-slider")
    private fun range() = slider().fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
    private fun assertState(speed: Float, limit: Float) {
        val info = range()
        assertEquals(speed, info.current, 0.001f)
        assertEquals(0.25f, info.range.start, 0.001f)
        assertEquals(limit, info.range.endInclusive, 0.001f)
    }

    private fun setSpeed(speed: Float) {
        slider().performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(speed)) }
        compose.waitForIdle()
    }

    @Test fun lowSpeedsArePreciseAndRangeExpandsThenContractsWithoutChangingCommittedSpeed() {
        mount()
        assertState(1f, 3f)
        setSpeed(1.5f)
        assertState(1.5f, 3f)
        setSpeed(3f)
        assertState(3f, 6f)
        setSpeed(6f)
        assertState(6f, 12f)
        setSpeed(12f)
        assertState(12f, 12f)
        setSpeed(4f)
        assertState(4f, 6f)
        setSpeed(2f)
        assertState(2f, 3f)
        setSpeed(0.25f)
        assertState(0.25f, 3f)
        compose.runOnIdle {
            assertEquals(listOf(1.5f, 3f, 6f, 12f, 4f, 2f, 0.25f), commits)
        }
    }

    @Test fun savedHighSpeedReopensInRangeWithoutAnAutomaticCommit() {
        mount(8.37f)
        assertState(8.37f, 12f)
        compose.runOnIdle { assertTrue(commits.isEmpty()) }
    }

    private fun dragCurrentThumbToEndpoint() {
        val info = range()
        val fraction = (info.current - info.range.start) /
            (info.range.endInclusive - info.range.start)
        // PillSlider integrates displacement from the current value, not the
        // absolute pointer position. Start on the actual current thumb.
        slider().performTouchInput {
            down(Offset(width * fraction, center.y))
            moveTo(Offset(width.toFloat() + 20f, center.y), delayMillis = 100)
        }
    }

    @Test fun dragToEndpointKeepsItsRangeUntilRelease() {
        mount()
        dragCurrentThumbToEndpoint()
        assertEquals(3f, range().range.endInclusive, 0f)
        compose.runOnIdle { assertTrue(commits.isEmpty()) }
        slider().performTouchInput { up() }
        assertState(3f, 6f)
        compose.runOnIdle { assertEquals(listOf(3f), commits) }

        // After rescaling, drag the repositioned thumb again. The speed must
        // remain committed at 3x until release and then become exactly 6x.
        dragCurrentThumbToEndpoint()
        assertEquals(6f, range().range.endInclusive, 0f)
        compose.runOnIdle { assertEquals(listOf(3f), commits) }
        slider().performTouchInput { up() }
        assertState(6f, 12f)
        compose.runOnIdle { assertEquals(listOf(3f, 6f), commits) }
    }
}
