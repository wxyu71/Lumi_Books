package com.huangder.lumibooks.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.ui.components.GroupedCard
import com.huangder.lumibooks.ui.components.GroupedRowDivider
import com.huangder.lumibooks.ui.components.lumiCardSurface
import com.huangder.lumibooks.ui.theme.AppColors
import com.huangder.lumibooks.ui.theme.AppRadius
import com.huangder.lumibooks.ui.theme.AppRoundedCornerShape
import com.huangder.lumibooks.ui.theme.AppSpace
import com.huangder.lumibooks.ui.theme.LocalUseMaterial3Theme
import com.huangder.lumibooks.ui.theme.cardOutline
import com.huangder.lumibooks.ui.theme.usesFlatLumiChrome

/** Group and inset shared by Settings rows across the app's secondary pages. */
@Composable
internal fun SettingsCategoryGroup(content: @Composable () -> Unit) {
    when {
        LocalUseMaterial3Theme.current -> {
            val shape = MaterialTheme.shapes.extraLarge
            Column(Modifier.fillMaxWidth().padding(horizontal = AppSpace.page).cardOutline(shape).clip(shape)) {
                content()
            }
        }
        usesFlatLumiChrome() -> {
            val shape = AppRoundedCornerShape(AppRadius.lg)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = AppSpace.page)
                    .clip(shape).lumiCardSurface(shape = shape, fallbackOutline = AppColors.Divider)
            ) { content() }
        }
        else -> GroupedCard { content() }
    }
}

@Composable
internal fun SettingsGroupDivider() {
    if (LocalUseMaterial3Theme.current) Spacer(Modifier.height(2.dp))
    else GroupedRowDivider(startInset = 54.dp)
}
