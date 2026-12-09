package com.huangder.lumibooks.ui.reader

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.huangder.lumibooks.domain.model.AppUiIconStyle
import com.huangder.lumibooks.ui.components.LocalLiquidGlassContrastEnabled
import com.huangder.lumibooks.ui.reader.engine.ReaderBackgroundConfig
import com.huangder.lumibooks.util.epub.EpubRenderMode
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import com.huangder.lumibooks.R
import com.huangder.lumibooks.service.TtsMediaButtons
import com.huangder.lumibooks.ui.theme.*
import com.huangder.lumibooks.ui.components.LiquidGlassMenuHost
import com.huangder.lumibooks.ui.components.LocalPredictiveBackEnabled
import com.huangder.lumibooks.domain.model.MenuAnimationStyle
import com.huangder.lumibooks.util.LaunchThemeController
import dagger.hilt.android.AndroidEntryPoint

/** The translucent window keeps the reader visible beneath our own layered transition. */
@AndroidEntryPoint
class FullScreenTtsActivity : ComponentActivity() {
    private val model: FullScreenTtsViewModel by viewModels()
    private var finished = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.huangder.lumibooks.util.LocaleHelper.applyLanguage(newBase))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        val snapshot = LaunchThemeController.themeSnapshot(this)
        if (!model.isCurrentSession()) { finishOnce(); return }
        setContent {
            val theme by model.settings.launchThemeSnapshot.collectAsState(snapshot)
            val iconStyle by model.settings.appUiIconStyle.collectAsState(AppUiIconStyle.DEFAULT.storedValue)
            val book by model.book.collectAsState()
            val preferences by remember(model) { model.settings.readerPreferences(model.bookId) }
                .collectAsState(initial = null)
            val appDark = when (theme.darkMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            val appearance = book?.let { currentBook ->
                preferences?.readerAppearanceState(currentBook)?.let { state ->
                    // Preserve the effective renderer layout (e.g. Word's native fallback).
                    val mode = intent.getStringExtra(RENDER_MODE)?.let {
                        runCatching { EpubRenderMode.valueOf(it) }.getOrNull()
                    }
                    if (mode == null) state else state.copy(renderMode = mode)
                }
            }
            val initialBackground = remember {
                if (intent.hasExtra(PAPER_COLOR)) ReaderBackgroundConfig(
                    intent.getIntExtra(PAPER_COLOR, 0xFFFBFBFC.toInt()),
                    intent.getIntExtra(TEXT_COLOR, 0xFF333333.toInt()),
                    intent.getStringExtra(IMAGE_PATH),
                    intent.getFloatExtra(IMAGE_OPACITY, 1f),
                    intent.getFloatExtra(IMAGE_BLUR, 0f)
                ) else null
            }
            val background = if (theme.eInkModeEnabled) ReaderBackgroundConfig(
                Color.White.toArgb(), 0xFF111111.toInt(), null, 1f, 0f
            ) else appearance?.resolveListeningBackground(appDark) ?: initialBackground
                ?: ReaderBackgroundConfig(readerPresetBackgroundColor("day", appDark),
                    readerPresetTextColor("day", appDark), null, 1f, 0f)
            val dark = Color(background.color).luminance() < 0.42f
            val context = LocalContext.current
            LaunchedEffect(model) {
                model.engineError.collect { Toast.makeText(context, R.string.tts_full_engine_failed, Toast.LENGTH_LONG).show() }
            }
            EBookReaderTheme(
                darkTheme = dark, dynamicColor = theme.appTheme == "material3", appTheme = theme.appTheme,
                appUiIconStyle = AppUiIconStyle.fromStoredValue(iconStyle),
                appAccentColor = theme.appAccentColor, appFontSize = theme.appFontSize,
                globalFontMode = theme.globalFontMode, eInkMode = theme.eInkModeEnabled,
                liquidGlassStyle = theme.liquidGlassStyle,
                liquidGlassSamplingQuality = theme.liquidGlassSamplingQuality,
                liquidGlassTransparency = theme.liquidGlassTransparency,
                liquidGlassHdrHighlightEnabled = theme.liquidGlassHdrHighlightEnabled,
                cardOutlinesEnabled = theme.cardOutlinesEnabled,
                reduceTransparencyEnabled = theme.reduceTransparencyEnabled,
                motionPreference = MotionPreference.fromStoredValue(theme.motionPreference),
                menuAnimationStyle = MenuAnimationStyle.fromStoredValue(theme.menuAnimationStyle)
            ) {
                CompositionLocalProvider(
                    LocalPredictiveBackEnabled provides theme.predictiveBackEnabled,
                    LocalLiquidGlassContrastEnabled provides (preferences?.readerButtonContrastEnabled ?: false)
                ) {
                    LiquidGlassMenuHost { FullScreenTtsRoute(model, background, ::finishOnce) }
                }
            }
        }
    }
    private fun finishOnce() {
        if (finished) return
        finished = true
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
    // ComponentActivity owns dispatchKeyEvent internally. Handle only keys not
    // consumed by focused controls through the public Activity callbacks.
    private fun handleUnconsumedMediaKey(event: KeyEvent): Boolean =
        TtsMediaButtons.isSupportedEvent(event) &&
            TtsMediaButtons.handleEvent(model.controller, event).consumed

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (handleUnconsumedMediaKey(event)) true else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (handleUnconsumedMediaKey(event)) true else super.onKeyUp(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (handleUnconsumedMediaKey(event)) true else super.onKeyMultiple(keyCode, repeatCount, event)
    companion object {
        const val BOOK_ID = "tts_book_id"
        const val SESSION_ID = "tts_session_id"
        private const val PAPER_COLOR = "tts_paper_color"
        private const val TEXT_COLOR = "tts_text_color"
        private const val IMAGE_PATH = "tts_paper_image"
        private const val IMAGE_OPACITY = "tts_paper_image_opacity"
        private const val IMAGE_BLUR = "tts_paper_image_blur"
        private const val RENDER_MODE = "tts_reader_layout"

        fun launch(context: Context, bookId: String, sessionId: Long,
                   background: ReaderBackgroundConfig? = null, renderMode: EpubRenderMode? = null) {
            val intent = Intent(context, FullScreenTtsActivity::class.java)
                .putExtra(BOOK_ID, bookId).putExtra(SESSION_ID, sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (background != null) intent.putExtra(PAPER_COLOR, background.color)
                .putExtra(TEXT_COLOR, background.textColor).putExtra(IMAGE_PATH, background.imagePath)
                .putExtra(IMAGE_OPACITY, background.imageOpacity).putExtra(IMAGE_BLUR, background.imageBlurDp)
            renderMode?.let { intent.putExtra(RENDER_MODE, it.name) }
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent, ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle())
        }
    }
}
