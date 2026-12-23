package com.huangder.lumibooks.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.R
import com.huangder.lumibooks.ui.components.*
import com.huangder.lumibooks.ui.icons.AppIcons
import com.huangder.lumibooks.ui.theme.*

/** Reader search uses the standard app sheet and controls, with a lazy result viewport. */
@Composable
internal fun SearchSheet(
    visible: Boolean,
    requestClose: Boolean = false,
    query: String,
    results: List<ReaderViewModel.SearchResult>,
    isSearching: Boolean,
    hasSearched: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (ReaderViewModel.SearchResult) -> Unit,
    onDismiss: () -> Unit,
    statusMessage: Int? = null,
    onCancel: () -> Unit = {},
    selectedIndex: Int = -1
) {
    if (!visible) return

    val motion = LocalMotionEnabled.current && !LocalEInkMode.current
    val sheetOffset = remember { Animatable(if (motion) 1f else 0f) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val queryFocus = remember { FocusRequester() }
    val submit = {
        if (query.isNotBlank()) {
            focusManager.clearFocus()
            keyboardController?.hide()
            onSearch()
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            if (motion) {
                sheetOffset.snapTo(1f)
                sheetOffset.animateBottomSheetIn()
            } else {
                sheetOffset.snapTo(0f)
            }
        }
    }

    var isClosing by remember { mutableStateOf(false) }
    val predictiveBackProgress = ConfigurableBottomSheetBackHandler { isClosing = true }

    // 监听 requestClose 状态，触发动画关闭
    LaunchedEffect(requestClose) {
        if (requestClose && !isClosing) {
            isClosing = true
        }
    }

    LaunchedEffect(isClosing) {
        if (isClosing) {
            keyboardController?.hide()
            if (motion) sheetOffset.animateBottomSheetOut() else sheetOffset.snapTo(1f)
            onDismiss()
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 遮罩
        Box(
            Modifier.fillMaxSize()
                .background(
                    AppColors.Scrim.copy(
                        alpha = 0.20f * (1f - sheetOffset.value.coerceIn(0f, 1f))
                    )
                )
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { isClosing = true }
        )

        // Results own the available viewport; the toolbar stays pinned above the lazy list.
        LiquidGlassColumnSheetContainer(
            modifier = adaptiveSheetFrame(heightFraction = 0.92f)
                .materialBottomSheetMotion(sheetOffset.value, predictiveBackProgress),
            contentModifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.md, vertical = AppSpace.sm),
            fallbackColor = AppColors.CardBg,
            shape = AppRoundedCornerShape(topStart = AppPresentation.SheetCorner, topEnd = AppPresentation.SheetCorner),
            forceFallback = LocalEInkMode.current
        ) {
            AppSheetHeader(title = stringResource(R.string.reader_search), onClose = { isClosing = true })
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LumiTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = AppType.Body),
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            LiquidGlassIconButton(
                                imageVector = AppIcons.X,
                                contentDescription = stringResource(R.string.import_search_clear),
                                onClick = { onQueryChange("") },
                                size = 24.dp,
                                iconSize = 16.dp,
                                contentColor = AppColors.TextSecondary
                            )
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    shape = AppRoundedCornerShape(AppRadius.full),
                    fieldModifier = Modifier.focusRequester(queryFocus),
                    modifier = Modifier.weight(1f).testTag("reader_search_query")
                )
                LiquidGlassTextButton(
                    text = stringResource(if (isSearching) R.string.cancel else R.string.reader_search),
                    enabled = isSearching || query.isNotBlank(),
                    tintedColor = if (isSearching) null else AppColors.Accent,
                    contentColor = if (isSearching) AppColors.TextPrimary else AppColors.OnAccent,
                    onClick = { if (isSearching) onCancel() else submit() }
                )
            }
            if (hasSearched || isSearching) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = AppSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.sm)
                ) {
                    Text(
                        stringResource(R.string.search_results_found, results.size),
                        modifier = Modifier.weight(1f),
                        fontSize = AppType.Footnote,
                        color = AppColors.TextSecondary
                    )
                    if (isSearching && results.isNotEmpty()) {
                        Text(
                            stringResource(R.string.txt_editor_searching),
                            fontSize = AppType.Footnote,
                            color = AppColors.TextSecondary
                        )
                    }
                }
            }
            if (statusMessage != null && !isSearching) {
                LumiInlineBanner(
                    message = stringResource(statusMessage),
                    destructive = statusMessage == R.string.reader_search_failed,
                    modifier = Modifier.padding(bottom = AppSpace.sm)
                )
            }
            if (results.isNotEmpty()) {
                GroupedRowDivider(startInset = 0.dp)
                // Keep rows lazy instead of placing an unbounded Column inside a GroupedCard.
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).testTag("reader_search_results"),
                    contentPadding = PaddingValues(bottom = AppSpace.sm)
                ) {
                    items(
                        count = results.size,
                        key = { idx -> results[idx].let { it.chapterIndex.toString() + ":" + it.charOffset } }
                    ) { idx ->
                        val r = results[idx]
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = LumiRowMinHeight)
                                .background(if (idx == selectedIndex) AppColors.Accent.copy(alpha = .12f) else androidx.compose.ui.graphics.Color.Transparent)
                                .lumiRowClickable { onResultClick(r) }
                                .padding(horizontal = AppSpace.sm, vertical = AppSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.sm)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = (idx + 1).toString() + ". " + r.chapterTitle,
                                    fontSize = AppType.Caption,
                                    color = AppColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(AppSpace.xs))
                                val highlight = AppColors.Accent.copy(alpha = .24f)
                                val snippet = remember(r, query, highlight) {
                                    buildAnnotatedString {
                                        append(r.context)
                                        val needle = r.epubLocator?.exact?.replace(Regex("\\s+"), " ")?.trim()
                                            ?.takeIf { it.isNotEmpty() } ?: query
                                        if (needle.isNotEmpty()) {
                                            var from = 0
                                            while (from <= r.context.length - needle.length) {
                                                val at = r.context.indexOf(needle, from, ignoreCase = true)
                                                if (at < 0) break
                                                addStyle(SpanStyle(fontWeight = FontWeight.Bold, background = highlight), at, at + needle.length)
                                                from = at + needle.length
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = snippet,
                                    fontSize = AppType.Body,
                                    color = AppColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DisclosureChevron()
                        }
                        if (idx < results.lastIndex) GroupedRowDivider(startInset = AppSpace.sm)
                    }
                }
            } else if (isSearching) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    LumiLoading(caption = stringResource(R.string.txt_editor_searching))
                }
            } else if (statusMessage == null) {
                EmptyState(
                    message = stringResource(if (hasSearched) R.string.search_no_results else R.string.search_placeholder),
                    icon = AppIcons.MagnifyingGlass,
                    modifier = Modifier.fillMaxWidth().weight(1f).then(
                        if (!hasSearched && query.isBlank()) Modifier.clickable {
                            queryFocus.requestFocus()
                            keyboardController?.show()
                        } else Modifier
                    )
                )
            }
        }
    }
}

