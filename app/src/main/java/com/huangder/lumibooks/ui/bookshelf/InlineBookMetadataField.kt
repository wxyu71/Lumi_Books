package com.huangder.lumibooks.ui.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.R
import com.huangder.lumibooks.ui.components.LiquidGlassIconButton
import com.huangder.lumibooks.ui.icons.AppIcons
import com.huangder.lumibooks.ui.icons.ControlIcon
import com.huangder.lumibooks.ui.theme.AppColors
import com.huangder.lumibooks.ui.theme.AppRadius
import com.huangder.lumibooks.ui.theme.AppRoundedCornerShape
import com.huangder.lumibooks.ui.theme.AppType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * A bounded, wrapping Compose editor in the same position as the metadata.
 * The state-based BasicTextField owns scrolling, caret/handle drag, selection and IME behavior.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InlineBookMetadataField(
    value: String,
    label: String,
    editing: Boolean,
    available: Boolean,
    style: TextStyle,
    maxLines: Int,
    allowBlank: Boolean,
    onEdit: () -> Unit,
    onFinish: () -> Unit,
    onCommit: suspend (String, String) -> Boolean
) {
    if (!editing) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(
                enabled = available,
                onClickLabel = stringResource(R.string.edit),
                onClick = onEdit, onDoubleClick = onEdit, onLongClick = onEdit
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(value.ifBlank { label }, style = style, maxLines = maxLines,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            ControlIcon(AppIcons.PencilSimple, contentDescription = null,
                tint = AppColors.TextSecondary, modifier = Modifier.size(14.dp))
        }
        return
    }
    val original = rememberSaveable { value }
    val draft = rememberTextFieldState(initialText = value, initialSelection = TextRange(value.length))
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val valid = allowBlank || draft.text.isNotBlank()
    LaunchedEffect(draft.text) { failed = false }
    fun save() {
        if (!valid || saving) return
        val replacement = draft.text.toString().trim()
        if (replacement == original) { keyboard?.hide(); onFinish(); return }
        saving = true
        failed = false
        scope.launch {
            try {
                if (onCommit(original, replacement)) {
                    keyboard?.hide()
                    onFinish()
                } else failed = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicTextField(
            state = draft,
            enabled = !saving,
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = maxLines),
            textStyle = style,
            cursorBrush = SolidColor(AppColors.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { save() },
            modifier = Modifier.fillMaxWidth()
                .focusRequester(focus).semantics { contentDescription = label }
                .testTag("inline-book-metadata-editor")
                .border(1.dp, AppColors.Accent, AppRoundedCornerShape(AppRadius.sm)),
            decorator = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart) { inner() }
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            LiquidGlassIconButton(AppIcons.X, stringResource(R.string.cancel), {
                keyboard?.hide()
                onFinish()
            }, enabled = !saving, size = 48.dp, iconSize = 20.dp)
            LiquidGlassIconButton(AppIcons.Check, stringResource(R.string.save), { save() },
                enabled = valid && !saving, size = 48.dp, iconSize = 20.dp)
        }
        if (failed) Text(stringResource(R.string.inline_book_metadata_save_failed),
            color = AppColors.Destructive, fontSize = AppType.Caption)
    }
}
