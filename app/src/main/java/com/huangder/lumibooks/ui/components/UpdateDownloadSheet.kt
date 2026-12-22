package com.huangder.lumibooks.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.R
import com.huangder.lumibooks.ui.theme.AppColors
import com.huangder.lumibooks.ui.theme.AppRoundedCornerShape
import com.huangder.lumibooks.ui.theme.AppSpace
import com.huangder.lumibooks.ui.theme.AppType

/** Open the verified fork's matching APK, or its exact release page as fallback. */
@Composable
internal fun UpdateDownloadSheet(
    githubUrl: String,
    onDismiss: () -> Unit,
    onOpenChannel: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") isBeta: Boolean = true
) {
    val githubBackground = if (AppColors.CardBg.luminance() < 0.5f) Color.White else Color.Black
    val githubForeground = if (githubBackground == Color.Black) Color.White else Color.Black
    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = appSheetMaxHeight())
                .verticalScroll(rememberScrollState())
                .padding(appSheetPadding()),
            verticalArrangement = Arrangement.spacedBy(AppSpace.sm)
        ) {
            AppSheetHeader(
                title = stringResource(R.string.app_update_download_channel),
                onClose = onDismiss,
                onBack = onDismiss
            )
            Text(
                text = stringResource(R.string.app_update_signing_notice),
                color = AppColors.TextSecondary,
                fontSize = AppType.BodySmall
            )
            LiquidGlassButton(
                onClick = { onOpenChannel(githubUrl) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = AppRoundedCornerShape(16.dp),
                tintedColor = githubBackground,
                contentColor = githubForeground
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_github_mark),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = githubForeground
                )
                Spacer(Modifier.size(AppSpace.sm))
                Row {
                    Text(
                        text = when {
                            githubUrl.endsWith("-arm64-v8a.apk") -> "GitHub · ARMv8 APK"
                            githubUrl.endsWith("-armeabi-v7a.apk") -> "GitHub · ARMv7 APK"
                            githubUrl.endsWith(".apk") -> "GitHub · APK"
                            else -> "GitHub Releases"
                        },
                        fontSize = AppType.Body,
                        fontWeight = FontWeight.SemiBold,
                        color = githubForeground
                    )
                }
            }
        }
    }
}
